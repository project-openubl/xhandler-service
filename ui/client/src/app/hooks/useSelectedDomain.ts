import { useParams } from "@tanstack/react-router";

/**
 * The domain in the URL (`/dominios/$domain/…`, ADR 0002): its unique name, the same one the
 * API's paths carry. Empty outside domain pages. The one hook that reads the path param, so
 * queries scope themselves to the domain.
 */
export const useSelectedDomain = (): string => {
  const { domain } = useParams({ strict: false });
  return domain ?? "";
};
