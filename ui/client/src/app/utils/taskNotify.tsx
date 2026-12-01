import type { ReactNode } from "react";

import { Link } from "@tanstack/react-router";

import { extractTaskDomain, extractTaskId } from "./taskHref";

interface INotifyFn {
  (notification: {
    title: string;
    variant: "success" | "danger" | "warning" | "info" | "custom";
    description?: ReactNode;
  }): void;
}

export interface INotifyTaskStartedOptions {
  addNotification: INotifyFn;
  taskHref: string | undefined;
  title: string;
  /** Shown before the link to the task. */
  description?: ReactNode;
}

/** The toast of a write that started a task (`202 {task}`), linking to the task, as pulp-ui-2's. */
export const notifyTaskStarted = ({
  addNotification,
  taskHref,
  title,
  description,
}: INotifyTaskStartedOptions) => {
  const taskId = extractTaskId(taskHref ?? "");
  const domain = extractTaskDomain(taskHref ?? "");
  addNotification({
    title,
    variant: "info",
    description: taskId ? (
      <>
        {description ? <>{description} </> : null}
        Sigue su avance en{" "}
        <Link to="/dominios/$domain/tareas/$taskId" params={{ domain, taskId }}>
          la tarea
        </Link>
        .
      </>
    ) : (
      description
    ),
  });
};
