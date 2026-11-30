import { createFileRoute } from "@tanstack/react-router";

import { DetailRouteError } from "@app/components/DetailRouteError";
import { DetailRoutePending } from "@app/components/DetailRoutePending";
import { AdapterTokenListRoute } from "@app/pages/xhandler/adapter-tokens/adapter-token-list/AdapterTokenListRoute";
import { companyDetailQueryOptions } from "@app/queries/xhandler/companies";
import { listSearch, PAGINATION_LIST_STATE } from "@app/utils/listState";

const { validateSearch, search } = listSearch(PAGINATION_LIST_STATE);

// `$companyId_`: under the company's address without nesting in its detail page.
export const Route = createFileRoute(
  "/_authenticated/dominios/$domain/empresas/$companyId_/adaptadores",
)({
  validateSearch,
  search,
  loader: async ({
    context: { queryClient },
    params: { domain, companyId },
  }) => {
    await queryClient.query({
      ...companyDetailQueryOptions({ domain, companyId }),
      staleTime: "static",
    });
    return { companyId };
  },
  pendingComponent: () => <DetailRoutePending label="Cargando empresa" />,
  errorComponent: DetailRouteError,
  component: AdapterTokenListRoute,
});
