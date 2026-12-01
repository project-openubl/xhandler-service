import type { UseQueryOptions } from "@tanstack/react-query";
import { queryOptions, useQuery } from "@tanstack/react-query";

import {
  listSendingHolds,
  type ListSendingHoldsData,
  type PageSendingHold,
} from "@app/client/xhandler";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import type { ListParams } from "../utils/listParams";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const SendingHoldsQueryKey = "sending-holds";

export type ISendingHoldListParams = ListParams<ListSendingHoldsData>;

export const sendingHoldKeys = {
  all: () => [SendingHoldsQueryKey] as const,
  list: (domain: string) => [...sendingHoldKeys.all(), domain, "list"] as const,
  listQuery: (domain: string, params: ISendingHoldListParams) =>
    [...sendingHoldKeys.list(domain), params] as const,
};

type SendingHoldListOptions = Omit<
  UseQueryOptions<PageSendingHold, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/** `GET /sending-holds`: pauses of the domain's sending to SUNAT (the domain's or a company's). */
export const sendingHoldsListQueryOptions = ({
  domain,
  params,
  options,
}: {
  domain: string;
  params: ISendingHoldListParams;
  options?: SendingHoldListOptions;
}) =>
  queryOptions<PageSendingHold, XhandlerAxiosError>({
    ...options,
    queryKey: sendingHoldKeys.listQuery(domain, params),
    queryFn: async () =>
      (
        await listSendingHolds({
          path: { domain },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

export const useSendingHoldsListQuery = ({
  params,
  options,
}: {
  params: ISendingHoldListParams;
  options?: SendingHoldListOptions;
}) => {
  const domain = useSelectedDomain();
  return useQuery(sendingHoldsListQueryOptions({ domain, params, options }));
};
