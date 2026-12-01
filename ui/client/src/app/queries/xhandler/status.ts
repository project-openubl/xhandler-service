import { queryOptions, useQuery } from "@tanstack/react-query";

import { setDomainsEnabled } from "@app/axios-config/apiInit";
import { getStatus, type Status } from "@app/client/xhandler";

import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const XhandlerStatusQueryKey = "xhandler-status";

/** `GET /api/v1/status`: public, gates the xhandler navigation (ADR 0001). */
export const xhandlerStatusQueryOptions = queryOptions<
  Status,
  XhandlerAxiosError
>({
  queryKey: [XhandlerStatusQueryKey],
  queryFn: async () => {
    const status = (await getStatus({ throwOnError: true })).data;
    // pulp's paths: with domains disabled the API has no domain segment
    setDomainsEnabled(status.domain_enabled ?? false);
    return status;
  },
  staleTime: 60 * 1000,
  // A failed status is shown at once; the next poll tries again.
  retry: false,
  refetchInterval: 60 * 1000,
});

export const useXhandlerStatusQuery = () =>
  useQuery(xhandlerStatusQueryOptions);
