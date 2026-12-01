import type { UseQueryOptions } from "@tanstack/react-query";
import {
  keepPreviousData,
  queryOptions,
  useMutation,
  useQueries,
  useQuery,
  useQueryClient,
  useSuspenseQuery,
} from "@tanstack/react-query";

import {
  type AsyncOperationResponse,
  createDomain,
  type CreateDomainWritable,
  deleteDomain,
  type Domain,
  getDomain,
  getMyDomainPermissions,
  listDomains,
  type ListDomainsData,
  migrateDomainStorage,
  type MigrateDomainStorageWritable,
  type PageDomain,
  partialUpdateDomain,
  type PatchDomainWritable,
  setDomainLabel,
  type Task,
  unsetDomainLabel,
} from "@app/client/xhandler";
import { DEFAULT_DOMAIN } from "@app/constants";
import { DEFAULT_REFETCH_INTERVAL } from "@app/constants";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";
import { type IBatchResult, settleBatch } from "../utils/settleBatch";
import { taskKeys, waitForTask } from "./tasks";

export const DomainsQueryKey = "domains";

export type IDomainListParams = ListParams<ListDomainsData>;

/** A domain a job is deleting (`DELETE /domains/{domain}` answered `202`): listed, but its pages are gone. */
export const isDomainDeleting = (domain: { status?: string }) =>
  domain.status === "deleting";

/** A domain whose files a job is moving (`POST …/migrate`); it keeps working meanwhile. */
export const isDomainMigrating = (domain: { status?: string }) =>
  domain.status === "migrating";

/** A domain with an operation in flight, as pulp-ui-2's resource tasks: the list polls it. */
export const isDomainInFlight = (domain: { status?: string }) =>
  isDomainDeleting(domain) || isDomainMigrating(domain);

/**
 * Query-key factory mirroring the REST paths; a prefix invalidates every variant. Keys carry the
 * domain's name, as the paths do.
 */
export const domainKeys = {
  all: () => [DomainsQueryKey] as const,
  lists: () => [...domainKeys.all(), "list"] as const,
  listQuery: (params: IDomainListParams) =>
    [...domainKeys.lists(), params] as const,
  detail: (domain: string) => [...domainKeys.all(), "detail", domain] as const,
  myPermissions: (domain: string) =>
    [...domainKeys.detail(domain), "my_permissions"] as const,
};

type DomainListOptions = Omit<
  UseQueryOptions<PageDomain, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/**
 * `GET /api/v1/domains`: a page of the caller's domains (one per domain where they hold a role,
 * with their permissions there), filtered by name and labels as pulpcore's DomainFilter.
 */
export const domainsListQueryOptions = ({
  params,
  options,
}: {
  params: IDomainListParams;
  options?: DomainListOptions;
}) =>
  queryOptions<PageDomain, XhandlerAxiosError>({
    placeholderData: keepPreviousData,
    // Server-derived state (ADR 0007): poll while a job is deleting or migrating one of them.
    refetchInterval: (query) =>
      query.state.data?.results?.some(isDomainInFlight)
        ? DEFAULT_REFETCH_INTERVAL
        : false,
    ...options,
    queryKey: domainKeys.listQuery(params),
    queryFn: async () =>
      (
        await listDomains({
          path: { domain: DEFAULT_DOMAIN },
          query: params,
          throwOnError: true,
        })
      ).data,
  });

/** `options.enabled` lets the shell skip it while xhandler-service is down. */
export const useDomainsListQuery = ({
  params,
  options,
}: {
  params: IDomainListParams;
  options?: DomainListOptions;
}) => useQuery(domainsListQueryOptions({ params, options }));

export const domainDetailQueryOptions = ({ domain }: { domain: string }) =>
  queryOptions<Domain, XhandlerAxiosError>({
    queryKey: domainKeys.detail(domain),
    queryFn: async () =>
      (
        await getDomain({
          path: { domain: DEFAULT_DOMAIN, name: domain },
          throwOnError: true,
        })
      ).data,
  });

