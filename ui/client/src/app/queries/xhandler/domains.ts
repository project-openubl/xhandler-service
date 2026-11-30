import type { UseQueryOptions } from "@tanstack/react-query";
import {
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
  type DomainSummary,
  getDomain,
  listDomains,
  type UpdateDomain,
  updateDomain,
} from "@app/client/xhandler";
import { DEFAULT_REFETCH_INTERVAL } from "@app/constants";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";

export const DomainsQueryKey = "domains";

/** A domain a job is deleting (`DELETE /domains/{domain}` answered `202`): listed, but its pages are gone. */
export const isDomainDeleting = (domain: { status?: string }) =>
  domain.status === "deleting";

/**
 * Query-key factory mirroring the REST paths; a prefix invalidates every variant. Keys carry the
 * domain's name, as the paths do.
 */
export const domainKeys = {
  all: () => [DomainsQueryKey] as const,
  mine: () => [...domainKeys.all(), "mine"] as const,
  detail: (domain: string) => [...domainKeys.all(), "detail", domain] as const,
};

/**
 * `GET /api/v1/domains`: the domains where the user holds a role, with their permissions there.
 * Unpaged by the API (one row per domain), so it is read whole.
 */
export const myDomainsQueryOptions = queryOptions<
  DomainSummary[],
  XhandlerAxiosError
>({
  queryKey: domainKeys.mine(),
  queryFn: async () => (await listDomains({ throwOnError: true })).data,
  staleTime: 60 * 1000,
  // Server-derived state (ADR 0007): poll while a job is deleting one of them.
  refetchInterval: (query) =>
    query.state.data?.some(isDomainDeleting) ? DEFAULT_REFETCH_INTERVAL : false,
});

/** `options.enabled` lets the shell skip it while xhandler-service is down. */
export const useMyDomainsQuery = ({
  options,
}: {
  options?: Omit<
    UseQueryOptions<DomainSummary[], XhandlerAxiosError>,
    "queryKey" | "queryFn"
  >;
} = {}) => useQuery({ ...options, ...myDomainsQueryOptions });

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

/**
 * `PUT /domains/{domain}` (admin): renames the domain or changes its description, answers the
 * domain. A rename moves the domain to a new path: the old name stops resolving at once, so the
 * caller navigates to the new one (`onSuccess` gets the new name in `data.name`).
 */
export const useDomainUpdateMutation = (
  options?: IMutationCallbacks<Domain, UpdateDomain, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<Domain, XhandlerAxiosError, UpdateDomain>({
    mutationFn: async (body) =>
      (
        await updateDomain({
          path: { domain },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      const name = data.name ?? domain;
      if (name !== domain) {
        // Every cached read under the old name is now a 404
        queryClient.removeQueries({ queryKey: domainKeys.detail(domain) });
      }
      queryClient.setQueryData(domainKeys.detail(name), data);
      // The domain switcher lists names
      await queryClient.invalidateQueries({ queryKey: domainKeys.mine() });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/**
 * `POST /domains`: self-service signup. A person with a verified email creates a domain with a
 * unique name and becomes its owner; `201` with the domain, `409 name_taken` if the name is used.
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
      await queryClient.invalidateQueries({ queryKey: domainKeys.mine() });
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/**
 * `DELETE /domains/{domain}` (`delete_domain`, owners): asynchronous, as pulpcore's. `202` with
 * the domain `deleting` while a job removes it; `409` while it still has companies or
 * documents, or the platform retains it.
 */
export const useDomainDeleteMutation = (
  options?: IMutationCallbacks<
    Domain,
    Domain | DomainSummary,
    XhandlerAxiosError
  >,
) => {
  const queryClient = useQueryClient();
  return useMutation<Domain, XhandlerAxiosError, Domain | DomainSummary>({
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
        predicate: (query) => query.queryKey.includes(deleted.name),
      });
      await queryClient.invalidateQueries({ queryKey: domainKeys.mine() });
      await options?.onSuccess?.(data, deleted);
    },
    onError: options?.onError,
  });
};
