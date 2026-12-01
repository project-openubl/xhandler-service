import type { ReactNode } from "react";

import type { AsyncOperationResponse } from "@app/client/xhandler";
import { useNotifications } from "@app/hooks/useNotifications";
import { notifyTaskStarted } from "@app/utils/taskNotify";

/**
 * Reports a write that started a task (ADR 0007), as pulp-ui-2's `useTaskReporter`: one toast
 * when the `202` arrives, linking to the task, whose page follows it until it ends.
 */
export const useTaskReporter = () => {
  const { addNotification } = useNotifications();
  const reportStarted = ({
    response,
    title,
    description,
  }: {
    response: AsyncOperationResponse;
    title: string;
    description?: ReactNode;
  }) =>
    notifyTaskStarted({
      addNotification,
      taskHref: response.task,
      title,
      description,
    });
  return { reportStarted };
};