export const useDomainDetailQuery = ({ domain }: { domain: string }) =>
  useQuery({ ...domainDetailQueryOptions({ domain }), enabled: !!domain });

export const useSuspenseDomainDetailQuery = ({ domain }: { domain: string }) =>
  useSuspenseQuery(domainDetailQueryOptions({ domain }));

/**
 * `GET /domains/{name}/my_permissions`: the caller's permissions in the domain (global ones, those
 * on the objects inside it and those on the Domain object; ADR 0004).
 */
export const myDomainPermissionsQueryOptions = ({
  domain,
}: {
  domain: string;
}) =>
  queryOptions<string[], XhandlerAxiosError>({
    queryKey: domainKeys.myPermissions(domain),
    queryFn: async () =>
      (
        await getMyDomainPermissions({
          path: { domain: DEFAULT_DOMAIN, name: domain },
          throwOnError: true,
        })
      ).data.permissions,
  });

export const useMyDomainPermissionsQuery = ({ domain }: { domain: string }) =>
  useQuery({
    ...myDomainPermissionsQueryOptions({ domain }),
    enabled: !!domain,
  });

/** The caller's permissions in each of `domains` (a list page's rows), by domain name. */
export const useMyDomainsPermissionsQueries = ({
  domains,
  enabled = true,
}: {
  domains: string[];
  enabled?: boolean;
}): Record<string, string[] | undefined> => {
  const results = useQueries({
    queries: domains.map((domain) => ({
      ...myDomainPermissionsQueryOptions({ domain }),
      enabled,
    })),
  });
  return Object.fromEntries(
    domains.map((domain, i) => [domain, results[i]?.data]),
  );
};

/** Thrown when a domain task ends other than `completed`: its error, as the task returned it. */
export class DomainJobError extends Error {
  constructor(readonly task: Task) {
    super(
      task.error?.description ??
        `La tarea ${task.name ?? ""} terminó como ${task.state ?? ""}`,
    );
  }
}

export interface IDomainUpdateVariables {
  /** The domain's current name (its path). */
  domain: string;
  body: PatchDomainWritable;
}

/**
 * `PATCH /domains/{domain}` (`change_domain`), pulpcore's AsyncUpdateMixin: `200` with the
 * domain when nothing changes, else `202` with the task; this waits for the task (it runs in the
 * default domain, so a rename doesn't move it) and answers the domain as it ended, so a rename
 * gets the new name in `data.name` and the caller follows it.
 */
