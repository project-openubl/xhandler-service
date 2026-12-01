import { createFileRoute } from "@tanstack/react-router";

import { DetailRouteError } from "@app/components/DetailRouteError";
import { DetailRoutePending } from "@app/components/DetailRoutePending";
import { PlatformDomainDetailRoute } from "@app/pages/platform/domains/domain-detail/PlatformDomainDetailRoute";
import { adminDomainDetailQueryOptions } from "@app/queries/xhandler/platformDomains";

export const Route = createFileRoute(
  "/_authenticated/plataforma/dominios/$domain",
)({
  // Without platform-admin the admin API answers 403, shown by DetailRouteError (ADR 0012).
  loader: async ({ context: { queryClient }, params: { domain } }) => {
    await queryClient.query({
      ...adminDomainDetailQueryOptions({ domain }),
      staleTime: "static",
    });
    return { domain };
  },
  pendingComponent: () => <DetailRoutePending label="Cargando dominio" />,
  errorComponent: DetailRouteError,
  component: PlatformDomainDetailRoute,
});
