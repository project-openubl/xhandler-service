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
  type CreateDomain,
  createDomain,
  deleteDomain,
  type Domain,
  getDomain,
  getJob,
  type JobView,
  listDomains,
  type ListDomainsData,
  type PageDomain,
  partialUpdateDomain,
  type PatchDomain,
} from "@app/client/xhandler";
import { DEFAULT_REFETCH_INTERVAL } from "@app/constants";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import type { ListParams } from "../utils/listParams";
import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";
import { isTerminalJobState, jobKeys } from "./jobs";

export const DomainsQueryKey = "domains";

export type IDomainListParams = ListParams<ListDomainsData>;

/** A domain a job is deleting (`DELETE /domains/{domain}` answered `202`): listed, but its pages are gone. */
export const isDomainDeleting = (domain: { status?: string }) =>
  domain.status === "deleting";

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
    // Server-derived state (ADR 0007): poll while a job is deleting one of them.
    refetchInterval: (query) =>
      query.state.data?.items?.some(isDomainDeleting)
        ? DEFAULT_REFETCH_INTERVAL
        : false,
    ...options,
    queryKey: domainKeys.listQuery(params),
    queryFn: async () =>
      (await listDomains({ query: params, throwOnError: true })).data,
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
          path: { domain },
          throwOnError: true,
        })
      ).data,
  });

export const useDomainDetailQuery = ({ domain }: { domain: string }) =>
  useQuery({ ...domainDetailQueryOptions({ domain }), enabled: !!domain });

export const useSuspenseDomainDetailQuery = ({ domain }: { domain: string }) =>
  useSuspenseQuery(domainDetailQueryOptions({ domain }));

/** Thrown when a domain job ends other than `completed`: its error, as the job returned it. */
export class DomainJobError extends Error {
  constructor(readonly job: JobView) {
    super(
      typeof job.error?.description === "string"
        ? job.error.description
        : `El trabajo ${job.name ?? ""} terminó como ${job.state ?? ""}`,
    );
  }
}

/**
 * Polls a domain job until it ends. A rename moves the domain, so the job is looked up under
 * each of `names` (the old one 404s once the job ran, the new one before).
 */
const waitForDomainJob = async ({
  jobId,
  names,
}: {
  jobId: string;
  names: string[];
}): Promise<JobView> => {
  for (;;) {
    for (const domain of names) {
      const { data } = await getJob({ path: { domain, jobId } });
      if (data && isTerminalJobState(data.state)) {
        return data;
      }
    }
    await new Promise((resolve) => setTimeout(resolve, 1000));
  }
};

/**
 * `PATCH /domains/{domain}` (`change_domain`): asynchronous, as pulpcore's AsyncUpdateMixin.
 * Answers `202` with a job; this waits for it and answers the domain as it ended, so a rename
 * gets the new name in `data.name` and the caller follows it.
 */
export const useDomainUpdateMutation = (
  options?: IMutationCallbacks<
    Domain,
    PatchDomain,
    XhandlerAxiosError | DomainJobError
  >,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<Domain, XhandlerAxiosError | DomainJobError, PatchDomain>({
    mutationFn: async (body) => {
      const job = (
        await partialUpdateDomain({
          path: { domain },
          body,
          throwOnError: true,
        })
      ).data;
      const name = body.name ?? domain;
      const ended = await waitForDomainJob({
        jobId: job.id ?? "",
        names: name === domain ? [domain] : [name, domain],
      });
      if (ended.state !== "completed") {
        throw new DomainJobError(ended);
      }
      return (await getDomain({ path: { domain: name }, throwOnError: true }))
        .data;
    },
    onSuccess: async (data, variables) => {
      const name = data.name ?? domain;
      if (name !== domain) {
        // Every cached read under the old name is now a 404
        queryClient.removeQueries({ queryKey: domainKeys.detail(domain) });
      }
      queryClient.setQueryData(domainKeys.detail(name), data);
      await queryClient.invalidateQueries({ queryKey: domainKeys.lists() });
      await queryClient.invalidateQueries({ queryKey: jobKeys.all() });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/**
 * `POST /domains` (`xhandler.add_domain`, as pulpcore's `core.add_domain`): creates a domain with
 * a unique name and makes the caller its owner; `201` with the domain, `409 name_taken` if the
 * name is used.
 */
export const useCreateDomainMutation = (
  options?: IMutationCallbacks<Domain, CreateDomain, XhandlerAxiosError>,
) => {
  const queryClient = useQueryClient();
  return useMutation<Domain, XhandlerAxiosError, CreateDomain>({
    mutationFn: async (body) =>
      (await createDomain({ body, throwOnError: true })).data,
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

/**
 * `DELETE /domains/{domain}` (`delete_domain`, owners): asynchronous, as pulpcore's. `202` with
 * the domain `deleting` while a job removes it; `409` while it still has companies.
 */
export const useDomainDeleteMutation = (
  options?: IMutationCallbacks<Domain, Domain, XhandlerAxiosError>,
) => {
  const queryClient = useQueryClient();
  return useMutation<Domain, XhandlerAxiosError, Domain>({
    mutationFn: async (deleted) =>
      (
        await deleteDomain({
          path: { domain: deleted.name ?? "" },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, deleted) => {
      // Its pages are 404s from now on; the list shows it deleting until the job is done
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
