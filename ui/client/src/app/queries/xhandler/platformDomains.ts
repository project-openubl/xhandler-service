import type { UseQueryOptions } from "@tanstack/react-query";
import {
  keepPreviousData,
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
  useSuspenseQuery,
} from "@tanstack/react-query";

import {
  type BulkRetry,
  type CompanyView,
  type Count,
  createEmailSuppression,
  createSendingHold,
  deleteSendingHold,
  type EmailSuppression,
  listCompanies,
  listDomains,
  type ListDomainsData,
  listSendingHolds,
  type PageDomain,
  retryDocuments,
  type SendingHold,
  type Suppression,
} from "@app/client/xhandler";
import { DEFAULT_DOMAIN } from "@app/constants";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const AdminDomainsQueryKey = "platform-domains";

export type IAdminDomainListParams = ListParams<ListDomainsData>;

/**
 * A domain as the platform console shows it (pulpcore's superuser sees every domain through the
 * ordinary domain API): its data, whether its sending is paused and how many companies it has.
 */
export interface IPlatformDomain {
  name: string;
  description?: string | null;
  created_at?: string;
  /** Whether a hold pauses the whole domain's sending (sending holds). */
  sending_paused: boolean;
  companies: number;
}

/** A company of a domain with whether a hold pauses its sending. */
export type IPlatformCompany = CompanyView & { sending_paused: boolean };

/** Query-key factory of the platform console's domain reads; a prefix invalidates every variant. */
export const adminDomainKeys = {
  all: () => [AdminDomainsQueryKey] as const,
  list: () => [...adminDomainKeys.all(), "list"] as const,
  listQuery: (params: IAdminDomainListParams) =>
    [...adminDomainKeys.list(), params] as const,
  detail: (domain: string) =>
    [...adminDomainKeys.all(), "detail", domain] as const,
  companies: (domain: string) =>
    [...adminDomainKeys.detail(domain), "companies"] as const,
};

type AdminDomainListOptions = Omit<
  UseQueryOptions<PageDomain, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/** `GET /{default}/api/v1/domains/`: every domain (the superuser's view), paged and searchable by name. */
