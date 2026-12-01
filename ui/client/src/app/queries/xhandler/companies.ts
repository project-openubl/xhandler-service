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
  activateCompany,
  type AsyncOperationResponse,
  changeCompanyEnvironment,
  type CompanyView,
  type CreateCompany,
  createCompany,
  deactivateCompany,
  deleteCompany,
  getCompany,
  listCompanies,
  type ListCompaniesData,
  type PageCompanyView,
  type Settings,
  updateCompanySettings,
  uploadCompanyLogo,
  verifyCompany,
} from "@app/client/xhandler";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";
import { taskKeys } from "./tasks";

export const CompaniesQueryKey = "companies";

export type ICompanyListParams = ListParams<ListCompaniesData>;

export const companyKeys = {
  all: () => [CompaniesQueryKey] as const,
  list: (domain: string) => [...companyKeys.all(), domain, "list"] as const,
  detail: (domain: string, companyId: string) =>
    [...companyKeys.all(), domain, "detail", companyId] as const,

  listQuery: (domain: string, params: ICompanyListParams) =>
    [...companyKeys.list(domain), params] as const,
};

type CompanyListOptions = Omit<
  UseQueryOptions<PageCompanyView, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

export const companiesListQueryOptions = ({
  domain,
  params,
  options,
}: {
  domain: string;
  params: ICompanyListParams;
  options?: CompanyListOptions;
}) =>
  queryOptions<PageCompanyView, XhandlerAxiosError>({
    placeholderData: keepPreviousData,
    ...options,
    queryKey: companyKeys.listQuery(domain, params),
    queryFn: async () =>
      (
        await listCompanies({
          path: { domain },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

export const useCompaniesListQuery = ({
  params,
  options,
}: {
  params: ICompanyListParams;
  options?: CompanyListOptions;
}) => {
  const domain = useSelectedDomain();
  return useQuery(companiesListQueryOptions({ domain, params, options }));
};

export const companyDetailQueryOptions = ({
  domain,
  companyId,
}: {
  domain: string;
  companyId: string;
}) =>
  queryOptions<CompanyView, XhandlerAxiosError>({
    queryKey: companyKeys.detail(domain, companyId),
    queryFn: async () =>
      (
        await getCompany({
          path: { domain, companyId },
          throwOnError: true,
        })
      ).data,
  });

export const useSuspenseCompanyDetailQuery = ({
  companyId,
}: {
  companyId: string;
}) => {
  const domain = useSelectedDomain();
  return useSuspenseQuery(companyDetailQueryOptions({ domain, companyId }));
};

/** SUNAT environments a company can be in (`EnvironmentChange`); the spec types it as a string. */
export const SUNAT_ENVS = ["fake", "beta", "production"] as const;

export type SunatEnv = (typeof SUNAT_ENVS)[number];

export const isSunatEnv = (value: string): value is SunatEnv =>
  (SUNAT_ENVS as readonly string[]).includes(value);

/** PDF formats of `Settings.pdf_format`. */
export const PDF_FORMATS = ["a4", "ticket80", "ticket58"] as const;

/** Writes answering the company: refresh its detail and every list page. */
const useCompanyWrite = <TVars>({
  request,
  options,
}: {
  request: (args: { domain: string; variables: TVars }) => Promise<CompanyView>;
  options?: IMutationCallbacks<CompanyView, TVars, XhandlerAxiosError>;
}) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<CompanyView, XhandlerAxiosError, TVars>({
    mutationFn: (variables) => request({ domain, variables }),
    onSuccess: async (data, variables) => {
      if (data.id) {
        queryClient.setQueryData(companyKeys.detail(domain, data.id), data);
      }
      await queryClient.invalidateQueries({
        queryKey: companyKeys.list(domain),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

export interface ICompanyCreateVariables {
  body: CreateCompany;
  /** A fresh UUID per user intent, reused when the same submission is retried. */
  idempotencyKey: string;
}

/** `POST …/companies` (admin): answers `201` with the new company. */
export const useCompanyCreateMutation = (
  options?: IMutationCallbacks<
    CompanyView,
    ICompanyCreateVariables,
    XhandlerAxiosError
  >,
) =>
  useCompanyWrite<ICompanyCreateVariables>({
    request: async ({ domain, variables }) =>
      (
        await createCompany({
          path: { domain },
          body: variables.body,
          headers: { "Idempotency-Key": variables.idempotencyKey },
          throwOnError: true,
        })
      ).data,
    options,
  });

/** `PUT …/settings` (admin): replaces the company's editable settings. */
export const useCompanySettingsMutation = (
  companyId: string,
  options?: IMutationCallbacks<CompanyView, Settings, XhandlerAxiosError>,
) =>
  useCompanyWrite<Settings>({
    request: async ({ domain, variables }) =>
      (
        await updateCompanySettings({
          path: { domain, companyId },
          body: variables,
          throwOnError: true,
        })
      ).data,
    options,
  });

/** `PUT …/logo` (admin): the raw PNG or JPEG, its media type as the file's. */
export const useCompanyLogoMutation = (
  companyId: string,
  options?: IMutationCallbacks<CompanyView, File, XhandlerAxiosError>,
) =>
  useCompanyWrite<File>({
    request: async ({ domain, variables }) =>
      (
        await uploadCompanyLogo({
          path: { domain, companyId },
          body: variables,
          headers: { "Content-Type": variables.type || "image/png" },
          throwOnError: true,
        })
      ).data,
    options,
  });

/** `POST …/environment` (admin): production needs a verified RUC, a certificate and SOL (409). */
export const useCompanyEnvironmentMutation = (
  companyId: string,
  options?: IMutationCallbacks<CompanyView, SunatEnv, XhandlerAxiosError>,
) =>
  useCompanyWrite<SunatEnv>({
    request: async ({ domain, variables }) =>
      (
        await changeCompanyEnvironment({
          path: { domain, companyId },
          body: { sunat_env: variables },
          throwOnError: true,
        })
      ).data,
    options,
  });

/** `POST …/verify` (admin): proves the RUC with the company's SOL user (DESIGN.md §6). */
export const useCompanyVerifyMutation = (
  companyId: string,
  options?: IMutationCallbacks<CompanyView, void, XhandlerAxiosError>,
) =>
  useCompanyWrite<void>({
    request: async ({ domain }) =>
      (
        await verifyCompany({
          path: { domain, companyId },
          throwOnError: true,
        })
      ).data,
    options,
  });

/** `POST …/deactivate` (admin): the company stops issuing; its documents stay. */
export const useCompanyDeactivateMutation = (
  companyId: string,
  options?: IMutationCallbacks<CompanyView, void, XhandlerAxiosError>,
) =>
  useCompanyWrite<void>({
    request: async ({ domain }) =>
      (
        await deactivateCompany({
          path: { domain, companyId },
          throwOnError: true,
        })
      ).data,
    options,
  });

/** `POST …/activate` (admin): issues again; `409 ruc_claimed` if its RUC was verified elsewhere. */
export const useCompanyActivateMutation = (
  companyId: string,
  options?: IMutationCallbacks<CompanyView, void, XhandlerAxiosError>,
) =>
  useCompanyWrite<void>({
    request: async ({ domain }) =>
      (
        await activateCompany({
          path: { domain, companyId },
          throwOnError: true,
        })
      ).data,
    options,
  });

/**
 * `DELETE …/companies/{id}` (`delete_company`): permanent and asynchronous, as pulpcore deletes a
 * repository. `202` with the task that deletes the company with all its data; the company is gone
 * for every endpoint at once. `409 company_busy` while documents wait for SUNAT or tasks run for it.
 */
export const useCompanyDeleteMutation = (
  options?: IMutationCallbacks<
    AsyncOperationResponse,
    CompanyView,
    XhandlerAxiosError
  >,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<AsyncOperationResponse, XhandlerAxiosError, CompanyView>({
    mutationFn: async (company) =>
      (
        await deleteCompany({
          path: { domain, companyId: company.id ?? "" },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, company) => {
      queryClient.removeQueries({
        queryKey: companyKeys.detail(domain, company.id ?? ""),
      });
      await queryClient.invalidateQueries({
        queryKey: companyKeys.list(domain),
      });
      // The deletion task shows in Tareas
      await queryClient.invalidateQueries({ queryKey: taskKeys.list(domain) });
      await options?.onSuccess?.(data, company);
    },
    onError: options?.onError,
  });
};
