import type { UseQueryOptions } from "@tanstack/react-query";
import {
  keepPreviousData,
  queryOptions,
  useMutation,
  useQuery,
  useSuspenseQuery,
} from "@tanstack/react-query";

import {
  type ConformityView,
  exportConformity,
  type ExportConformityData,
  getDocumentConformity,
  listConformity,
  type ListConformityData,
  type PageConformityView,
} from "@app/client/xhandler";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import { downloadFile } from "../utils/fileDownload";
import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const ConformityQueryKey = "conformity";

/** One page of the list: the `state` filter, `limit` and `offset`. */
export type IConformityListParams = ListParams<ListConformityData>;

/** `state` filter of the CSV export (it takes no page: the latest 1000 rows). */
export type IConformityExportParams = NonNullable<
  ExportConformityData["query"]
>;

/** A factura negociable's conformity states (DESIGN.md §11.8); the spec types it as a string. */
export const CONFORMITY_STATES = [
  "pending",
  "agreed",
  "objected",
  "silent_agreement",
] as const;

export type ConformityState = (typeof CONFORMITY_STATES)[number];

export const isConformityState = (value: string): value is ConformityState =>
  (CONFORMITY_STATES as readonly string[]).includes(value);

export const conformityKeys = {
  all: () => [ConformityQueryKey] as const,
  company: (domain: string, companyId: string) =>
    [...conformityKeys.all(), domain, "company", companyId] as const,
  document: (domain: string, documentId: string) =>
    [...conformityKeys.all(), domain, "document", documentId] as const,

  companyQuery: (
    domain: string,
    companyId: string,
    params: IConformityListParams,
  ) => [...conformityKeys.company(domain, companyId), params] as const,
};

type ConformityListOptions = Omit<
  UseQueryOptions<PageConformityView, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/** `GET …/companies/{id}/conformity`: one page of the company's facturas negociables, newest acceptance first. */
export const conformityListQueryOptions = ({
  domain,
  companyId,
  params,
  options,
}: {
  domain: string;
  companyId: string;
  params: IConformityListParams;
  options?: ConformityListOptions;
}) =>
  queryOptions<PageConformityView, XhandlerAxiosError>({
    placeholderData: keepPreviousData,
    ...options,
    queryKey: conformityKeys.companyQuery(domain, companyId, params),
    queryFn: async () =>
      (
        await listConformity({
          path: { domain, companyId },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

export const useConformityListQuery = ({
  companyId,
  params,
  options,
}: {
  companyId: string;
  params: IConformityListParams;
  options?: ConformityListOptions;
}) => {
  const domain = useSelectedDomain();
  return useQuery(
    conformityListQueryOptions({ domain, companyId, params, options }),
  );
};

/** `GET …/documents/{id}/conformity`: one factura's conformity, with the suggested NC 13. */
export const documentConformityQueryOptions = ({
  domain,
  documentId,
}: {
  domain: string;
  documentId: string;
}) =>
  queryOptions<ConformityView, XhandlerAxiosError>({
    queryKey: conformityKeys.document(domain, documentId),
    queryFn: async () =>
      (
        await getDocumentConformity({
          path: { domain, documentId },
          throwOnError: true,
        })
      ).data,
  });

export const useSuspenseDocumentConformityQuery = ({
  documentId,
}: {
  documentId: string;
}) => {
  const domain = useSelectedDomain();
  return useSuspenseQuery(
    documentConformityQueryOptions({ domain, documentId }),
  );
};

export interface IConformityExportVariables {
  companyId: string;
  params: IConformityExportParams;
}

/** `GET …/conformity/export`: saves the CSV for factoring when the user asks for it (audited). */
export const useExportConformityMutation = (
  options?: IMutationCallbacks<
    void,
    IConformityExportVariables,
    XhandlerAxiosError
  >,
) => {
  const domain = useSelectedDomain();
  return useMutation<void, XhandlerAxiosError, IConformityExportVariables>({
    mutationFn: ({ companyId, params }) =>
      downloadFile({
        request: () =>
          exportConformity({
            path: { domain, companyId },
            query: params,
            // As bytes: decoding it as text would drop the BOM Excel needs for UTF-8.
            responseType: "blob",
            throwOnError: true,
          }),
        fallbackName: `facturas-negociables-${companyId}.csv`,
      }),
    onSuccess: async (data, variables) => {
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};
