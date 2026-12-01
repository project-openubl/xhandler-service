import type { UseQueryOptions } from "@tanstack/react-query";
import {
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
  useSuspenseQuery,
} from "@tanstack/react-query";

import {
  getUser,
  listUsers,
  type ListUsersData,
  type PageUserView,
  updateUser,
  type UserView,
} from "@app/client/xhandler";
import { DEFAULT_DOMAIN } from "@app/constants";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const UsersQueryKey = "users";

export type IUserListParams = ListParams<ListUsersData>;

/** Users are platform-wide (mirrored from Keycloak at their first sign-in): no domain in the key. */
export const userKeys = {
  all: () => [UsersQueryKey] as const,
  list: () => [...userKeys.all(), "list"] as const,
  listQuery: (params: IUserListParams) => [...userKeys.list(), params] as const,
  detail: (userId: string) => [...userKeys.all(), "detail", userId] as const,
};

type UserListOptions = Omit<
  UseQueryOptions<PageUserView, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

export const usersListQueryOptions = ({
  params,
  options,
}: {
  params: IUserListParams;
  options?: UserListOptions;
}) =>
  queryOptions<PageUserView, XhandlerAxiosError>({
    ...options,
    queryKey: userKeys.listQuery(params),
    queryFn: async () =>
      (
        await listUsers({
          path: { domain: DEFAULT_DOMAIN },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

/** `GET /users` (`xhandler.view_user`): `username` contains, `email` and `is_active` filter. */
export const useUsersListQuery = ({
  params,
  options,
}: {
  params: IUserListParams;
  options?: UserListOptions;
}) => useQuery(usersListQueryOptions({ params, options }));

export const userDetailQueryOptions = ({ userId }: { userId: string }) =>
  queryOptions<UserView, XhandlerAxiosError>({
    queryKey: userKeys.detail(userId),
    queryFn: async () =>
      (
        await getUser({
          path: { domain: DEFAULT_DOMAIN, userId },
          throwOnError: true,
        })
      ).data,
  });

export const useSuspenseUserDetailQuery = ({ userId }: { userId: string }) =>
  useSuspenseQuery(userDetailQueryOptions({ userId }));

/** An activation change: the user and whether they stay active. */
export interface IUserActiveVariables {
  user: UserView;
  isActive: boolean;
}

/**
 * `PATCH /users/{id}` (`xhandler.change_user`): activates or deactivates a user; nobody
 * deactivates themselves (`409 cannot_deactivate_self`).
 */
export const useUserActiveMutation = (
  options?: IMutationCallbacks<
    UserView,
    IUserActiveVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<UserView, XhandlerAxiosError, IUserActiveVariables>({
    mutationFn: async ({ user, isActive }) =>
      (
        await updateUser({
          path: { domain: DEFAULT_DOMAIN, userId: user.id },
          body: { is_active: isActive },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({ queryKey: userKeys.all() });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};
