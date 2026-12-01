import type { UseQueryOptions } from "@tanstack/react-query";
import {
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";

import {
  addDomainRole,
  type DomainRoleRequest,
  type DomainRoleView,
  findDomainPrincipals,
  listDomainRoles,
  type PrincipalsView,
  removeDomainRole,
} from "@app/client/xhandler";
import { DEFAULT_DOMAIN } from "@app/constants";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";
import { domainKeys } from "./domains";
import { groupKeys } from "./groups";
import { meKeys } from "./me";
import { roleAssignmentKeys } from "./roleAssignments";
import { userKeys } from "./users";

export const DomainRolesQueryKey = "domainRoles";

/** Who holds which role on a domain (pulpcore's `list_roles` on an object). */
export const domainRoleKeys = {
  all: () => [DomainRolesQueryKey] as const,
  list: (domain: string) => [...domainRoleKeys.all(), domain, "list"] as const,
  principals: (domain: string, q: string) =>
    [...domainRoleKeys.all(), domain, "principals", q] as const,
};

type DomainRoleListOptions = Omit<
  UseQueryOptions<DomainRoleView[], XhandlerAxiosError>,
  "queryKey" | "queryFn"
>;

export const domainRolesListQueryOptions = ({
  domain,
  options,
}: {
  domain: string;
  options?: DomainRoleListOptions;
}) =>
  queryOptions<DomainRoleView[], XhandlerAxiosError>({
    ...options,
    queryKey: domainRoleKeys.list(domain),
    queryFn: async () =>
      (
        await listDomainRoles({
          path: { domain: DEFAULT_DOMAIN, name: domain },
          throwOnError: true,
        })
      ).data,
  });

/**
 * `GET …/roles` (`xhandler.manage_roles_domain`): one row per role held on the domain, with its
 * users and groups. Unpaged by the API, so it is read whole.
 */
export const useDomainRolesListQuery = ({
  options,
}: {
  options?: DomainRoleListOptions;
} = {}) => {
  const domain = useSelectedDomain();
  return useQuery(domainRolesListQueryOptions({ domain, options }));
};

export const domainPrincipalsQueryOptions = ({
  domain,
  q,
}: {
  domain: string;
  q: string;
}) =>
  queryOptions<PrincipalsView, XhandlerAxiosError>({
    queryKey: domainRoleKeys.principals(domain, q),
    queryFn: async () =>
      (
        await findDomainPrincipals({
          path: { domain: DEFAULT_DOMAIN, name: domain },
          query: { q },
          throwOnError: true,
        })
      ).data,
  });

/**
 * `GET …/principals?q=` (`xhandler.manage_roles_domain`): the users (by username or email) and
 * groups (by name) matching `q` **exactly**, so a domain admin names someone without seeing
 * every user of the platform. A lookup the user runs (Enter / "Buscar"), so it returns a
 * function that reads through the cache.
 */
export const useDomainPrincipalsLookup = () => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return (q: string) =>
    queryClient.query(domainPrincipalsQueryOptions({ domain, q }));
};

const useDomainRoleMutation = ({
  action,
  options,
}: {
  action: "add" | "remove";
  options?: IMutationCallbacks<
    DomainRoleView,
    DomainRoleRequest,
    XhandlerAxiosError
  >;
}) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return useMutation<DomainRoleView, XhandlerAxiosError, DomainRoleRequest>({
    mutationFn: async (body) =>
      (action === "add"
        ? await addDomainRole({
            path: { domain: DEFAULT_DOMAIN, name: domain },
            body,
            throwOnError: true,
          })
        : await removeDomainRole({
            path: { domain: DEFAULT_DOMAIN, name: domain },
            body,
            throwOnError: true,
          })
      ).data,
    onSuccess: async (data, body) => {
      // The signed-in user may have changed their own permissions here
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: domainRoleKeys.list(domain),
        }),
        queryClient.invalidateQueries({
          queryKey: roleAssignmentKeys.all(),
        }),
        // Any of the named users' and groups' details may show a stale role_count
        queryClient.invalidateQueries({ queryKey: userKeys.all() }),
        queryClient.invalidateQueries({ queryKey: groupKeys.all() }),
        queryClient.invalidateQueries({ queryKey: domainKeys.all() }),
        queryClient.invalidateQueries({ queryKey: meKeys.all() }),
      ]);
      await options?.onSuccess?.(data, body);
    },
    onError: options?.onError,
  });
};

/**
 * `POST …/roles/add` (`xhandler.manage_roles_domain`): gives the role on the domain to the
 * users and groups named; `403 permission_escalation`, `422 unknown_*`, `user_inactive`.
 */
export const useDomainRoleAddMutation = (
  options?: IMutationCallbacks<
    DomainRoleView,
    DomainRoleRequest,
    XhandlerAxiosError
  >,
) => useDomainRoleMutation({ action: "add", options });

/** `POST …/roles/remove`: takes the role from them; the last direct owner stays (`409 last_owner`). */
export const useDomainRoleRemoveMutation = (
  options?: IMutationCallbacks<
    DomainRoleView,
    DomainRoleRequest,
    XhandlerAxiosError
  >,
) => useDomainRoleMutation({ action: "remove", options });
