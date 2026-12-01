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

    /** An assignment on one domain, for its role list: the principal's id and name. */
    record DomainAssignment(String roleName, String roleDescription, Principal principal, UUID principalId, String principalName) {}

    /** Assignments of a principal, filtered by role name fragment and domain ({@code ""}: global only). */
    List<RoleAssignmentModel> getAssignments(Principal principal, UUID principalId, String role, String domainName, int offset, int limit);

    long countAssignments(Principal principal, UUID principalId, String role, String domainName);

    Optional<RoleAssignmentModel> getAssignment(Principal principal, UUID principalId, UUID assignmentId);

    Optional<RoleAssignmentModel> findAssignment(Principal principal, UUID principalId, UUID roleId, UUID domainId);

    /** Creates the assignment; false if the principal already has the role there. */
    boolean addAssignment(Principal principal, UUID id, UUID principalId, UUID roleId, UUID domainId);

    void deleteAssignment(Principal principal, UUID assignmentId);

    /** Every assignment on the domain (not the global ones), by role then principal name. */
    List<DomainAssignment> getDomainAssignments(UUID domainId);

    /** Users given the role directly on the domain. */
    long countUserAssignments(UUID roleId, UUID domainId);

    /** The permission codenames the active user holds through global assignments (own or groups'). */
    List<String> getGlobalPermissions(UUID userId);
}
