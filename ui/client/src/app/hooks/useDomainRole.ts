import { useMyDomainsQuery } from "@app/queries/xhandler/domains";

import { useSelectedDomain } from "./useSelectedDomain";

/** Membership roles of a domain, strongest first (xhandler's `Role`). */
export const DOMAIN_ROLES = ["owner", "admin", "operator", "viewer"] as const;

export type DomainRole = (typeof DOMAIN_ROLES)[number];

/** The roles an action can require, as the API's `DomainAccess.enter(…, minimum)` does. */
export type MinimumDomainRole = DomainRole;

export const DOMAIN_ROLE_LABELS: Record<DomainRole, string> = {
  owner: "Propietario",
  admin: "Administrador",
  operator: "Operador",
  viewer: "Lector",
};

/** Mirrors `Role#allows`: a stronger role does what a weaker one may. */
export const domainRoleAllows = ({
  role,
  minimum,
}: {
  role: string | undefined;
  minimum: MinimumDomainRole;
}): boolean => {
  const index = DOMAIN_ROLES.indexOf(role as DomainRole);
  return index >= 0 && index <= DOMAIN_ROLES.indexOf(minimum);
};

/**
 * The user's role in the domain in the URL and the gates it opens (ADR 0004). Like searchpe's
 * permissions, `can` is `true` until the memberships load.
 */
export const useDomainRole = () => {
  const domain = useSelectedDomain();
  const { data, isSuccess } = useMyDomainsQuery();
  const role = data?.find((item) => item.name === domain)?.role;

  const can = (minimum: MinimumDomainRole): boolean =>
    !isSuccess || domainRoleAllows({ role, minimum });

  const disabledProps = (minimum: MinimumDomainRole) =>
    can(minimum)
      ? {}
      : {
          isAriaDisabled: true,
          tooltipProps: {
            content: `Necesitas el rol ${DOMAIN_ROLE_LABELS[minimum]} o superior en este dominio.`,
          },
        };

  return { role, can, disabledProps };
};
