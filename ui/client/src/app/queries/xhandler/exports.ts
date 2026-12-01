import type { UseQueryOptions } from "@tanstack/react-query";
import {
  keepPreviousData,
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";

import {
  type AsyncOperationResponse,
  createDomainExport,
  createDomainExporter,
  deleteDomainExporter,
  type DomainExport,
  type DomainExporter,
  downloadDomainExportFile,
  listDomainExporters,
  type ListDomainExportersData,
  listDomainExports,
  type ListDomainExportsData,
  type PageDomainExport,
  type PageDomainExporter,
} from "@app/client/xhandler";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import { downloadFile } from "../utils/fileDownload";
import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";
import { taskKeys } from "./tasks";

export const ExportsQueryKey = "exporters";

export type IExporterListParams = ListParams<ListDomainExportersData>;
export type IExportListParams = ListParams<ListDomainExportsData>;

/** An export is ready once its task wrote its files (`output_file_info`); pulpcore's Export has no status. */
export const EXPORT_STATUSES = ["pending", "done", "failed"] as const;

export type ExportStatus = (typeof EXPORT_STATUSES)[number];

export const isExportStatus = (value: string): value is ExportStatus =>
  (EXPORT_STATUSES as readonly string[]).includes(value);

/** Whether the export's files are there to download. */
export const exportStatus = (item: DomainExport): ExportStatus =>
  Object.keys(item.output_file_info ?? {}).length > 0 ? "done" : "pending";

/** The id at the end of an href (`…/exporters/xhandler/domain/<id>/`). */
export const idOfHref = (href: string | null | undefined): string =>
  (href ?? "").replace(/\/$/, "").split("/").pop() ?? "";

/** One file of an export: its name (the key in `output_file_info`), size and documents. */
export interface IExportPart {
  name: string;
  size: number | undefined;
  documents: number | undefined;
}

/** The files to download, the index (`indice.zip`) first, as the export task writes them. */
export const exportParts = (item: DomainExport): IExportPart[] =>
  Object.entries(item.output_file_info ?? {}).map(([name, info]) => ({
    name,
    size: info.size,
    documents: info.documents ?? undefined,
  }));

export const exportKeys = {
  all: () => [ExportsQueryKey] as const,
  list: (domain: string) => [...exportKeys.all(), domain, "list"] as const,
  listQuery: (domain: string, params: IExporterListParams) =>
    [...exportKeys.list(domain), params] as const,
  exports: (domain: string, exporterId: string) =>
    [...exportKeys.all(), domain, "exporters", exporterId, "exports"] as const,
  exportsQuery: (
    domain: string,
    exporterId: string,
    params: IExportListParams,
  ) => [...exportKeys.exports(domain, exporterId), params] as const,
};

type ExporterListOptions = Omit<
  UseQueryOptions<PageDomainExporter, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/** `GET /exporters/xhandler/domain/`: the domain's exporters (pulpcore's exporters; superuser only). */
export const exportersListQueryOptions = ({
  domain,
  params,
  options,
}: {
  domain: string;
  params: IExporterListParams;
  options?: ExporterListOptions;
}) =>
  queryOptions<PageDomainExporter, XhandlerAxiosError>({
    placeholderData: keepPreviousData,
    ...options,
    queryKey: exportKeys.listQuery(domain, params),
    queryFn: async () =>
      (
        await listDomainExporters({
          path: { domain },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

export const useExportersListQuery = ({
  params,
  options,
}: {
  params: IExporterListParams;
  options?: ExporterListOptions;
}) => {
  const domain = useSelectedDomain();
  return useQuery(exportersListQueryOptions({ domain, params, options }));
};

type ExportListOptions = Omit<
  UseQueryOptions<PageDomainExport, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/** `GET /exporters/xhandler/domain/{id}/exports/`: an exporter's exports, newest first. */
export const exportsListQueryOptions = ({
  domain,
  exporterId,
  params,
  options,
}: {
  domain: string;
  exporterId: string;
  params: IExportListParams;
  options?: ExportListOptions;
}) =>
  queryOptions<PageDomainExport, XhandlerAxiosError>({
    placeholderData: keepPreviousData,
    ...options,
    queryKey: exportKeys.exportsQuery(domain, exporterId, params),
    queryFn: async () =>
      (
        await listDomainExports({
          path: { domain, exporterId },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

export const useExportsListQuery = ({
  exporterId,
  params,
  options,
}: {
  exporterId: string;
  params: IExportListParams;
  options?: ExportListOptions;
}) => {
  const domain = useSelectedDomain();
  return useQuery({
    ...exportsListQueryOptions({ domain, exporterId, params, options }),
    enabled: !!exporterId && (options?.enabled ?? true),
  });
};

/** `POST /exporters/xhandler/domain/`: `201` with the new exporter (a name unique in the domain). */
export const useExporterCreateMutation = (
  options?: IMutationCallbacks<DomainExporter, string, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<DomainExporter, XhandlerAxiosError, string>({
    mutationFn: async (name) =>
      (
        await createDomainExporter({
          path: { domain },
          body: { name },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, name) => {
      await queryClient.invalidateQueries({
        queryKey: exportKeys.list(domain),
      });
      await options?.onSuccess?.(data, name);
    },
    onError: options?.onError,
  });
};

/** `DELETE /exporters/xhandler/domain/{id}/`: `202` with the task that deletes it and its exports. */
export const useExporterDeleteMutation = (
  options?: IMutationCallbacks<
    AsyncOperationResponse,
    DomainExporter,
    XhandlerAxiosError
  >,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<
    AsyncOperationResponse,
    XhandlerAxiosError,
    DomainExporter
  >({
    mutationFn: async (exporter) =>
      (
        await deleteDomainExporter({
          path: { domain, exporterId: idOfHref(exporter.xh_href) },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, exporter) => {
      void queryClient.invalidateQueries({ queryKey: taskKeys.list(domain) });
      await options?.onSuccess?.(data, exporter);
    },
    onError: options?.onError,
  });
};

/** `POST /exporters/xhandler/domain/{id}/exports/`: `202` with the task that builds the export. */
export const useExportCreateMutation = (
  options?: IMutationCallbacks<
    AsyncOperationResponse,
    DomainExporter,
    XhandlerAxiosError
  >,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<
    AsyncOperationResponse,
    XhandlerAxiosError,
    DomainExporter
  >({
    mutationFn: async (exporter) =>
      (
        await createDomainExport({
          path: { domain, exporterId: idOfHref(exporter.xh_href) },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, exporter) => {
      await queryClient.invalidateQueries({
        queryKey: exportKeys.exports(domain, idOfHref(exporter.xh_href)),
      });
      void queryClient.invalidateQueries({ queryKey: taskKeys.list(domain) });
      await options?.onSuccess?.(data, exporter);
    },
    onError: options?.onError,
  });
};

export interface IExportFileVariables {
  export: DomainExport;
  part: IExportPart;
}

/** `GET …/exports/{id}/files/{name}`: one ZIP of an export (downloads are audited). */
export const useExportFileDownloadMutation = (
  options?: IMutationCallbacks<void, IExportFileVariables, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  return useMutation<void, XhandlerAxiosError, IExportFileVariables>({
    mutationFn: ({ export: item, part }) => {
      // The export's href is …/exporters/xhandler/domain/<exporter>/exports/<export>/
      const segments = (item.xh_href ?? "").replace(/\/$/, "").split("/");
      return downloadFile({
        request: () =>
          downloadDomainExportFile({
            path: {
              domain,
              exporterId: segments[segments.length - 3] ?? "",
              exportId: segments[segments.length - 1] ?? "",
              fileName: part.name,
            },
            throwOnError: true,
          }),
        fallbackName: part.name,
      });
    },
    onSuccess: options?.onSuccess,
    onError: options?.onError,
  });
};
