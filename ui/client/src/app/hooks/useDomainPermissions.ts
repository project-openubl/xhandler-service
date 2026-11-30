import { useMyDomainsQuery } from "@app/queries/xhandler/domains";
import {
  DOMAIN_PERMISSION_ACTIONS,
  type DomainPermission,
  type IGateProps,
} from "@app/utils/permissions";

import { useSelectedDomain } from "./useSelectedDomain";

/** The props that disable an action the domain's permissions don't allow, with the reason. */
export const domainDeniedProps = (
  permission: DomainPermission,
): IGateProps => ({
  isAriaDisabled: true,
  tooltipProps: {
    content: `No tienes permiso para ${DOMAIN_PERMISSION_ACTIONS[permission]} en este dominio.`,
  },
});

/**
 * The user's permissions in the domain in the URL, from `GET /domains` (ADR 0004): gate an
 * action with the permission its endpoint requires. `can` is `true` until the domains load (or
 * when they can't be read): the server still enforces every call.
 */
export const useDomainPermissions = () => {
  const domain = useSelectedDomain();
  const { data, isSuccess } = useMyDomainsQuery();
  const permissions =
    data?.find((item) => item.name === domain)?.permissions ?? [];

  const can = (permission: DomainPermission): boolean =>
    !isSuccess || permissions.includes(permission);

  /** Spread onto an action (`GatedButton`, a row action) to disable it with the reason. */
  const disabledProps = (permission: DomainPermission): IGateProps =>
    can(permission) ? {} : domainDeniedProps(permission);

  return { permissions, can, disabledProps };
};