export const adminDomainListQueryOptions = ({
  params,
  options,
}: {
  params: IAdminDomainListParams;
  options?: AdminDomainListOptions;
}) =>
  queryOptions<PageDomain, XhandlerAxiosError>({
    placeholderData: keepPreviousData,
    ...options,
    queryKey: adminDomainKeys.listQuery(params),
    queryFn: async () =>
      (
        await listDomains({
          path: { domain: DEFAULT_DOMAIN },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

export const useAdminDomainListQuery = ({
  params,
  options,
}: {
  params: IAdminDomainListParams;
  options?: AdminDomainListOptions;
}) => useQuery(adminDomainListQueryOptions({ params, options }));

/** The domain-wide hold of a domain, if any (`company__isnull=true`). */
const domainHold = async (domain: string): Promise<SendingHold | undefined> =>
  (
    await listSendingHolds({
      path: { domain },
      query: { company__isnull: "true", limit: 1 },
      throwOnError: true,
    })
  ).data.results?.[0];

/**
 * One domain by name, with its domain-wide hold and number of companies. The companies read comes
 * first: an unknown domain is its 404 (the domain resolves in the path, as pulpcore's).
 */
export const adminDomainDetailQueryOptions = ({ domain }: { domain: string }) =>
  queryOptions<IPlatformDomain, XhandlerAxiosError>({
    queryKey: adminDomainKeys.detail(domain),
    queryFn: async () => {
      const companies = await listCompanies({
        path: { domain },
        query: { limit: 1 },
        throwOnError: true,
      });
      const [found, hold] = await Promise.all([
        listDomains({
          path: { domain: DEFAULT_DOMAIN },
          query: { name: domain, limit: 1 },
          throwOnError: true,
        }),
        domainHold(domain),
      ]);
      const row = found.data.results?.[0];
      return {
        name: row?.name ?? domain,
        description: row?.description,
        created_at: row?.xh_created,
        sending_paused: !!hold,
        companies: companies.data.count ?? 0,
      };
    },
  });

export const useSuspenseAdminDomainDetailQuery = ({
  domain,
}: {
  domain: string;
}) => useSuspenseQuery(adminDomainDetailQueryOptions({ domain }));

/**
 * The domain's companies with their holds. A domain has few companies: read as one page of 100
 * (the console acts on them one by one).
 */
export const adminDomainCompaniesQueryOptions = ({
  domain,
}: {
  domain: string;
}) =>
  queryOptions<IPlatformCompany[], XhandlerAxiosError>({
    queryKey: adminDomainKeys.companies(domain),
    queryFn: async () => {
      const [companies, holds] = await Promise.all([
        listCompanies({
          path: { domain },
          query: { limit: 100 },
          throwOnError: true,
        }),
        listSendingHolds({
          path: { domain },
          query: { company__isnull: "false", limit: 100 },
          throwOnError: true,
        }),
      ]);
      const held = new Set(
        (holds.data.results ?? []).map((h) => lastSegment(h.company)),
      );
      return (companies.data.results ?? []).map((c) => ({
        ...c,
        sending_paused: held.has(c.id ?? ""),
      }));
    },
  });

type AdminCompaniesOptions = Omit<
  UseQueryOptions<IPlatformCompany[], XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

export const useAdminDomainCompaniesQuery = ({
  domain,
  options,
}: {
  domain: string;
  options?: AdminCompaniesOptions;
}) => useQuery({ ...options, ...adminDomainCompaniesQueryOptions({ domain }) });

/** The id at the end of an href (`…/sending-holds/<id>/`). */
const lastSegment = (href: string | null | undefined) =>
  (href ?? "").replace(/\/$/, "").split("/").pop() ?? "";

/** Removes the hold of a domain (`companyId` absent) or of one company, if there is one. */
const releaseHold = async ({
  domain,
  companyId,
}: {
  domain: string;
  companyId?: string;
}) => {
  const hold = companyId
    ? (
        await listSendingHolds({
          path: { domain },
          query: { company: `prn:xhandler.company:${companyId}`, limit: 1 },
          throwOnError: true,
        })
      ).data.results?.[0]
    : await domainHold(domain);
  const holdId = lastSegment(hold?.xh_href);
  if (holdId) {
    await deleteSendingHold({
      path: { domain, holdId },
      throwOnError: true,
    });
  }
};

/** `POST …/sending-holds` (pause) or `DELETE …/sending-holds/{id}` (resume) for the whole domain. */
export const useAdminDomainSendingMutation = (
  domain: string,
  options?: IMutationCallbacks<void, boolean, XhandlerAxiosError>,
) => {
  const queryClient = useQueryClient();
  return useMutation<void, XhandlerAxiosError, boolean>({
    mutationFn: async (hold) => {
      if (hold) {
        await createSendingHold({
          path: { domain },
          body: {},
          throwOnError: true,
        });
      } else {
        await releaseHold({ domain });
      }
    },
    onSuccess: async (data, hold) => {
      await queryClient.invalidateQueries({
        queryKey: adminDomainKeys.detail(domain),
      });
      await options?.onSuccess?.(data, hold);
    },
    onError: options?.onError,
  });
};

export interface IAdminCompanyHoldVariables {
  companyId: string;
  hold: boolean;
}

/** Pauses (`POST …/sending-holds` with the company) or resumes one company's sending. */
export const useAdminCompanySendingMutation = (
  domain: string,
  options?: IMutationCallbacks<
    void,
    IAdminCompanyHoldVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<void, XhandlerAxiosError, IAdminCompanyHoldVariables>({
    mutationFn: async ({ companyId, hold }) => {
      if (hold) {
        await createSendingHold({
          path: { domain },
          body: { company: `prn:xhandler.company:${companyId}` },
          throwOnError: true,
        });
      } else {
        await releaseHold({ domain, companyId });
      }
    },
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({
        queryKey: adminDomainKeys.companies(domain),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/**
 * `POST /{domain}/api/v1/documents/retry` (superuser): makes due now the domain's documents still
 * being sent (by company, status and issue dates, all optional); answers how many.
 */
export const useAdminRetryDomainDocumentsMutation = (
  domain: string,
  options?: IMutationCallbacks<Count, BulkRetry, XhandlerAxiosError>,
) =>
  useMutation<Count, XhandlerAxiosError, BulkRetry>({
    mutationFn: async (body) =>
      (
        await retryDocuments({
          path: { domain },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: options?.onSuccess,
    onError: options?.onError,
  });

/** `POST /{domain}/api/v1/email-suppressions` (superuser): stops emails to an address (bounce, complaint). */
export const useAdminSuppressEmailMutation = (
  domain: string,
  options?: IMutationCallbacks<
    Suppression,
    EmailSuppression,
    XhandlerAxiosError
  >,
) =>
  useMutation<Suppression, XhandlerAxiosError, EmailSuppression>({
    mutationFn: async (body) =>
      (
        await createEmailSuppression({
          path: { domain },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: options?.onSuccess,
    onError: options?.onError,
  });