export const useDomainUpdateMutation = (
  options?: IMutationCallbacks<
    Domain,
    IDomainUpdateVariables,
    XhandlerAxiosError | DomainJobError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<
    Domain,
    XhandlerAxiosError | DomainJobError,
    IDomainUpdateVariables
  >({
    mutationFn: async ({ domain, body }) => {
      const answer = await partialUpdateDomain({
        path: { domain: DEFAULT_DOMAIN, name: domain },
        body,
        throwOnError: true,
      });
      if (answer.status === 200) {
        return answer.data as Domain;
      }
      const name = body.name ?? domain;
      const ended = await waitForTask(
        (answer.data as AsyncOperationResponse).task ?? "",
      );
      if (ended.state !== "completed") {
        throw new DomainJobError(ended);
      }
      return (
        await getDomain({
          path: { domain: DEFAULT_DOMAIN, name: name },
          throwOnError: true,
        })
      ).data;
    },
    onSuccess: async (data, variables) => {
      const name = data.name ?? variables.domain;
      if (name !== variables.domain) {
        // Every cached read under the old name is now a 404
        queryClient.removeQueries({
          queryKey: domainKeys.detail(variables.domain),
        });
      }
      queryClient.setQueryData(domainKeys.detail(name), data);
      await queryClient.invalidateQueries({ queryKey: domainKeys.lists() });
      await queryClient.invalidateQueries({ queryKey: taskKeys.all() });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/**
 * `POST /domains` (`xhandler.add_domain`, as pulpcore's `core.add_domain`): creates a domain with
 * a unique name, its labels and storage, and makes the caller its owner; `201` with the domain,
 * `409 name_taken` if the name is used, `422 invalid_storage` if its bucket can't be used.
 */
export const useCreateDomainMutation = (
  options?: IMutationCallbacks<
    Domain,
    CreateDomainWritable,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<Domain, XhandlerAxiosError, CreateDomainWritable>({
    mutationFn: async (body) =>
      (
        await createDomain({
          path: { domain: DEFAULT_DOMAIN },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      if (data.name) {
        queryClient.setQueryData(domainKeys.detail(data.name), data);
      }
      await queryClient.invalidateQueries({ queryKey: domainKeys.lists() });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

export interface IDomainLabelsVariables {
  domain: string;
  /** Labels to add or change. */
  set: Record<string, string>;
  /** Keys to remove. */
  unset: string[];
}

/**
 * pulpcore's `set_label` / `unset_label` (`change_domain`), one request per changed label as
 * pulp-ui-2 applies a label edit: answers which keys passed and which failed, and why.
 */
export const useDomainLabelsMutation = (
  options?: IMutationCallbacks<
    IBatchResult,
    IDomainLabelsVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<IBatchResult, XhandlerAxiosError, IDomainLabelsVariables>({
    mutationFn: ({ domain, set, unset }) =>
      settleBatch({
        items: [
          ...Object.entries(set).map(([key, value]) => ({ key, value })),
          ...unset.map((key) => ({ key, value: undefined })),
        ],
        label: (item) => item.key,
        request: (item) =>
          item.value === undefined
            ? unsetDomainLabel({
                path: { domain: DEFAULT_DOMAIN, name: domain },
                body: { key: item.key },
                throwOnError: true,
              })
            : setDomainLabel({
                path: { domain: DEFAULT_DOMAIN, name: domain },
                body: { key: item.key, value: item.value },
                throwOnError: true,
              }),
      }),
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({ queryKey: domainKeys.lists() });
      await queryClient.invalidateQueries({
        queryKey: domainKeys.detail(variables.domain),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

export interface IDomainMigrateVariables {
  domain: string;
  body: MigrateDomainStorageWritable;
}

/**
 * `POST /domains/{domain}/migrate` (`change_domain`), pulpcore's storage migration: `202` with
 * the task that copies the domain's files and switches it; the domain shows `migrating` meanwhile.
 */
export const useDomainMigrateMutation = (
  options?: IMutationCallbacks<
    AsyncOperationResponse,
    IDomainMigrateVariables,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<
    AsyncOperationResponse,
    XhandlerAxiosError,
    IDomainMigrateVariables
  >({
    mutationFn: async ({ domain, body }) =>
      (
        await migrateDomainStorage({
          path: { domain: DEFAULT_DOMAIN, name: domain },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({ queryKey: domainKeys.lists() });
      await queryClient.invalidateQueries({
        queryKey: domainKeys.detail(variables.domain),
      });
      await queryClient.invalidateQueries({ queryKey: taskKeys.all() });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/**
 * `DELETE /domains/{domain}` (`delete_domain`, owners): asynchronous, as pulpcore's. `202` with
 * the task that removes it (the domain shows `deleting` meanwhile); `409` while it still has companies.
 */
export const useDomainDeleteMutation = (
  options?: IMutationCallbacks<
    AsyncOperationResponse,
    Domain,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<AsyncOperationResponse, XhandlerAxiosError, Domain>({
    mutationFn: async (deleted) =>
      (
        await deleteDomain({
          path: { domain: DEFAULT_DOMAIN, name: deleted.name ?? "" },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, deleted) => {
      // Its pages are 404s from now on; the list shows it deleting until the task is done
      queryClient.removeQueries({
        predicate: (query) =>
          query.queryKey[1] === "detail" &&
          query.queryKey.includes(deleted.name),
      });
      await queryClient.invalidateQueries({ queryKey: domainKeys.lists() });
      await options?.onSuccess?.(data, deleted);
    },
    onError: options?.onError,
  });
};
