import { createFileRoute } from "@tanstack/react-router";

import { DetailRouteError } from "@app/components/DetailRouteError";
import { DetailRoutePending } from "@app/components/DetailRoutePending";
import { GroupDetailRoute } from "@app/pages/admin/groups/group-detail/GroupDetailRoute";
import { groupDetailQueryOptions } from "@app/queries/xhandler/groups";

export const Route = createFileRoute(
  "/_authenticated/administracion/grupos/$groupId",
)({
  // Without xhandler.view_group the API answers 403, an unknown group 404: DetailRouteError.
  loader: async ({ context: { queryClient }, params: { groupId } }) => {
    await queryClient.query({
      ...groupDetailQueryOptions({ groupId }),
      staleTime: "static",
    });
    return { groupId };
  },
  pendingComponent: () => <DetailRoutePending label="Cargando grupo" />,
  errorComponent: DetailRouteError,
  component: GroupDetailRoute,
});
