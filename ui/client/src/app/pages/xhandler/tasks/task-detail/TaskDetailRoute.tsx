import type React from "react";

import { getRouteApi } from "@tanstack/react-router";

import { TaskDetail } from "./TaskDetail";

const routeApi = getRouteApi("/_authenticated/dominios/$domain/tareas/$taskId");

export const TaskDetailRoute: React.FC = () => {
  const { taskId } = routeApi.useLoaderData();
  return <TaskDetail taskId={taskId} />;
};
