import type { UseQueryOptions } from "@tanstack/react-query";
import {
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";

import {
  type AsyncOperationResponse,
  cancelTask,
  type Count,
  type DocumentView,
  type Endpoint,
  getTask,
  holdDocument,
  holdSunatEndpoint,
  type KeyRotation,
  listMigrations,
  listSunatEndpoints,
  type Migration,
  partialUpdateSunatEndpoint,
  type PartitionsRepaired,
  purgeTasks,
  releaseDocument,
  releaseSunatEndpoint,
  repairPartitions,
  requeueStuckDocuments,
  retryDocument,
  rotateKeys,
  type Task,
} from "@app/client/xhandler";
import { DEFAULT_DOMAIN } from "@app/constants";

import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const AdminOperationsQueryKey = "platform-operations";

/**
 * Query-key factory of the platform's superuser endpoints (pulpcore's fallback policy: no access
 * policy, superuser only), called under the default domain.
 */
export const adminOperationKeys = {
  all: () => [AdminOperationsQueryKey] as const,
  endpoints: () => [...adminOperationKeys.all(), "endpoints"] as const,
  job: (domain: string, jobId: string) =>
    [...adminOperationKeys.all(), "tasks", domain, jobId] as const,
  migrations: () => [...adminOperationKeys.all(), "migrations"] as const,
};

type AdminEndpointsOptions = Omit<
  UseQueryOptions<Endpoint[], XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/**
 * `GET /{default}/api/v1/sunat-endpoints`: each SUNAT service per environment with its breaker,
 * cap and pause. Unpaged (one row per environment and service).
 */
export const adminEndpointsQueryOptions = ({
  options,
}: {
  options?: AdminEndpointsOptions;
} = {}) =>
  queryOptions<Endpoint[], XhandlerAxiosError>({
    ...options,
    queryKey: adminOperationKeys.endpoints(),
    queryFn: async () =>
      (
        await listSunatEndpoints({
          path: { domain: DEFAULT_DOMAIN },
          throwOnError: true,
        })
      ).data,
  });

export const useAdminEndpointsQuery = ({
  options,
}: {
  options?: AdminEndpointsOptions;
} = {}) => useQuery(adminEndpointsQueryOptions({ options }));

type AdminJobOptions = Omit<
  UseQueryOptions<Task, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

interface IAdminJobParams {
  domain: string;
  jobId: string;
  options?: AdminJobOptions;
}

/** `GET /{domain}/api/v1/tasks/{id}`: any domain's task (the superuser sees every domain). */
export const adminJobQueryOptions = ({
  domain,
  jobId,
  options,
}: IAdminJobParams) =>
  queryOptions<Task, XhandlerAxiosError>({
    ...options,
    queryKey: adminOperationKeys.job(domain, jobId),
    queryFn: async () =>
      (await getTask({ path: { domain, taskId: jobId }, throwOnError: true }))
        .data,
  });

export const useAdminJobQuery = ({ domain, jobId, options }: IAdminJobParams) =>
  useQuery({
    ...adminJobQueryOptions({ domain, jobId, options }),
    enabled: !!domain && !!jobId && (options?.enabled ?? true),
  });

/** `GET /{default}/api/v1/migrations`: the database migrations applied; unpaged (a few dozen). */
export const adminMigrationsQueryOptions = queryOptions<
  Migration[],
  XhandlerAxiosError
>({
  queryKey: adminOperationKeys.migrations(),
  queryFn: async () =>
    (
      await listMigrations({
        path: { domain: DEFAULT_DOMAIN },
        throwOnError: true,
      })
    ).data,
});

export const useAdminMigrationsQuery = () =>
  useQuery(adminMigrationsQueryOptions);

export interface IAdminEndpointPauseVariables {
  endpointId: string;
  pause: boolean;
}

/** `POST …/sunat-endpoints/{id}/hold` or `…/release`: pauses or resumes sends to one SUNAT service. */
export const useAdminEndpointPauseMutation = (
  options?: IMutationCallbacks<
    Endpoint,
    IAdminEndpointPauseVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<
    Endpoint,
    XhandlerAxiosError,
    IAdminEndpointPauseVariables
  >({
    mutationFn: async ({ endpointId, pause }) =>
      (
        await (pause ? holdSunatEndpoint : releaseSunatEndpoint)({
          path: { domain: DEFAULT_DOMAIN, id: endpointId },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({
        queryKey: adminOperationKeys.endpoints(),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

export interface IAdminEndpointCapVariables {
  endpointId: string;
  concurrencyCap: number;
}

/** `PATCH …/sunat-endpoints/{id}`: how many sends to that SUNAT service may run at once (at least 1). */
export const useAdminEndpointCapMutation = (
  options?: IMutationCallbacks<
    Endpoint,
    IAdminEndpointCapVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<Endpoint, XhandlerAxiosError, IAdminEndpointCapVariables>({
    mutationFn: async ({ endpointId, concurrencyCap }) =>
      (
        await partialUpdateSunatEndpoint({
          path: { domain: DEFAULT_DOMAIN, id: endpointId },
          body: { concurrency_cap: concurrencyCap },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({
        queryKey: adminOperationKeys.endpoints(),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

export interface IAdminTaskVariables {
  domain: string;
  jobId: string;
}

/** `PATCH /{domain}/api/v1/tasks/{id}` `{state: canceled}`: asks a task to stop; answers the task. */
export const useAdminCancelJobMutation = (
  options?: IMutationCallbacks<Task, IAdminTaskVariables, XhandlerAxiosError>,
) => {
  const queryClient = useQueryClient();
  return useMutation<Task, XhandlerAxiosError, IAdminTaskVariables>({
    mutationFn: async ({ domain, jobId }) =>
      (
        await cancelTask({
          path: { domain, taskId: jobId },
          body: { state: "canceled" },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({
        queryKey: adminOperationKeys.job(variables.domain, variables.jobId),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

export interface IAdminPurgeVariables {
  domain: string;
  olderThanHours: number;
}

/** `POST /{domain}/api/v1/tasks/purge`: deletes a domain's finished tasks older than that (pulp's purge); reported as a task. */
export const useAdminPurgeJobsMutation = (
  options?: IMutationCallbacks<
    AsyncOperationResponse,
    IAdminPurgeVariables,
    XhandlerAxiosError
  >,
) =>
  useMutation<AsyncOperationResponse, XhandlerAxiosError, IAdminPurgeVariables>(
    {
      mutationFn: async ({ domain, olderThanHours }) =>
        (
          await purgeTasks({
            path: { domain },
            body: {
              finished_before: new Date(
                Date.now() - olderThanHours * 3600 * 1000,
              ).toISOString(),
            },
            throwOnError: true,
          })
        ).data,
      onSuccess: options?.onSuccess,
      onError: options?.onError,
    },
  );

/** `POST …/keys/rotate`: re-wraps every secret and key with the current master key. */
export const useAdminRotateKeysMutation = (
  options?: IMutationCallbacks<KeyRotation, void, XhandlerAxiosError>,
) =>
  useMutation<KeyRotation, XhandlerAxiosError, void>({
    mutationFn: async () =>
      (
        await rotateKeys({
          path: { domain: DEFAULT_DOMAIN },
          throwOnError: true,
        })
      ).data,
    onSuccess: options?.onSuccess,
    onError: options?.onError,
  });

/** `POST …/repair/partitions`: creates now the partitions that are missing. */
export const useAdminRepairPartitionsMutation = (
  options?: IMutationCallbacks<PartitionsRepaired, void, XhandlerAxiosError>,
) =>
  useMutation<PartitionsRepaired, XhandlerAxiosError, void>({
    mutationFn: async () =>
      (
        await repairPartitions({
          path: { domain: DEFAULT_DOMAIN },
          throwOnError: true,
        })
      ).data,
    onSuccess: options?.onSuccess,
    onError: options?.onError,
  });

/**
 * `POST …/repair/requeue-stuck`: makes due any document not yet final that no automatic attempt
 * would pick up; answers how many.
 */
export const useAdminRequeueStuckMutation = (
  options?: IMutationCallbacks<Count, void, XhandlerAxiosError>,
) =>
  useMutation<Count, XhandlerAxiosError, void>({
    mutationFn: async () =>
      (
        await requeueStuckDocuments({
          path: { domain: DEFAULT_DOMAIN },
          throwOnError: true,
        })
      ).data,
    onSuccess: options?.onSuccess,
    onError: options?.onError,
  });

/** What the superuser can do to one document of any domain (its domain and id). */
export const ADMIN_DOCUMENT_ACTIONS = ["retry", "hold", "release"] as const;

export type AdminDocumentAction = (typeof ADMIN_DOCUMENT_ACTIONS)[number];

export interface IAdminDocumentActionVariables {
  domain: string;
  documentId: string;
  action: AdminDocumentAction;
}

const DOCUMENT_ACTION_CALLS = {
  retry: retryDocument,
  hold: holdDocument,
  release: releaseDocument,
} satisfies Record<AdminDocumentAction, unknown>;

/** `POST /{domain}/api/v1/documents/{id}/retry|hold|release`: answers the document. */
export const useAdminDocumentActionMutation = (
  options?: IMutationCallbacks<
    DocumentView,
    IAdminDocumentActionVariables,
    XhandlerAxiosError
  >,
) =>
  useMutation<DocumentView, XhandlerAxiosError, IAdminDocumentActionVariables>({
    mutationFn: async ({ domain, documentId, action }) =>
      (
        await DOCUMENT_ACTION_CALLS[action]({
          path: { domain, documentId },
          throwOnError: true,
        })
      ).data,
    onSuccess: options?.onSuccess,
    onError: options?.onError,
  });
