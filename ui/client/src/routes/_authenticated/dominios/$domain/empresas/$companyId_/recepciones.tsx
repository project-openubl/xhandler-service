import { createFileRoute } from "@tanstack/react-router";

import { DetailRouteError } from "@app/components/DetailRouteError";
import { DetailRoutePending } from "@app/components/DetailRoutePending";
import { ReceptionListRoute } from "@app/pages/xhandler/receptions/reception-list/ReceptionListRoute";
import { RECEPTION_LIST_STATE } from "@app/pages/xhandler/receptions/reception-list/receptionListState";
import { companyDetailQueryOptions } from "@app/queries/xhandler/companies";
import { listSearch } from "@app/utils/listState";

const { validateSearch, search } = listSearch(RECEPTION_LIST_STATE);

// `$companyId_`: under the company's address without nesting in its detail page.
export const Route = createFileRoute(
  "/_authenticated/dominios/$domain/empresas/$companyId_/recepciones",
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
  component: ReceptionListRoute,
});
