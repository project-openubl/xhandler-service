import { createFileRoute } from "@tanstack/react-router";

import { DetailRouteError } from "@app/components/DetailRouteError";
import { DetailRoutePending } from "@app/components/DetailRoutePending";
import { DocumentDetailRoute } from "@app/pages/xhandler/documents/document-detail/DocumentDetailRoute";
import { documentDetailQueryOptions } from "@app/queries/xhandler/documents";

export const Route = createFileRoute(
  "/_authenticated/dominios/$domain/documentos/$documentId",
)({
  loader: async ({
    context: { queryClient },
    params: { domain, documentId },
  }) => {
    await queryClient.query({
      ...documentDetailQueryOptions({ domain, documentId }),
      staleTime: "static",
    });
    return { documentId };
  },
  pendingComponent: () => <DetailRoutePending label="Cargando comprobante" />,
  errorComponent: DetailRouteError,
  component: DocumentDetailRoute,
});
