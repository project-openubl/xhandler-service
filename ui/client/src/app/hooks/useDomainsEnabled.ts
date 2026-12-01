import { useApiStatus } from "./useApiStatus";

/**
 * Whether xhandler-service runs with domains (`/status` `domain_enabled`, pulpcore's
 * `DOMAIN_ENABLED`); when not, every domain page is the default domain's (`DEFAULT_DOMAIN`).
 */
export const useDomainsEnabled = (): boolean => {
  const { xhandler } = useApiStatus();
  return xhandler.data?.domain_enabled ?? false;
};
