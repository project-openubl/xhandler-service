import { createFileRoute } from "@tanstack/react-router";

import { TaskList } from "@app/pages/xhandler/tasks/task-list/TaskList";
import { TASK_LIST_STATE } from "@app/pages/xhandler/tasks/task-list/taskListState";
import { listSearch } from "@app/utils/listState";

const { validateSearch, search } = listSearch(TASK_LIST_STATE);

export const Route = createFileRoute(
  "/_authenticated/dominios/$domain/tareas/",
)({
  validateSearch,
  search,
  component: TaskList,
});
