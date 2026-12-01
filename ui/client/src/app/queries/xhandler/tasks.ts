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
  type AsyncOperationResponse,
  cancelTask,
  deleteTask,
  getTask,
  listTasks,
  type ListTasksData,
  type PageTask,
  purgeTasks,
  type Task,
} from "@app/client/xhandler";
import { DEFAULT_REFETCH_INTERVAL } from "@app/constants";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import { extractTaskDomain, extractTaskId } from "@app/utils/taskHref";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const TasksQueryKey = "tasks";

export type ITaskListParams = ListParams<ListTasksData>;

/** pulpcore's task states (DESIGN.md §10); the spec types `state` as a plain string. */
export const TASK_STATES = [
  "waiting",
  "skipped",
  "running",
  "completed",
  "failed",
  "canceling",
  "canceled",
] as const;

export type TaskState = (typeof TASK_STATES)[number];

export const isTaskState = (value: string): value is TaskState =>
  (TASK_STATES as readonly string[]).includes(value);

/** pulp's final states; `canceling` still runs until its worker stops. */
export const isTerminalTaskState = (state: string | undefined): boolean =>
  state === "skipped" ||
  state === "completed" ||
  state === "failed" ||
  state === "canceled";

/** Whether a cancel request makes sense for the task (the server decides for good). */
export const isTaskCancelable = (state: string | undefined): boolean =>
  state === "waiting" || state === "running";

/** A task's id, read from its `xh_href`. */
export const taskIdOf = (task: Pick<Task, "xh_href">): string =>
  extractTaskId(task.xh_href ?? "");

export const taskKeys = {
  all: () => [TasksQueryKey] as const,
  list: (domain: string) => [...taskKeys.all(), domain, "list"] as const,
  detail: (domain: string, taskId: string) =>
    [...taskKeys.all(), domain, "detail", taskId] as const,

  listQuery: (domain: string, params: ITaskListParams) =>
    [...taskKeys.list(domain), params] as const,
};

type TaskListOptions = Omit<
  UseQueryOptions<PageTask, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

export const tasksListQueryOptions = ({
  domain,
  params,
  options,
}: {
  domain: string;
  params: ITaskListParams;
  options?: TaskListOptions;
}) =>
  queryOptions<PageTask, XhandlerAxiosError>({
    placeholderData: keepPreviousData,
    ...options,
    queryKey: taskKeys.listQuery(domain, params),
    queryFn: async () =>
      (
        await listTasks({
          path: { domain },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

export const useTasksListQuery = ({
  params,
  options,
}: {
  params: ITaskListParams;
  options?: TaskListOptions;
}) => {
  const domain = useSelectedDomain();
  return useQuery(tasksListQueryOptions({ domain, params, options }));
};

type TaskDetailOptions = Omit<
  UseQueryOptions<Task, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/** `GET …/tasks/{id}/`: one task, `404` when unknown or another domain's. */
export const taskDetailQueryOptions = ({
  domain,
  taskId,
  options,
}: {
  domain: string;
  taskId: string;
  options?: TaskDetailOptions;
}) =>
  queryOptions<Task, XhandlerAxiosError>({
    ...options,
    queryKey: taskKeys.detail(domain, taskId),
    queryFn: async () =>
      (await getTask({ path: { domain, taskId }, throwOnError: true })).data,
  });

export const useSuspenseTaskDetailQuery = ({
  taskId,
  options,
}: {
  taskId: string;
  options?: TaskDetailOptions;
}) => {
  const domain = useSelectedDomain();
  return useSuspenseQuery(taskDetailQueryOptions({ domain, taskId, options }));
};

/**
 * A task by the href a `202` answered (pulp's `{task}`), polled until it ends (ADR 0007): the
 * task lives in its own domain, often the default one for domain operations.
 */
export const useTaskByHrefQuery = ({ href }: { href: string | undefined }) =>
  useQuery({
    ...taskDetailQueryOptions({
      domain: extractTaskDomain(href ?? ""),
      taskId: extractTaskId(href ?? ""),
    }),
    enabled: !!href && !!extractTaskId(href),
    refetchInterval: (query) =>
      isTerminalTaskState(query.state.data?.state)
        ? false
        : DEFAULT_REFETCH_INTERVAL,
  });

/** Polls a task by its href until it ends and answers it (for flows that must wait, e.g. a rename). */
export const waitForTask = async (
  href: string,
  { interval = 1000 }: { interval?: number } = {},
): Promise<Task> => {
  const domain = extractTaskDomain(href);
  const taskId = extractTaskId(href);
  for (;;) {
    const { data } = await getTask({
      path: { domain, taskId },
      throwOnError: true,
    });
    if (isTerminalTaskState(data.state)) {
      return data;
    }
    await new Promise((resolve) => setTimeout(resolve, interval));
  }
};

/** A task's error as the server wrote it (`description`), when it failed. */
export const taskErrorText = (task: Task): string | undefined =>
  task.error?.description ?? undefined;

/** A reserved resource (`document:{id}`, DESIGN.md §10.2) as a document id, when it names one. */
export const documentIdOfResource = (resource: string): string | undefined =>
  /^(?:shared:)?document:([0-9a-f-]{36})$/i.exec(resource)?.[1];

/** `PATCH …/tasks/{id}/ {state: canceled}`: answers the task, now `canceling` or `canceled` (409 otherwise). */
export const useTaskCancelMutation = (
  options?: IMutationCallbacks<Task, Task, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<Task, XhandlerAxiosError, Task>({
    mutationFn: async (task) =>
      (
        await cancelTask({
          path: { domain, taskId: taskIdOf(task) },
          body: { state: "canceled" },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, task) => {
      await queryClient.invalidateQueries({ queryKey: taskKeys.list(domain) });
      void queryClient.invalidateQueries({
        queryKey: taskKeys.detail(domain, taskIdOf(task)),
      });
      await options?.onSuccess?.(data, task);
    },
    onError: options?.onError,
  });
};

/** `DELETE …/tasks/{id}/`: a finished task (`409` while it runs). */
export const useTaskDeleteMutation = (
  options?: IMutationCallbacks<void, Task, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<void, XhandlerAxiosError, Task>({
    mutationFn: async (task) => {
      await deleteTask({
        path: { domain, taskId: taskIdOf(task) },
        throwOnError: true,
      });
    },
    onSuccess: async (data, task) => {
      queryClient.removeQueries({
        queryKey: taskKeys.detail(domain, taskIdOf(task)),
      });
      await queryClient.invalidateQueries({ queryKey: taskKeys.list(domain) });
      await options?.onSuccess?.(data, task);
    },
    onError: options?.onError,
  });
};

export interface ITasksPurgeVariables {
  /** ISO date-time: finished tasks that finished before it are deleted. */
  finishedBefore: string;
  states: string[];
}

/** `POST …/tasks/purge/`: `202` with the task that deletes finished tasks. */
export const useTasksPurgeMutation = (
  options?: IMutationCallbacks<
    AsyncOperationResponse,
    ITasksPurgeVariables,
    XhandlerAxiosError
  >,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<
    AsyncOperationResponse,
    XhandlerAxiosError,
    ITasksPurgeVariables
  >({
    mutationFn: async ({ finishedBefore, states }) =>
      (
        await purgeTasks({
          path: { domain },
          body: { finished_before: finishedBefore, states },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({ queryKey: taskKeys.list(domain) });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};
