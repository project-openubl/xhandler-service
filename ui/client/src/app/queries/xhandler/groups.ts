import type { UseQueryOptions } from "@tanstack/react-query";
import {
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
  useSuspenseQuery,
} from "@tanstack/react-query";

import {
  addGroupUser,
  createGroup,
  deleteGroup,
  getGroup,
  type GroupView,
  listGroups,
  type ListGroupsData,
  listGroupUsers,
  type ListGroupUsersData,
  type PageGroupUserView,
  type PageGroupView,
  removeGroupUser,
  updateGroup,
} from "@app/client/xhandler";
import { DEFAULT_DOMAIN } from "@app/constants";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";
import { type IBatchResult, settleBatch } from "../utils/settleBatch";
import { roleAssignmentKeys } from "./roleAssignments";
import { userKeys } from "./users";

export const GroupsQueryKey = "groups";

export type IGroupListParams = ListParams<ListGroupsData>;
export type IGroupUserListParams = ListParams<ListGroupUsersData>;

/** Groups are platform-wide: no domain in the key. */
export const groupKeys = {
  all: () => [GroupsQueryKey] as const,
  list: () => [...groupKeys.all(), "list"] as const,
  listQuery: (params: IGroupListParams) =>
    [...groupKeys.list(), params] as const,
  detail: (groupId: string) => [...groupKeys.all(), "detail", groupId] as const,
  users: (groupId: string) => [...groupKeys.detail(groupId), "users"] as const,
  usersQuery: (groupId: string, params: IGroupUserListParams) =>
    [...groupKeys.users(groupId), params] as const,
};

type GroupListOptions = Omit<
  UseQueryOptions<PageGroupView, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

