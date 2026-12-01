import type { UseQueryOptions } from "@tanstack/react-query";
import {
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";

import {
  type AsyncOperationResponse,
  createExport,
  downloadExportPart,
  type ExportView,
  listExports,
} from "@app/client/xhandler";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import { downloadFile } from "../utils/fileDownload";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";
import { taskKeys } from "./tasks";

export const ExportsQueryKey = "exports";

/** `domain_export.status` (migration V22). */
export const EXPORT_STATUSES = ["pending", "done", "failed"] as const;

export type ExportStatus = (typeof EXPORT_STATUSES)[number];

export const isExportStatus = (value: string): value is ExportStatus =>
  (EXPORT_STATUSES as readonly string[]).includes(value);

/** One ZIP of an export, with its position (the download addresses parts by index). */
export interface IExportPart {
  index: number;
  name: string;
  size: number | undefined;
  documents: number | undefined;
}

/** The parts to download, the index (`indice.zip`) first, as `DomainExit.Export` writes them. */
export const exportParts = (exportView: ExportView): IExportPart[] =>
  (exportView.parts ?? []).map((part, index) => ({
    index,
    name: part.name,
    size: part.size,
    documents: part.documents ?? undefined,
  }));

export const exportKeys = {
  all: () => [ExportsQueryKey] as const,
  list: (domain: string) => [...exportKeys.all(), domain, "list"] as const,
};

type ExportListOptions = Omit<
  UseQueryOptions<ExportView[], XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/** `GET /exports`: the domain's latest 20 exports, unpaged by the API. */
export const exportsListQueryOptions = ({
  domain,
  options,
}: {
  domain: string;
  options?: ExportListOptions;
}) =>
  queryOptions<ExportView[], XhandlerAxiosError>({
    ...options,
    queryKey: exportKeys.list(domain),
    queryFn: async () =>
      (await listExports({ path: { domain }, throwOnError: true })).data,
  });

export const useExportsListQuery = ({
  options,
}: {
  options?: ExportListOptions;
}) => {
  const domain = useSelectedDomain();
  return useQuery(exportsListQueryOptions({ domain, options }));
};

/** `POST /exports`: `202` with the task that builds the ZIPs; one at a time (409 `export_in_progress`). */
export const useExportCreateMutation = (
  options?: IMutationCallbacks<
    AsyncOperationResponse,
    string,
    XhandlerAxiosError
  >,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<AsyncOperationResponse, XhandlerAxiosError, string>({
    mutationFn: async (idempotencyKey) =>
      (
        await createExport({
          path: { domain },
          headers: { "Idempotency-Key": idempotencyKey },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, idempotencyKey) => {
      await queryClient.invalidateQueries({
        queryKey: exportKeys.list(domain),
      });
      void queryClient.invalidateQueries({ queryKey: taskKeys.list(domain) });
      await options?.onSuccess?.(data, idempotencyKey);
    },
    onError: options?.onError,
  });
};

export interface IExportPartVariables {
  exportId: string;
  part: IExportPart;
}

/** `GET /exports/{id}/parts/{index}`: one ZIP (downloads are audited). */
export const useExportPartDownloadMutation = (
  options?: IMutationCallbacks<void, IExportPartVariables, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  return useMutation<void, XhandlerAxiosError, IExportPartVariables>({
    mutationFn: ({ exportId, part }) =>
      downloadFile({
        request: () =>
          downloadExportPart({
            path: { domain, exportId, index: part.index },
            throwOnError: true,
          }),
        fallbackName: part.name,
      }),
    onSuccess: options?.onSuccess,
    onError: options?.onError,
  });
};
