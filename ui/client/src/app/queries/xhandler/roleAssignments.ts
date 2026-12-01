import {
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";

import {
  addGroupRole,
  addUserRole,
  listGroupRoles,
  listUserRoles,
  type ListUserRolesData,
  type PageRoleAssignmentView,
  removeGroupRole,
  removeUserRole,
  type RoleAssignmentView,
} from "@app/client/xhandler";
import { DEFAULT_DOMAIN } from "@app/constants";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";
import { type IBatchResult, settleBatch } from "../utils/settleBatch";
import { domainKeys } from "./domains";
import { groupKeys } from "./groups";
import { meKeys } from "./me";
import { userKeys } from "./users";

export const RoleAssignmentsQueryKey = "roleAssignments";

/** Who holds the assignments: a user or a group (pulpcore's user roles and group roles). */
export type RoleAssignee = "user" | "group";

/**
 * pulp's role assignment filters: `role` lookups, `content_object` and `domain` (an href, or
 * `"null"` for the assignments without one), `ordering`.
 */
export type IRoleAssignmentListParams = ListParams<ListUserRolesData>;

interface IRoleAssignmentListOptions {
  kind: RoleAssignee;
  id: string;
  params: IRoleAssignmentListParams;
}

export const roleAssignmentKeys = {
  all: () => [RoleAssignmentsQueryKey] as const,
  of: (kind: RoleAssignee, id: string) =>
    [...roleAssignmentKeys.all(), kind, id] as const,
  listQuery: (
    kind: RoleAssignee,
    id: string,
    params: IRoleAssignmentListParams,
  ) => [...roleAssignmentKeys.of(kind, id), "list", params] as const,
};

/** `GET /users/{id}/roles` or `/groups/{id}/roles` (pulp's UserRole/GroupRole; superuser only). */
export const roleAssignmentsListQueryOptions = ({
  kind,
  id,
  params,
}: IRoleAssignmentListOptions) =>
  queryOptions<PageRoleAssignmentView, XhandlerAxiosError>({
    queryKey: roleAssignmentKeys.listQuery(kind, id, params),
    queryFn: async () =>
      kind === "user"
        ? (
            await listUserRoles({
              path: { domain: DEFAULT_DOMAIN, userId: id },
              query: params,
              throwOnError: true,
            })
          ).data
        : (
            await listGroupRoles({
              path: { domain: DEFAULT_DOMAIN, groupId: id },
              query: params,
              throwOnError: true,
            })
          ).data,
  });

export const useRoleAssignmentsListQuery = (
  options: IRoleAssignmentListOptions,
) => useQuery(roleAssignmentsListQueryOptions(options));

/** Assignments change what the signed-in user may do: refresh their permissions too. */
const invalidateAssignmentReads = ({
  queryClient,
  kind,
  id,
}: {
  queryClient: ReturnType<typeof useQueryClient>;
  kind: RoleAssignee;
  id: string;
}) =>
  Promise.all([
    queryClient.invalidateQueries({
      queryKey: roleAssignmentKeys.of(kind, id),
    }),
    // The assignee's detail carries role_count (exact: a group's users sit under its detail)
    queryClient.invalidateQueries({
      queryKey: kind === "user" ? userKeys.detail(id) : groupKeys.detail(id),
      exact: true,
    }),
    queryClient.invalidateQueries({ queryKey: domainKeys.all() }),
    queryClient.invalidateQueries({ queryKey: meKeys.all() }),
  ]);

/**
 * Roles to give a user or group, as pulp's: all global, all on a domain's objects (`domain`, a
 * domain href) or all on one object (`contentObject`, an object href).
 */
export interface IRoleAssignmentsAddVariables {
  kind: RoleAssignee;
  id: string;
  roles: string[];
  domain?: string;
  contentObject?: string;
}

/**
 * `POST /users/{id}/roles` or `/groups/{id}/roles` once per role; each settles on its own, so
 * failures (unknown role, a role without permissions there, already assigned) arrive in the result.
 */
export const useRoleAssignmentsAddMutation = (
  options?: IMutationCallbacks<
    IBatchResult,
    IRoleAssignmentsAddVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<
    IBatchResult,
    XhandlerAxiosError,
    IRoleAssignmentsAddVariables
  >({
    mutationFn: ({ kind, id, roles, domain, contentObject }) =>
      settleBatch({
        items: roles,
        label: (role) => role,
        request: (role) =>
          kind === "user"
            ? addUserRole({
                path: { domain: DEFAULT_DOMAIN, userId: id },
                body: { role, domain, content_object: contentObject },
                throwOnError: true,
              })
            : addGroupRole({
                path: { domain: DEFAULT_DOMAIN, groupId: id },
                body: { role, domain, content_object: contentObject },
                throwOnError: true,
              }),
      }),
    onSuccess: async (data, variables) => {
      await invalidateAssignmentReads({
        queryClient,
        kind: variables.kind,
        id: variables.id,
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/** An assignment to remove from its user or group. */
export interface IRoleAssignmentRemoveVariables {
  kind: RoleAssignee;
  id: string;
  assignment: RoleAssignmentView;
}

/** `DELETE /users/{id}/roles/{assignmentId}` or the group's. */
export const useRoleAssignmentRemoveMutation = (
  options?: IMutationCallbacks<
    void,
    IRoleAssignmentRemoveVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<void, XhandlerAxiosError, IRoleAssignmentRemoveVariables>({
    mutationFn: async ({ kind, id, assignment }) => {
      if (kind === "user") {
        await removeUserRole({
          path: {
            domain: DEFAULT_DOMAIN,
            userId: id,
            assignmentId: assignmentIdOf(assignment),
          },
          throwOnError: true,
        });
      } else {
        await removeGroupRole({
          path: {
            domain: DEFAULT_DOMAIN,
            groupId: id,
            assignmentId: assignmentIdOf(assignment),
          },
          throwOnError: true,
        });
      }
    },
    onSuccess: async (data, variables) => {
      await invalidateAssignmentReads({
        queryClient,
        kind: variables.kind,
        id: variables.id,
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/** An assignment's id, the last segment of its `xh_href` (pulp identifies objects by href). */
export const assignmentIdOf = (assignment: RoleAssignmentView): string =>
  assignment.xh_href.split("/").filter(Boolean).at(-1) ?? "";
