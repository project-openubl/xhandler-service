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
  adminCancelDomainExit,
  type AdminCompany,
  type AdminDomain,
  adminGetDomain,
  adminHoldCompanySending,
  adminHoldDomainSending,
  adminListDomainCompanies,
  adminListDomains,
  type AdminListDomainsData,
  adminReleaseCompanySending,
  adminReleaseDomainSending,
  adminRetryDomainDocuments,
  adminSetDomainArchivePlan,
  adminSetDomainAuditHold,
  adminSuppressEmail,
  type BulkRetry,
  type CompanySending,
  type Count,
  type DomainArchivePlan,
  type DomainAuditHold,
  type DomainSending,
  type DomainStatus,
  type EmailSuppression,
  type PageAdminDomain,
} from "@app/client/xhandler-admin";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const AdminDomainsQueryKey = "admin-domains";

export type IAdminDomainListParams = ListParams<AdminListDomainsData>;

/** Query-key factory mirroring `/api/admin/v1/domains`; a prefix invalidates every variant. */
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
  UseQueryOptions<PageAdminDomain, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/**
 * `GET /api/admin/v1/domains` (platform-admin): every domain as the platform sees it, newest
 * first, searchable by name (`q`), paged by `limit`/`offset` without a total.
 */
export const adminDomainListQueryOptions = ({
  params,
  options,
}: {
  params: IAdminDomainListParams;
  options?: AdminDomainListOptions;
}) =>
  queryOptions<PageAdminDomain, XhandlerAxiosError>({
    placeholderData: keepPreviousData,
    ...options,
    queryKey: adminDomainKeys.listQuery(params),
    queryFn: async () =>
      (await adminListDomains({ query: params, throwOnError: true })).data,
  });

export const useAdminDomainListQuery = ({
  params,
  options,
}: {
  params: IAdminDomainListParams;
  options?: AdminDomainListOptions;
}) => useQuery(adminDomainListQueryOptions({ params, options }));

type AdminDomainOptions = Omit<
  UseQueryOptions<AdminDomain, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/** `GET /api/admin/v1/domains/{id}`: one domain, its holds and number of companies. */
export const adminDomainDetailQueryOptions = ({
  domain,
  options,
}: {
  domain: string;
  options?: AdminDomainOptions;
}) =>
  queryOptions<AdminDomain, XhandlerAxiosError>({
    ...options,
    queryKey: adminDomainKeys.detail(domain),
    queryFn: async () =>
      (await adminGetDomain({ path: { domain }, throwOnError: true })).data,
  });

export const useAdminDomainDetailQuery = ({
  domain,
  options,
}: {
  domain: string;
  options?: AdminDomainOptions;
}) =>
  useQuery({
    ...adminDomainDetailQueryOptions({ domain, options }),
    enabled: !!domain && (options?.enabled ?? true),
  });

export const useSuspenseAdminDomainDetailQuery = ({
  domain,
}: {
  domain: string;
}) => useSuspenseQuery(adminDomainDetailQueryOptions({ domain }));

type AdminCompaniesOptions = Omit<
  UseQueryOptions<AdminCompany[], XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/**
 * `GET /api/admin/v1/domains/{id}/companies`: the domain's companies, unpaged. Each read is
 * recorded in the domain's audit log (`domain.companies_listed`), so it runs on demand only.
 */
export const adminDomainCompaniesQueryOptions = ({
  domain,
  options,
}: {
  domain: string;
  options?: AdminCompaniesOptions;
}) =>
  queryOptions<AdminCompany[], XhandlerAxiosError>({
    ...options,
    queryKey: adminDomainKeys.companies(domain),
    queryFn: async () =>
      (
        await adminListDomainCompanies({
          path: { domain },
          throwOnError: true,
        })
      ).data,
  });

export const useAdminDomainCompaniesQuery = ({
  domain,
  options,
}: {
  domain: string;
  options?: AdminCompaniesOptions;
}) => useQuery(adminDomainCompaniesQueryOptions({ domain, options }));

/** Re-reads the domain (detail and lists) after a write that changes what the platform sees. */
const useInvalidateAdminDomain = () => {
  const queryClient = useQueryClient();
  return async (domain: string) => {
    await queryClient.invalidateQueries({
      queryKey: adminDomainKeys.detail(domain),
    });
    await queryClient.invalidateQueries({ queryKey: adminDomainKeys.list() });
  };
};

