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
  type CreateDomain,
  createDomain,
  deleteDomain,
  type Domain,
  domainAddRole,
  domainListRoles,
  domainRemoveRole,
  getDomain,
  getMyDomainPermissions,
  getRequestDomainPermissions,
  listDomains,
  type ListDomainsData,
  listTasks,
  type MigrateDomainStorage,
  migrateDomainStorage,
  type NestedRole,
  type ObjectRoles,
  type PageDomain,
  partialUpdateDomain,
  type PatchDomain,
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

/** A domain's pk: the last segment of its `xh_href` (pulpcore's pulp_href, `…/domains/<uuid>/`). */
export const domainPk = (domain: { xh_href?: string }): string =>
  (domain.xh_href ?? "").replace(/\/+$/, "").split("/").pop() ?? "";

/** A domain's PRN (`prn:xhandler.domain:<uuid>`), as its tasks reserve it. */
export const domainPrn = (domain: { prn?: string; xh_href?: string }): string =>
  domain.prn ?? `prn:xhandler.domain:${domainPk(domain)}`;

/** Thrown when no domain the caller may view has that name (the API's 404 for a foreign domain too). */
export class DomainNotFoundError extends Error {
  constructor(readonly name: string) {
    super(`No existe el dominio ${name}.`);
  }
}

/** The domain named `name`: the UI's addresses name domains, the API addresses them by pk. */
export const findDomainByName = async (name: string): Promise<Domain> => {
  const page = (
    await listDomains({
      path: { domain: DEFAULT_DOMAIN },
      query: { name, limit: 1 },
      throwOnError: true,
    })
  ).data;
  const found = page.results?.[0];
  if (!found) {
    throw new DomainNotFoundError(name);
  }
  return found;
};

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
  roles: (domain: string) => [...domainKeys.detail(domain), "roles"] as const,
};

type DomainListOptions = Omit<
  UseQueryOptions<PageDomain, XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

/**
 * `GET /api/v1/domains`: a page of the domains the caller may view (pulpcore's DomainViewSet,
 * listed from any prefix), filtered by name and labels as pulpcore's DomainFilter.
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

/** The domain named `domain` (the name in the UI's address), found through the list's `name` filter. */
export const domainDetailQueryOptions = ({ domain }: { domain: string }) =>
  queryOptions<Domain, XhandlerAxiosError | DomainNotFoundError>({
    queryKey: domainKeys.detail(domain),
    queryFn: () => findDomainByName(domain),
  });

/**
 * The names of the domains `hrefs` name (role assignments name a domain by its pk href, as
 * pulpcore's), through the list's `xh_href__in`; a domain the caller can't view stays unnamed.
 */
export const useDomainNamesQuery = ({ hrefs }: { hrefs: string[] }) => {
  const unique = [...new Set(hrefs)].sort();
  const { data } = useQuery(
    queryOptions({
      queryKey: [...domainKeys.lists(), "names", unique] as const,
      queryFn: async () =>
        (
          await listDomains({
            path: { domain: DEFAULT_DOMAIN },
            query: { xh_href__in: unique.join(","), limit: unique.length },
            throwOnError: true,
          })
        ).data,
      enabled: unique.length > 0,
      placeholderData: keepPreviousData,
    }),
  );
  const names: Record<string, string> = {};
  for (const domain of data?.results ?? []) {
    if (domain.xh_href && domain.name) names[domain.xh_href] = domain.name;
  }
  return names;
};

export const useDomainDetailQuery = ({ domain }: { domain: string }) =>
  useQuery({ ...domainDetailQueryOptions({ domain }), enabled: !!domain });

export const useSuspenseDomainDetailQuery = ({ domain }: { domain: string }) =>
  useSuspenseQuery(domainDetailQueryOptions({ domain }));

