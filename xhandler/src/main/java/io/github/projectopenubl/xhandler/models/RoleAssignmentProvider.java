package io.github.projectopenubl.xhandler.models;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage of role assignments to users ({@code user_role}) and groups ({@code group_role}); global
 * tables. Every method joins the caller's transaction.
 */
public interface RoleAssignmentProvider {

    /** Who an assignment is given to. */
    enum Principal {
        USER("user_role", "user_id"),
        GROUP("group_role", "group_id");

        public final String table;
        public final String column;

        Principal(String table, String column) {
            this.table = table;
            this.column = column;
        }
    }

    /** One object-level assignment, for pulp's {@code list_roles}: the role and who holds it. */
    record ObjectRole(String role, Principal principal, String principalName) {}

    /** Every object-level assignment on one object (content type and id), by role then name. */
    List<ObjectRole> getObjectRoles(String contentType, String objectId);

    /** Removes one object-level assignment; false when it wasn't there. */
    boolean deleteObjectAssignment(Principal principal, UUID principalId, UUID roleId, String contentType, String objectId);

    /** Every assignment of a principal, oldest first. */
    List<RoleAssignmentModel> getAssignments(Principal principal, UUID principalId);

    Optional<RoleAssignmentModel> getAssignment(Principal principal, UUID principalId, UUID assignmentId);

    /** Creates the assignment; false if the principal already has the role there. */
    boolean addAssignment(Principal principal, UUID id, UUID principalId, UUID roleId, UUID domainId, String contentType, String objectId);

    void deleteAssignment(Principal principal, UUID assignmentId);

    /** The name of the domain an object lives in (a Domain: its own name); empty if there is no such object. */
    Optional<String> getObjectDomainName(String contentType, UUID objectId);

    /**
     * One permission an active user holds through one assignment (own or a group's): globally (no
     * domain, no object), on a domain ({@code domainId}) or on one object ({@code objectType},
     * {@code objectId}), with the model the permission is about ({@code permissionType}).
     */
    record Grant(String codename, String permissionType, UUID domainId, String objectType, String objectId) {}

    /** Every grant of the user; none if the user is inactive or unknown. */
    List<Grant> getGrants(UUID userId);
}