/** `POST …/domains/{id}/hold` or `…/release`: pauses or resumes every send of the domain. */
export const useAdminDomainSendingMutation = (
  domain: string,
  options?: IMutationCallbacks<DomainSending, boolean, XhandlerAxiosError>,
) => {
  const invalidate = useInvalidateAdminDomain();
  return useMutation<DomainSending, XhandlerAxiosError, boolean>({
    mutationFn: async (hold) =>
      (
        await (hold ? adminHoldDomainSending : adminReleaseDomainSending)({
          path: { domain },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, hold) => {
      await invalidate(domain);
      await options?.onSuccess?.(data, hold);
    },
    onError: options?.onError,
  });
};

export interface IAdminCompanyHoldVariables {
  companyId: string;
  hold: boolean;
}

/** `POST …/companies/{id}/hold` or `…/release`: pauses or resumes one company's sends. */
export const useAdminCompanySendingMutation = (
  domain: string,
  options?: IMutationCallbacks<
    CompanySending,
    IAdminCompanyHoldVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<
    CompanySending,
    XhandlerAxiosError,
    IAdminCompanyHoldVariables
  >({
    mutationFn: async ({ companyId, hold }) =>
      (
        await (hold ? adminHoldCompanySending : adminReleaseCompanySending)({
          path: { domain, companyId },
          throwOnError: true,
        })
      ).data,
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
 * `POST …/domains/{id}/retry`: makes due now the domain's documents still being sent (by
 * company, status and issue dates, all optional); answers how many.
 */
export const useAdminRetryDomainDocumentsMutation = (
  domain: string,
  options?: IMutationCallbacks<Count, BulkRetry, XhandlerAxiosError>,
) =>
  useMutation<Count, XhandlerAxiosError, BulkRetry>({
    mutationFn: async (body) =>
      (
        await adminRetryDomainDocuments({
          path: { domain },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: options?.onSuccess,
    onError: options?.onError,
  });

/** `POST …/domains/{id}/email-suppressions`: stops emails to an address (bounce, complaint). */
export const useAdminSuppressEmailMutation = (
  domain: string,
  options?: IMutationCallbacks<
    EmailSuppression,
    EmailSuppression,
    XhandlerAxiosError
  >,
) =>
  useMutation<EmailSuppression, XhandlerAxiosError, EmailSuppression>({
    mutationFn: async (body) =>
      (
        await adminSuppressEmail({
          path: { domain },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: options?.onSuccess,
    onError: options?.onError,
  });

/** `PUT /data-protection/domains/{id}/audit-hold`: keeps the domain's data past its deletion date. */
export const useAdminSetAuditHoldMutation = (
  domain: string,
  options?: IMutationCallbacks<DomainAuditHold, boolean, XhandlerAxiosError>,
) => {
  const invalidate = useInvalidateAdminDomain();
  return useMutation<DomainAuditHold, XhandlerAxiosError, boolean>({
    mutationFn: async (auditHold) =>
      (
        await adminSetDomainAuditHold({
          path: { domain },
          body: { audit_hold: auditHold },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, auditHold) => {
      await invalidate(domain);
      await options?.onSuccess?.(data, auditHold);
    },
    onError: options?.onError,
  });
};

/** `PUT /data-protection/domains/{id}/archive-plan`: an exited domain kept with no deletion date. */
export const useAdminSetArchivePlanMutation = (
  domain: string,
  options?: IMutationCallbacks<DomainArchivePlan, boolean, XhandlerAxiosError>,
) => {
  const invalidate = useInvalidateAdminDomain();
  return useMutation<DomainArchivePlan, XhandlerAxiosError, boolean>({
    mutationFn: async (archivePlan) =>
      (
        await adminSetDomainArchivePlan({
          path: { domain },
          body: { archive_plan: archivePlan },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, archivePlan) => {
      await invalidate(domain);
      await options?.onSuccess?.(data, archivePlan);
    },
    onError: options?.onError,
  });
};

/** `POST /data-protection/domains/{id}/exit/cancel`: an exited domain becomes active again. */
export const useAdminCancelDomainExitMutation = (
  domain: string,
  options?: IMutationCallbacks<DomainStatus, void, XhandlerAxiosError>,
) => {
  const invalidate = useInvalidateAdminDomain();
  return useMutation<DomainStatus, XhandlerAxiosError, void>({
    mutationFn: async () =>
      (
        await adminCancelDomainExit({
          path: { domain },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data) => {
      await invalidate(domain);
      await options?.onSuccess?.(data, undefined);
    },
    onError: options?.onError,
  });
};
