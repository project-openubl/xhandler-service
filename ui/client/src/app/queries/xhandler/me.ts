import type { UseQueryOptions } from "@tanstack/react-query";
import { queryOptions, useQuery } from "@tanstack/react-query";

import { getMe, type MeView } from "@app/client/xhandler";
import { DEFAULT_DOMAIN } from "@app/constants";

import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const MeQueryKey = "me";

export const meKeys = {
  all: () => [MeQueryKey] as const,
};

/** `GET /api/v1/me`: the caller, whether they are a platform admin, and their global permissions. */
export const meQueryOptions = queryOptions<MeView, XhandlerAxiosError>({
  queryKey: meKeys.all(),
  queryFn: async () =>
    (await getMe({ path: { domain: DEFAULT_DOMAIN }, throwOnError: true }))
      .data,
  staleTime: 60 * 1000,
});

/** `options.enabled` lets the shell skip it while xhandler-service is down. */
export const useMeQuery = ({
  options,
}: {
  options?: Omit<
    UseQueryOptions<MeView, XhandlerAxiosError>,
    "queryKey" | "queryFn"
  >;
} = {}) => useQuery({ ...options, ...meQueryOptions });