export const groupsListQueryOptions = ({
  params,
  options,
}: {
  params: IGroupListParams;
  options?: GroupListOptions;
}) =>
  queryOptions<PageGroupView, XhandlerAxiosError>({
    ...options,
    queryKey: groupKeys.listQuery(params),
    queryFn: async () =>
      (
        await listGroups({
          path: { domain: DEFAULT_DOMAIN },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

/** `GET /groups` (`xhandler.view_group`): `name` contains. */
export const useGroupsListQuery = ({
  params,
  options,
}: {
  params: IGroupListParams;
  options?: GroupListOptions;
}) => useQuery(groupsListQueryOptions({ params, options }));

export const groupDetailQueryOptions = ({ groupId }: { groupId: string }) =>
  queryOptions<GroupView, XhandlerAxiosError>({
    queryKey: groupKeys.detail(groupId),
    queryFn: async () =>
      (
        await getGroup({
          path: { domain: DEFAULT_DOMAIN, groupId },
          throwOnError: true,
        })
      ).data,
  });

export const useSuspenseGroupDetailQuery = ({ groupId }: { groupId: string }) =>
  useSuspenseQuery(groupDetailQueryOptions({ groupId }));

export const groupUsersListQueryOptions = ({
  groupId,
  params,
}: {
  groupId: string;
  params: IGroupUserListParams;
}) =>
  queryOptions<PageGroupUserView, XhandlerAxiosError>({
    queryKey: groupKeys.usersQuery(groupId, params),
    queryFn: async () =>
      (
        await listGroupUsers({
          path: { domain: DEFAULT_DOMAIN, groupId },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

/** `GET /groups/{id}/users` (`xhandler.view_group`). */
export const useGroupUsersListQuery = ({
  groupId,
  params,
}: {
  groupId: string;
  params: IGroupUserListParams;
}) => useQuery(groupUsersListQueryOptions({ groupId, params }));

/** `POST /groups` (`xhandler.add_group`): `409 name_taken` for a name in use. */
export const useGroupCreateMutation = (
  options?: IMutationCallbacks<GroupView, string, XhandlerAxiosError>,
) => {
  const queryClient = useQueryClient();
  return useMutation<GroupView, XhandlerAxiosError, string>({
    mutationFn: async (name) =>
      (
        await createGroup({
          path: { domain: DEFAULT_DOMAIN },
          body: { name },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, name) => {
      await queryClient.invalidateQueries({ queryKey: groupKeys.list() });
      await options?.onSuccess?.(data, name);
    },
    onError: options?.onError,
  });
};

/** A rename: the group and its new name. */
export interface IGroupRenameVariables {
  group: GroupView;
  name: string;
}

/** `PATCH /groups/{id}` (`xhandler.change_group`): renames; `409 name_taken`. */
export const useGroupRenameMutation = (
  options?: IMutationCallbacks<
    GroupView,
    IGroupRenameVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<GroupView, XhandlerAxiosError, IGroupRenameVariables>({
    mutationFn: async ({ group, name }) =>
      (
        await updateGroup({
          path: { domain: DEFAULT_DOMAIN, groupId: group.id },
          body: { name },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      // Users list their groups by name
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: groupKeys.all() }),
        queryClient.invalidateQueries({ queryKey: userKeys.all() }),
      ]);
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/** `DELETE /groups/{id}` (`xhandler.delete_group`): its users lose the roles it gave them. */
export const useGroupDeleteMutation = (
  options?: IMutationCallbacks<void, GroupView, XhandlerAxiosError>,
) => {
  const queryClient = useQueryClient();
  return useMutation<void, XhandlerAxiosError, GroupView>({
    mutationFn: async (group) => {
      await deleteGroup({
        path: { domain: DEFAULT_DOMAIN, groupId: group.id },
        throwOnError: true,
      });
    },
    onSuccess: async (data, group) => {
      queryClient.removeQueries({ queryKey: groupKeys.detail(group.id) });
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: groupKeys.list() }),
        queryClient.invalidateQueries({ queryKey: userKeys.all() }),
        queryClient.invalidateQueries({ queryKey: roleAssignmentKeys.all() }),
      ]);
      await options?.onSuccess?.(data, group);
    },
    onError: options?.onError,
  });
};

/** Users to add to a group, by username. */
export interface IGroupUsersAddVariables {
  groupId: string;
  usernames: string[];
}

/**
 * `POST /groups/{id}/users` once per username (`xhandler.change_group`); each settles on its own,
 * so failures (`unknown_user`, `user_inactive`) arrive in the result, never in `onError`.
 */
export const useGroupUsersAddMutation = (
  options?: IMutationCallbacks<
    IBatchResult,
    IGroupUsersAddVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<IBatchResult, XhandlerAxiosError, IGroupUsersAddVariables>(
    {
      mutationFn: ({ groupId, usernames }) =>
        settleBatch({
          items: usernames,
          label: (username) => username,
          request: (username) =>
            addGroupUser({
              path: { domain: DEFAULT_DOMAIN, groupId },
              body: { username },
              throwOnError: true,
            }),
        }),
      onSuccess: async (data, variables) => {
        await Promise.all([
          // The detail carries user_count; its users list sits under it
          queryClient.invalidateQueries({
            queryKey: groupKeys.detail(variables.groupId),
          }),
          queryClient.invalidateQueries({ queryKey: userKeys.all() }),
        ]);
        await options?.onSuccess?.(data, variables);
      },
      onError: options?.onError,
    },
  );
};

/** A user to take out of a group. */
export interface IGroupUserRemoveVariables {
  groupId: string;
  userId: string;
  /** For the toast. */
  username: string;
}

/** `DELETE /groups/{id}/users/{userId}` (`xhandler.change_group`). */
export const useGroupUserRemoveMutation = (
  options?: IMutationCallbacks<
    void,
    IGroupUserRemoveVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<void, XhandlerAxiosError, IGroupUserRemoveVariables>({
    mutationFn: async ({ groupId, userId }) => {
      await removeGroupUser({
        path: { domain: DEFAULT_DOMAIN, groupId, userId },
        throwOnError: true,
      });
    },
    onSuccess: async (data, variables) => {
      await Promise.all([
        // The detail carries user_count; its users list sits under it
        queryClient.invalidateQueries({
          queryKey: groupKeys.detail(variables.groupId),
        }),
        queryClient.invalidateQueries({ queryKey: userKeys.all() }),
      ]);
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/** One user to add to several groups. */
export interface IUserGroupsAddVariables {
  username: string;
  groups: { id: string; name: string }[];
}

/** `POST /groups/{id}/users` once per group (`xhandler.change_group`), settled one by one. */
export const useUserGroupsAddMutation = (
  options?: IMutationCallbacks<
    IBatchResult,
    IUserGroupsAddVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<IBatchResult, XhandlerAxiosError, IUserGroupsAddVariables>(
    {
      mutationFn: ({ username, groups }) =>
        settleBatch({
          items: groups,
          label: (group) => group.name,
          request: (group) =>
            addGroupUser({
              path: { domain: DEFAULT_DOMAIN, groupId: group.id },
              body: { username },
              throwOnError: true,
            }),
        }),
      onSuccess: async (data, variables) => {
        await Promise.all([
          queryClient.invalidateQueries({ queryKey: groupKeys.all() }),
          queryClient.invalidateQueries({ queryKey: userKeys.all() }),
        ]);
        await options?.onSuccess?.(data, variables);
      },
      onError: options?.onError,
    },
  );
};