/**
 * `GET /{domain}/api/v1/domains/my_permissions/`: the caller's permissions in the domain named
 * `domain` (global ones, those on the objects inside it and those on the Domain object; ADR 0004).
 * Read by name on the request's domain, so a user with only domain-level roles (who can't list the
 * domain, as in pulpcore) still gets them.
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
        await getRequestDomainPermissions({
          path: { domain },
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
  domains: Domain[];
  enabled?: boolean;
}): Record<string, string[] | undefined> => {
  const results = useQueries({
    queries: domains.map((domain) =>
      queryOptions<string[], XhandlerAxiosError>({
        queryKey: domainKeys.myPermissions(domain.name ?? ""),
        queryFn: async () =>
          (
            await getMyDomainPermissions({
              path: { domain: DEFAULT_DOMAIN, pk: domainPk(domain) },
              throwOnError: true,
            })
          ).data.permissions,
        enabled,
      }),
    ),
  });
  return Object.fromEntries(
    domains.map((domain, i) => [domain.name ?? "", results[i]?.data]),
  );
};

/**
 * The tasks in flight on each of `domains` (pulp-ui-2's ResourceTaskStatus): waiting or running
 * tasks reserving the domain's PRN, read from the default domain (where domain operations run);
 * polled while there are any.
 */
