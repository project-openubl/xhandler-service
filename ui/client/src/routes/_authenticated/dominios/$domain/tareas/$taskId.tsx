import { createFileRoute } from "@tanstack/react-router";

import { DetailRouteError } from "@app/components/DetailRouteError";
import { DetailRoutePending } from "@app/components/DetailRoutePending";
import { TaskDetailRoute } from "@app/pages/xhandler/tasks/task-detail/TaskDetailRoute";
import { taskDetailQueryOptions } from "@app/queries/xhandler/tasks";

export const Route = createFileRoute(
  "/_authenticated/dominios/$domain/tareas/$taskId",
)({
  // An unknown task, or another domain's, is a 404, shown by DetailRouteError.
  loader: async ({ context: { queryClient }, params: { domain, taskId } }) => {
    await queryClient.query({
      ...taskDetailQueryOptions({ domain, taskId }),
      staleTime: "static",
    });
    return { taskId };
  },
  pendingComponent: () => <DetailRoutePending label="Cargando tarea" />,
  errorComponent: DetailRouteError,
  component: TaskDetailRoute,
});
