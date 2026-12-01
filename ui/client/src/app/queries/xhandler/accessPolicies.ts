import type { UseQueryOptions } from "@tanstack/react-query";
import {
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";

import {
  type AccessPolicy,
  type AccessPolicyUpdate,
  listAccessPolicies,
  type ListAccessPoliciesData,
  type PageAccessPolicy,
  partialUpdateAccessPolicy,
  resetAccessPolicy,
} from "@app/client/xhandler";
import { DEFAULT_DOMAIN } from "@app/constants";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const AccessPoliciesQueryKey = "access-policies";

export type IAccessPolicyListParams = ListParams<ListAccessPoliciesData>;

/** Access policies are platform-wide: no domain in the key. */
export const accessPolicyKeys = {
  all: () => [AccessPoliciesQueryKey] as const,
  list: () => [...accessPolicyKeys.all(), "list"] as const,
  listQuery: (params: IAccessPolicyListParams) =>
    [...accessPolicyKeys.list(), params] as const,
};

type AccessPolicyListOptions = Omit<
  UseQueryOptions<PageAccessPolicy, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

export const accessPoliciesListQueryOptions = ({
  params,
  options,
}: {
  params: IAccessPolicyListParams;
  options?: AccessPolicyListOptions;
}) =>
  queryOptions<PageAccessPolicy, XhandlerAxiosError>({
    ...options,
    queryKey: accessPolicyKeys.listQuery(params),
    queryFn: async () =>
      (
        await listAccessPolicies({
          path: { domain: DEFAULT_DOMAIN },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

/** pulpcore's `GET /access_policies/` (superuser): `viewset_name` lookups, `customized`. */
export const useAccessPoliciesListQuery = ({
  params,
  options,
}: {
  params: IAccessPolicyListParams;
  options?: AccessPolicyListOptions;
}) => useQuery(accessPoliciesListQueryOptions({ params, options }));

/** The policy's pk, the last segment of its href. */
const policyId = (policy: AccessPolicy): string =>
  policy.xh_href.replace(/\/$/, "").split("/").pop() ?? "";

export interface IAccessPolicyUpdateVariables {
  policy: AccessPolicy;
  body: AccessPolicyUpdate;
}

/** pulpcore's `PATCH /access_policies/{pk}/`: the policy becomes customized. */
export const useAccessPolicyUpdateMutation = (
  options?: IMutationCallbacks<
    AccessPolicy,
    IAccessPolicyUpdateVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<
    AccessPolicy,
    XhandlerAxiosError,
    IAccessPolicyUpdateVariables
  >({
    mutationFn: async ({ policy, body }) =>
      (
        await partialUpdateAccessPolicy({
          path: { domain: DEFAULT_DOMAIN, policyId: policyId(policy) },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({
        queryKey: accessPolicyKeys.list(),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/** pulpcore's `POST /access_policies/{pk}/reset/`: back to the viewset's default. */
export const useAccessPolicyResetMutation = (
  options?: IMutationCallbacks<AccessPolicy, AccessPolicy, XhandlerAxiosError>,
) => {
  const queryClient = useQueryClient();
  return useMutation<AccessPolicy, XhandlerAxiosError, AccessPolicy>({
    mutationFn: async (policy) =>
      (
        await resetAccessPolicy({
          path: { domain: DEFAULT_DOMAIN, policyId: policyId(policy) },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({
        queryKey: accessPolicyKeys.list(),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};
