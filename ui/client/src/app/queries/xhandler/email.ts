import type { UseQueryOptions } from "@tanstack/react-query";
import {
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";

import {
  addSenderDomain,
  listEmailSuppressions,
  listSenderDomains,
  removeEmailSuppression,
  type SenderDomainView,
  type Suppression,
  verifySenderDomain,
} from "@app/client/xhandler";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const EmailQueryKey = "email";

export const emailKeys = {
  all: () => [EmailQueryKey] as const,
  senderDomains: (domain: string) =>
    [...emailKeys.all(), domain, "sender-domains"] as const,
  suppressions: (domain: string) =>
    [...emailKeys.all(), domain, "suppressions"] as const,
};

type SenderDomainListOptions = Omit<
  UseQueryOptions<SenderDomainView[], XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/** `GET /sender-domains`: unpaged by the API (a domain has a handful). */
export const senderDomainsListQueryOptions = ({
  domain,
  options,
}: {
  domain: string;
  options?: SenderDomainListOptions;
}) =>
  queryOptions<SenderDomainView[], XhandlerAxiosError>({
    ...options,
    queryKey: emailKeys.senderDomains(domain),
    queryFn: async () =>
      (await listSenderDomains({ path: { domain }, throwOnError: true })).data,
  });

export const useSenderDomainsListQuery = ({
  options,
}: {
  options?: SenderDomainListOptions;
}) => {
  const domain = useSelectedDomain();
  return useQuery(senderDomainsListQueryOptions({ domain, options }));
};

type SuppressionListOptions = Omit<
  UseQueryOptions<Suppression[], XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/** `GET /email-suppressions`: addresses that bounced or complained, unpaged by the API. */
export const emailSuppressionsListQueryOptions = ({
  domain,
  options,
}: {
  domain: string;
  options?: SuppressionListOptions;
}) =>
  queryOptions<Suppression[], XhandlerAxiosError>({
    ...options,
    queryKey: emailKeys.suppressions(domain),
    queryFn: async () =>
      (
        await listEmailSuppressions({
          path: { domain },
          throwOnError: true,
        })
      ).data,
  });

export const useEmailSuppressionsListQuery = ({
  options,
}: {
  options?: SuppressionListOptions;
}) => {
  const domain = useSelectedDomain();
  return useQuery(emailSuppressionsListQueryOptions({ domain, options }));
};

export interface ISenderDomainAddVariables {
  domain: string;
  idempotencyKey: string;
}

/** `POST /sender-domains` (admin): `201` with the TXT record to publish (or the existing one). */
export const useSenderDomainAddMutation = (
  options?: IMutationCallbacks<
    SenderDomainView,
    ISenderDomainAddVariables,
    XhandlerAxiosError
  >,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<
    SenderDomainView,
    XhandlerAxiosError,
    ISenderDomainAddVariables
  >({
    mutationFn: async ({ domain: senderDomain, idempotencyKey }) =>
      (
        await addSenderDomain({
          path: { domain },
          body: { domain: senderDomain },
          headers: { "Idempotency-Key": idempotencyKey },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({
        queryKey: emailKeys.senderDomains(domain),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/** `POST /sender-domains/{senderDomain}/verify` (admin): looks the TXT record up now. */
export const useSenderDomainVerifyMutation = (
  options?: IMutationCallbacks<
    SenderDomainView,
    SenderDomainView,
    XhandlerAxiosError
  >,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<SenderDomainView, XhandlerAxiosError, SenderDomainView>({
    mutationFn: async (senderDomain) =>
      (
        await verifySenderDomain({
          path: { domain, senderDomain: senderDomain.domain ?? "" },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, senderDomain) => {
      await queryClient.invalidateQueries({
        queryKey: emailKeys.senderDomains(domain),
      });
      await options?.onSuccess?.(data, senderDomain);
    },
    onError: options?.onError,
  });
};

/** `DELETE /email-suppressions/{address}` (admin): mail goes to the address again. */
export const useEmailSuppressionRemoveMutation = (
  options?: IMutationCallbacks<void, Suppression, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<void, XhandlerAxiosError, Suppression>({
    mutationFn: async (suppression) => {
      await removeEmailSuppression({
        path: { domain, address: suppression.address ?? "" },
        throwOnError: true,
      });
    },
    onSuccess: async (data, suppression) => {
      await queryClient.invalidateQueries({
        queryKey: emailKeys.suppressions(domain),
      });
      await options?.onSuccess?.(data, suppression);
    },
    onError: options?.onError,
  });
};
