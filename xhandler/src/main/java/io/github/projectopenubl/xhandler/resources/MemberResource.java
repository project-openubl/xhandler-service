package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.models.utils.RepresentationToModel;
import io.github.projectopenubl.xhandler.models.utils.ModelToRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UpdateMemberRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.MemberRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.AddMemberRepresentation;
import io.github.projectopenubl.xhandler.models.DomainProvider;
import io.github.projectopenubl.xhandler.models.DomainMemberProvider;
import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.models.DomainMemberModel;
import io.github.projectopenubl.xhandler.security.Role;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.utils.Constraints;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.managers.IdempotencyManager;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * People and machine clients of a domain. A machine client (an ERP using OAuth2 client
 * credentials) is added by its Keycloak client id.
 *
 * <p>Admins add members as admin, operator or viewer; owners come only from creating the domain.
 * Only an owner changes or removes an owner, and a domain with owners always keeps one: member
 * changes lock the domain row, so two owners demoting each other can't both succeed.
 */
@Path("/api/v1/domains/{domain}/members")
public class MemberResource {

    private final RepresentationToModel representationToModel;

    private final ModelToRepresentation modelToRepresentation;

    private final DomainProvider domainProvider;

    private final DomainMemberProvider domainMemberProvider;




    private final DomainAccess access;
    private final AuditManager auditor;
    private final IdempotencyManager idempotency;

    public MemberResource(DomainAccess access, AuditManager auditor, IdempotencyManager idempotency, DomainMemberProvider domainMemberProvider, DomainProvider domainProvider, ModelToRepresentation modelToRepresentation, RepresentationToModel representationToModel) {
        this.representationToModel = representationToModel;
        this.modelToRepresentation = modelToRepresentation;
        this.domainProvider = domainProvider;
        this.domainMemberProvider = domainMemberProvider;
        this.access = access;
        this.auditor = auditor;
        this.idempotency = idempotency;
    }

    @Operation(operationId = "listMembers")
    @GET
    @Transactional
    public List<MemberRepresentation> list(@PathParam("domain") String domainName) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Role.ADMIN);
        List<DomainMemberModel> members = domainMemberProvider.getDomainMembers();
        return members.stream().map(modelToRepresentation::toRepresentation).toList();
    }

    @APIResponse(responseCode = "201", description = "Miembro agregado (también la respuesta repetida de una Idempotency-Key ya usada).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = MemberRepresentation.class)))
    @APIResponse(responseCode = "409", description = "El miembro ya pertenece al dominio, o Idempotency-Key en proceso.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "addMember")
    @POST
    public Response add(@PathParam("domain") String domainName, @HeaderParam("Idempotency-Key") String idempotencyKey,
            @Valid AddMemberRepresentation request) {
        UUID domainId = access.idOf(domainName);
        return idempotency.create(domainId, Role.ADMIN, idempotencyKey, idempotency.hash("member", domainId, request), () -> {
            DomainScope scope = access.enter(domainId, Role.ADMIN);
            DomainMemberModel member = domainMemberProvider.newDomainMember(Ids.newId());
            member.setDomainId(domainId);
            representationToModel.updateDomainMember(request, member);
            try {
                domainMemberProvider.persist(member);
                domainMemberProvider.flush();
            } catch (PersistenceException e) {
                if (Constraints.violated(e).filter(name -> name.startsWith("domain_member_") && name.endsWith("_key")).isPresent()) {
                    throw ApiException.conflict("member_exists", "El miembro ya pertenece al dominio.");
                }
                throw e;
            }
            auditor.record(scope, "member.added", "domain_member", member.getId(),
                    Map.of("kind", member.getKind(), "subject", member.getSubject(), "role", member.getRole()));
            return modelToRepresentation.toRepresentation(member);
        }, view -> view);
    }

    @APIResponse(responseCode = "200", description = "Miembro con su nuevo rol.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = MemberRepresentation.class)))
    @APIResponse(responseCode = "409", description = "Dejaría al dominio sin propietario.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateMember", summary = "Cambia el rol de un miembro")
    @PUT
    @Path("/{memberId}")
    @Transactional
    public MemberRepresentation update(@PathParam("domain") String domainName, @PathParam("memberId") UUID memberId, @Valid UpdateMemberRepresentation request) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId, Role.ADMIN);
        DomainMemberModel member = lockedMember(scope, memberId);
        String previous = member.getRole();
        if (!previous.equals(request.role())) {
            keepAnOwner(member);
            member.setRole(request.role());
            auditor.record(scope, "member.role_changed", "domain_member", member.getId(),
                    Map.of("kind", member.getKind(), "subject", member.getSubject(), "from", previous, "to", member.getRole()));
        }
        return modelToRepresentation.toRepresentation(member);
    }

    @APIResponse(responseCode = "204", description = "Miembro quitado del dominio.")
    @APIResponse(responseCode = "409", description = "Dejaría al dominio sin propietario.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "removeMember", summary = "Quita a un miembro del dominio")
    @DELETE
    @Path("/{memberId}")
    @Transactional
    public Response remove(@PathParam("domain") String domainName, @PathParam("memberId") UUID memberId) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId, Role.ADMIN);
        DomainMemberModel member = lockedMember(scope, memberId);
        keepAnOwner(member);
        domainMemberProvider.delete(member);
        auditor.record(scope, "member.removed", "domain_member", member.getId(),
                Map.of("kind", member.getKind(), "subject", member.getSubject(), "role", member.getRole()));
        return Response.noContent().build();
    }

    /**
     * The member, after locking the domain row: member changes of a domain run one at a time, so the
     * owner count read next stays true until commit. Owners are changed by owners only.
     */
    private DomainMemberModel lockedMember(DomainScope scope, UUID memberId) {
        DomainModel domain = domainProvider.getDomainForUpdate(scope.domainId()).orElse(null);
        if (domain == null) {
            throw ApiException.notFound();
        }
        DomainMemberModel member = domainMemberProvider.getDomainMember(memberId).orElse(null);
        if (member == null) {
            throw ApiException.notFound();
        }
        if (Role.OWNER.json().equals(member.getRole()) && !scope.role().allows(Role.OWNER)) {
            throw new ApiException(403, "owner_required", "Solo un propietario puede cambiar o quitar a otro propietario.");
        }
        return member;
    }

    /** A domain with owners keeps at least one. */
    private void keepAnOwner(DomainMemberModel member) {
        if (Role.OWNER.json().equals(member.getRole()) && domainMemberProvider.countDomainMembers(Role.OWNER.json()) <= 1) {
            throw ApiException.conflict("last_owner", "El dominio debe conservar al menos un propietario.");
        }
    }

}
