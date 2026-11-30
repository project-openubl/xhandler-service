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
  cancelJob,
  getJob,
  type JobView,
  listJobs,
  type ListJobsData,
  type PageJobView,
} from "@app/client/xhandler";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const JobsQueryKey = "jobs";

export type IJobListParams = ListParams<ListJobsData>;

/** A job's states (DESIGN.md §10.4); the spec types `state` as a plain string. */
export const JOB_STATES = [
  "waiting",
  "running",
  "completed",
  "failed",
  "canceling",
  "canceled",
] as const;

export type JobState = (typeof JOB_STATES)[number];

export const isJobState = (value: string): value is JobState =>
  (JOB_STATES as readonly string[]).includes(value);

/** Jobs no worker will touch again; `canceling` still runs until its worker stops. */
export const isTerminalJobState = (state: string | undefined): boolean =>
  state === "completed" || state === "failed" || state === "canceled";

/** Whether a cancel request makes sense for the job (the server decides for good). */
export const isJobCancelable = (state: string | undefined): boolean =>
  state === "waiting" || state === "running";

export const jobKeys = {
  all: () => [JobsQueryKey] as const,
  list: (domain: string) => [...jobKeys.all(), domain, "list"] as const,
  detail: (domain: string, jobId: string) =>
    [...jobKeys.all(), domain, "detail", jobId] as const,

  listQuery: (domain: string, params: IJobListParams) =>
    [...jobKeys.list(domain), params] as const,
};

type JobListOptions = Omit<
  UseQueryOptions<PageJobView, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

export const jobsListQueryOptions = ({
  domain,
  params,
  options,
}: {
  domain: string;
  params: IJobListParams;
  options?: JobListOptions;
}) =>
  queryOptions<PageJobView, XhandlerAxiosError>({
    placeholderData: keepPreviousData,
    ...options,
    queryKey: jobKeys.listQuery(domain, params),
    queryFn: async () =>
      (
        await listJobs({
          path: { domain },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

export const useJobsListQuery = ({
  params,
  options,
}: {
  params: IJobListParams;
  options?: JobListOptions;
}) => {
  const domain = useSelectedDomain();
  return useQuery(jobsListQueryOptions({ domain, params, options }));
};

type JobDetailOptions = Omit<
  UseQueryOptions<JobView, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/** `GET …/jobs/{id}`: one job, `404` when unknown or another domain's. */
export const jobDetailQueryOptions = ({
  domain,
  jobId,
  options,
}: {
  domain: string;
  jobId: string;
  options?: JobDetailOptions;
}) =>
  queryOptions<JobView, XhandlerAxiosError>({
    ...options,
    queryKey: jobKeys.detail(domain, jobId),
    queryFn: async () =>
      (await getJob({ path: { domain, jobId }, throwOnError: true })).data,
  });

export const useSuspenseJobDetailQuery = ({
  jobId,
  options,
}: {
  jobId: string;
  options?: JobDetailOptions;
}) => {
  const domain = useSelectedDomain();
  return useSuspenseQuery(jobDetailQueryOptions({ domain, jobId, options }));
};

/** A job resource (`document:{id}`, DESIGN.md §10.2) as a document id, when it names one. */
export const documentIdOfResource = (resource: string): string | undefined =>
  /^document:([0-9a-f-]{36})$/i.exec(resource)?.[1];

/** `POST …/jobs/{id}/cancel`: answers the job, now `canceling` or `canceled`. */
export const useJobCancelMutation = (
  options?: IMutationCallbacks<JobView, JobView, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<JobView, XhandlerAxiosError, JobView>({
    mutationFn: async (job) =>
      (
        await cancelJob({
          path: { domain, jobId: job.id ?? "" },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, job) => {
      await queryClient.invalidateQueries({ queryKey: jobKeys.list(domain) });
      void queryClient.invalidateQueries({
        queryKey: jobKeys.detail(domain, job.id ?? ""),
      });
      await options?.onSuccess?.(data, job);
    },
    onError: options?.onError,
  });
};
