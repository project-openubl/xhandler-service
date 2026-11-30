import {
  queryOptions,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";

import {
  type Authorization,
  type AuthorizationView,
  authorizePse,
  type CompanyView,
  type EmissionMode,
  listPseAuthorizations,
  revokePseAuthorization,
  type RevokePseAuthorizationResponse,
  setEmissionMode,
} from "@app/client/xhandler";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";

import type { IMutationCallbacks } from "../utils/mutationCallbacks";
import type { XhandlerAxiosError } from "../utils/openapiErrorTypes";
import { companyKeys } from "./companies";

export const PseQueryKey = "pse";

/** A company's emission modes (`PseResource.EmissionMode`); the spec types it as a string. */
export const EMISSION_MODES = ["software", "pse"] as const;

export type EmissionModeValue = (typeof EMISSION_MODES)[number];

export const isEmissionMode = (value: string): value is EmissionModeValue =>
  (EMISSION_MODES as readonly string[]).includes(value);

export const pseKeys = {
  all: () => [PseQueryKey] as const,
  authorizations: (domain: string, companyId: string) =>
    [...pseKeys.all(), domain, companyId, "authorizations"] as const,
};

/** The authorization in force: registered and not revoked (approval may still be pending). */
export const activeAuthorization = (
  authorizations: AuthorizationView[] | undefined,
): AuthorizationView | undefined =>
  authorizations?.find((authorization) => !authorization.revoked_at);

/**
 * `GET …/companies/{id}/pse`: the company's PSE authorizations, newest first. Unpaged by the API
 * (a handful per company), so it is read whole.
 */
export const pseAuthorizationsQueryOptions = ({
  domain,
  companyId,
}: {
  domain: string;
  companyId: string;
}) =>
  queryOptions<AuthorizationView[], XhandlerAxiosError>({
    queryKey: pseKeys.authorizations(domain, companyId),
    queryFn: async () =>
      (
        await listPseAuthorizations({
          path: { domain, companyId },
          throwOnError: true,
        })
      ).data,
  });

export const usePseAuthorizationsQuery = ({
  companyId,
}: {
  companyId: string;
}) => {
  const domain = useSelectedDomain();
  return useQuery({
    ...pseAuthorizationsQueryOptions({ domain, companyId }),
    enabled: !!domain && !!companyId,
  });
};

/** Both writes change the company's emission mode or the authorizations it depends on. */
const useInvalidatePse = (companyId: string) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  return async () => {
    await queryClient.invalidateQueries({
      queryKey: pseKeys.authorizations(domain, companyId),
    });
    await queryClient.invalidateQueries({
      queryKey: companyKeys.detail(domain, companyId),
    });
    void queryClient.invalidateQueries({
      queryKey: companyKeys.list(domain),
    });
  };
};

/** `POST …/pse/authorization` (admin): registers the SOL authorization with its evidence. */
export const useAuthorizePseMutation = (
  companyId: string,
  options?: IMutationCallbacks<
    AuthorizationView,
    Authorization,
    XhandlerAxiosError
  >,
) => {
  const domain = useSelectedDomain();
  const invalidate = useInvalidatePse(companyId);
  return useMutation<AuthorizationView, XhandlerAxiosError, Authorization>({
    mutationFn: async (body) =>
      (
        await authorizePse({
          path: { domain, companyId },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, body) => {
      await invalidate();
      await options?.onSuccess?.(data, body);
    },
    onError: options?.onError,
  });
};

/** `DELETE …/pse/authorization` (admin): PSE stops and the company goes back to software. */
export const useRevokePseMutation = (
  companyId: string,
  options?: IMutationCallbacks<
    RevokePseAuthorizationResponse,
    void,
    XhandlerAxiosError
  >,
) => {
  const domain = useSelectedDomain();
  const invalidate = useInvalidatePse(companyId);
  return useMutation<RevokePseAuthorizationResponse, XhandlerAxiosError, void>({
    mutationFn: async () =>
      (
        await revokePseAuthorization({
          path: { domain, companyId },
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, variables) => {
      await invalidate();
      await options?.onSuccess?.(data, variables);
    },
    onError: options?.onError,
  });
};

/** `PUT …/pse/mode` (admin): answers the company with its new mode. */
export const useSetEmissionModeMutation = (
  companyId: string,
  options?: IMutationCallbacks<CompanyView, EmissionMode, XhandlerAxiosError>,
) => {
  const domain = useSelectedDomain();
  const queryClient = useQueryClient();
  const invalidate = useInvalidatePse(companyId);
  return useMutation<CompanyView, XhandlerAxiosError, EmissionMode>({
    mutationFn: async (body) =>
      (
        await setEmissionMode({
          path: { domain, companyId },
          body,
          throwOnError: true,
        })
      ).data,
    onSuccess: async (data, body) => {
      queryClient.setQueryData(companyKeys.detail(domain, companyId), data);
      await invalidate();
      await options?.onSuccess?.(data, body);
    },
    onError: options?.onError,
  });
};
