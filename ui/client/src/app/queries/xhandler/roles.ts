import type { UseQueryOptions } from "@tanstack/react-query";
import {
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";

import {
  createRole,
  deleteRole,
  listPermissions,
  listRoles,
  type ListRolesData,
  type PageRoleView,
  type PermissionView,
  type RoleRequest,
  type RoleUpdate,
  type RoleView,
  updateRole,
} from "@app/client/xhandler";
import { DEFAULT_DOMAIN } from "@app/constants";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";
import { domainRoleKeys } from "./domainRoles";
import { roleAssignmentKeys } from "./roleAssignments";

export const RolesQueryKey = "roles";
export const PermissionsQueryKey = "permissions";

export type IRoleListParams = ListParams<ListRolesData>;

/** Roles are platform-wide: no domain in the key. */
export const roleKeys = {
  all: () => [RolesQueryKey] as const,
  list: () => [...roleKeys.all(), "list"] as const,
  listQuery: (params: IRoleListParams) => [...roleKeys.list(), params] as const,
};

export const permissionKeys = {
  all: () => [PermissionsQueryKey] as const,
};

type RoleListOptions = Omit<
  UseQueryOptions<PageRoleView, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

export const rolesListQueryOptions = ({
  params,
  options,
}: {
  params: IRoleListParams;
  options?: RoleListOptions;
}) =>
  queryOptions<PageRoleView, XhandlerAxiosError>({
    ...options,
    queryKey: roleKeys.listQuery(params),
    queryFn: async () =>
      (
        await listRoles({
          path: { domain: DEFAULT_DOMAIN },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

/** `GET /roles` (`xhandler.view_role`): `name` contains, `locked` filters. */
export const useRolesListQuery = ({
  params,
  options,
}: {
  params: IRoleListParams;
  options?: RoleListOptions;
}) => useQuery(rolesListQueryOptions({ params, options }));

/**
 * `GET /permissions`: every permission a role can hold, with its scope. A fixed catalog
 * (unpaged), read whole and kept.
 */
export const permissionsQueryOptions = queryOptions<
  PermissionView[],
  XhandlerAxiosError
>({
  queryKey: permissionKeys.all(),
  queryFn: async () =>
    (
      await listPermissions({
        path: { domain: DEFAULT_DOMAIN },
        throwOnError: true,
      })
    ).data,
  staleTime: Infinity,
});

export const usePermissionsQuery = () => useQuery(permissionsQueryOptions);

/** Role changes show up in assignments (description, permissions): refresh them too. */
const invalidateRoleReads = (queryClient: ReturnType<typeof useQueryClient>) =>
  Promise.all([
    queryClient.invalidateQueries({ queryKey: roleKeys.all() }),
    queryClient.invalidateQueries({ queryKey: roleAssignmentKeys.all() }),
    queryClient.invalidateQueries({ queryKey: domainRoleKeys.all() }),
  ]);

/** `POST /roles` (`xhandler.add_role`): `409 name_taken`, `422 unknown_permission`. */
export const useRoleCreateMutation = (
  options?: IMutationCallbacks<RoleView, RoleRequest, XhandlerAxiosError>,
) => {
  const queryClient = useQueryClient();
  return useMutation<RoleView, XhandlerAxiosError, RoleRequest>({
    mutationFn: async (body) =>
      (
        await createRole({
          path: { domain: DEFAULT_DOMAIN },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, body) => {
      await queryClient.invalidateQueries({ queryKey: roleKeys.all() });
      await options?.onSuccess?.(data, body);
    },
    onError: options?.onError,
  });
};

/** A role change: the role and the fields to change. */
export interface IRoleUpdateVariables {
  role: RoleView;
  body: RoleUpdate;
}

/** `PATCH /roles/{id}` (`xhandler.change_role`): locked roles answer `403 role_locked`. */
export const useRoleUpdateMutation = (
  options?: IMutationCallbacks<
    RoleView,
    IRoleUpdateVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<RoleView, XhandlerAxiosError, IRoleUpdateVariables>({
    mutationFn: async ({ role, body }) =>
      (
        await updateRole({
          path: { domain: DEFAULT_DOMAIN, roleId: role.id },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await invalidateRoleReads(queryClient);
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/** `DELETE /roles/{id}` (`xhandler.delete_role`): locked roles answer `403 role_locked`. */
export const useRoleDeleteMutation = (
  options?: IMutationCallbacks<void, RoleView, XhandlerAxiosError>,
) => {
  const queryClient = useQueryClient();
  return useMutation<void, XhandlerAxiosError, RoleView>({
    mutationFn: async (role) => {
      await deleteRole({
        path: { domain: DEFAULT_DOMAIN, roleId: role.id },
        throwOnError: true,
      });
    },
    onSuccess: async (data, role) => {
      await invalidateRoleReads(queryClient);
      await options?.onSuccess?.(data, role);
    },
    onError: options?.onError,
  });
};
