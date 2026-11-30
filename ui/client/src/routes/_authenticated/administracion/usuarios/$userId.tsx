import { createFileRoute } from "@tanstack/react-router";

import { DetailRouteError } from "@app/components/DetailRouteError";
import { DetailRoutePending } from "@app/components/DetailRoutePending";
import { UserDetailRoute } from "@app/pages/admin/users/user-detail/UserDetailRoute";
import { userDetailQueryOptions } from "@app/queries/xhandler/users";

export const Route = createFileRoute(
  "/_authenticated/administracion/usuarios/$userId",
)({
  // Without xhandler.view_user the API answers 403, an unknown user 404: DetailRouteError.
  loader: async ({ context: { queryClient }, params: { userId } }) => {
    await queryClient.query({
      ...userDetailQueryOptions({ userId }),
      staleTime: "static",
    });
    return { userId };
  },
  pendingComponent: () => <DetailRoutePending label="Cargando usuario" />,
  errorComponent: DetailRouteError,
  component: UserDetailRoute,
});