export const useDomainsTasksQuery = ({
  domains,
  enabled = true,
}: {
  domains: Domain[];
  enabled?: boolean;
}): Record<string, Task[]> => {
  const prns = domains.map(domainPrn);
  const { data } = useQuery(
    queryOptions({
      queryKey: [...taskKeys.list(DEFAULT_DOMAIN), "reserving", prns],
      queryFn: async () =>
        (
          await listTasks({
            path: { domain: DEFAULT_DOMAIN },
            query: {
              reserved_resources__in: prns.join(","),
              state__in: "waiting,running,canceling",
              limit: 100,
            },
            throwOnError: true,
          })
        ).data,
      enabled: enabled && prns.length > 0,
      refetchInterval: (query) =>
        (query.state.data?.count ?? 0) > 0 ? DEFAULT_REFETCH_INTERVAL : false,
    }),
  );
  const byPrn: Record<string, Task[]> = {};
  for (const task of data?.results ?? []) {
    for (const resource of task.reserved_resources_record ?? []) {
      const prn = resource.replace(/^shared:/, "");
      if (prns.includes(prn) && !resource.startsWith("shared:")) {
        (byPrn[prn] ??= []).push(task);
      }
    }
  }
  return byPrn;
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
  /** The domain as it is (its pk addresses it; its name keys the cache). */
  domain: Domain;
  body: PatchDomain;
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
      const pk = domainPk(domain);
      const answer = await partialUpdateDomain({
        path: { domain: DEFAULT_DOMAIN, pk },
        body,
        throwOnError: true,
      });
      if (answer.status === 200) {
        return answer.data as Domain;
      }
      const ended = await waitForTask(
        (answer.data as AsyncOperationResponse).task ?? "",
      );
      if (ended.state !== "completed") {
        throw new DomainJobError(ended);
      }
      return (
        await getDomain({
          path: { domain: DEFAULT_DOMAIN, pk },
          throwOnError: true,
        })
      ).data;
    },
    onSuccess: async (data, variables) => {
      const before = variables.domain.name ?? "";
      const name = data.name ?? before;
      if (name !== before) {
        // Every cached read under the old name is now a 404
        queryClient.removeQueries({ queryKey: domainKeys.detail(before) });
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
  options?: IMutationCallbacks<Domain, CreateDomain, XhandlerAxiosError>,
) => {
  const queryClient = useQueryClient();
  return useMutation<Domain, XhandlerAxiosError, CreateDomain>({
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
  domain: Domain;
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
                path: { domain: DEFAULT_DOMAIN, pk: domainPk(domain) },
                body: { key: item.key },
                throwOnError: true,
              })
            : setDomainLabel({
                path: { domain: DEFAULT_DOMAIN, pk: domainPk(domain) },
                body: { key: item.key, value: item.value },
                throwOnError: true,
              }),
      }),
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({ queryKey: domainKeys.lists() });
      await queryClient.invalidateQueries({
        queryKey: domainKeys.detail(variables.domain.name ?? ""),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

export interface IDomainMigrateVariables {
  /** The domain whose files move: pulp's migrate acts on the domain the path names. */
  domain: string;
  body: MigrateDomainStorage;
}

/**
 * `POST /{domain}/api/v1/domains/migrate` (`change_domain`), pulpcore's storage migration on the
 * request's domain: `202` with the task that copies the domain's files and switches it (the
 * domain's other tasks wait meanwhile).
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
          path: { domain },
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
      // The task runs in the domain itself, out of the list's task read: refresh once it ends
      void waitForTask(data.task ?? "").then(async () => {
        await queryClient.invalidateQueries({ queryKey: domainKeys.lists() });
        await queryClient.invalidateQueries({ queryKey: taskKeys.all() });
      });
    },
    onError: options?.onError,
  });
};

/**
 * `DELETE /domains/{pk}` (`delete_domain`, owners): always a task, as pulpcore's AsyncRemoveMixin;
 * the task fails (`XH0029`) while the domain still has companies.
 */
export const useDomainDeleteMutation = (
  options?: IMutationCallbacks<
    AsyncOperationResponse,
    Domain,
    XhandlerAxiosError
  > & {
    /** Called once the delete task ends (in the background), whatever its state. */
    onTaskEnded?: (task: Task, deleted: Domain) => void;
  },
) => {
  const queryClient = useQueryClient();
  return useMutation<AsyncOperationResponse, XhandlerAxiosError, Domain>({
    mutationFn: async (deleted) =>
      (
        await deleteDomain({
          path: { domain: DEFAULT_DOMAIN, pk: domainPk(deleted) },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, deleted) => {
      // The list shows the task in flight on its row (pulp-ui-2's resource task status)
      await queryClient.invalidateQueries({ queryKey: domainKeys.lists() });
      await queryClient.invalidateQueries({ queryKey: taskKeys.all() });
      await options?.onSuccess?.(data, deleted);
      // The task may end before the list's next read: refresh the list once it does
      void waitForTask(data.task ?? "").then(async (ended) => {
        await queryClient.invalidateQueries({ queryKey: domainKeys.lists() });
        await queryClient.invalidateQueries({ queryKey: taskKeys.all() });
        options?.onTaskEnded?.(ended, deleted);
      });
    },
    onError: options?.onError,
  });
};

/**
 * pulpcore's `list_roles` on the Domain object (`manage_roles_domain`): who holds which role on
 * the domain itself.
 */
export const domainObjectRolesQueryOptions = ({
  name,
  pk,
}: {
  name: string;
  pk: string;
}) =>
  queryOptions<ObjectRoles, XhandlerAxiosError>({
    queryKey: [...domainKeys.roles(name), pk],
    queryFn: async () =>
      (
        await domainListRoles({
          path: { domain: DEFAULT_DOMAIN, pk },
          throwOnError: true,
        })
      ).data,
  });

export const useDomainObjectRolesQuery = ({
  domain,
  enabled = true,
}: {
  domain: Domain;
  enabled?: boolean;
}) =>
  useQuery({
    ...domainObjectRolesQueryOptions({
      name: domain.name ?? "",
      pk: domainPk(domain),
    }),
    enabled,
  });

export interface IDomainObjectRoleVariables {
  domain: Domain;
  body: NestedRole;
}

const useDomainObjectRoleMutation = ({
  action,
  options,
}: {
  action: "add" | "remove";
  options?: IMutationCallbacks<
    NestedRole,
    IDomainObjectRoleVariables,
    XhandlerAxiosError
  >;
}) => {
  const queryClient = useQueryClient();
  return useMutation<
    NestedRole,
    XhandlerAxiosError,
    IDomainObjectRoleVariables
  >({
    mutationFn: async ({ domain, body }) => {
      const request = action === "add" ? domainAddRole : domainRemoveRole;
      return (
        await request({
          path: { domain: DEFAULT_DOMAIN, pk: domainPk(domain) },
          body,
          throwOnError: true,
        })
      ).data;
    },
    onSuccess: async (data, variables) => {
      await queryClient.invalidateQueries({
        queryKey: domainKeys.roles(variables.domain.name ?? ""),
      });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/** pulpcore's `add_role` on the Domain object: `201` echoing the role, users and groups. */
export const useDomainAddRoleMutation = (
  options?: IMutationCallbacks<
    NestedRole,
    IDomainObjectRoleVariables,
    XhandlerAxiosError
  >,
) => useDomainObjectRoleMutation({ action: "add", options });

/** pulpcore's `remove_role` on the Domain object. */
export const useDomainRemoveRoleMutation = (
  options?: IMutationCallbacks<
    NestedRole,
    IDomainObjectRoleVariables,
    XhandlerAxiosError
  >,
) => useDomainObjectRoleMutation({ action: "remove", options });
