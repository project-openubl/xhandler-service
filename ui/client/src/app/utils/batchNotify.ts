import type { INotificationsContextValue } from "@app/context/Notifications/NotificationsContext";
import type { IBatchResult } from "@app/queries/utils/settleBatch";
import { getMutationErrorMessage } from "@app/utils/apiError";

interface INotifyBatchResultOptions {
  addNotification: INotificationsContextValue["addNotification"];
  result: IBatchResult;
  /** How many items were added, singular and plural: `["rol", "roles"]`. */
  noun: readonly [string, string];
  /** What the items were added to: `al usuario alice`. */
  target: string;
}

const countOf = ({
  count,
  noun,
}: {
  count: number;
  noun: readonly [string, string];
}) => `${count} ${count === 1 ? noun[0] : noun[1]}`;

/**
 * Toasts a batch add: one success toast, and one danger toast naming what failed with the
 * server's reason, so a partial failure is never silent.
 */
export const notifyBatchResult = ({
  addNotification,
  result: { succeeded, failed },
  noun,
  target,
}: INotifyBatchResultOptions) => {
  if (succeeded.length > 0) {
    addNotification({
      variant: "success",
      title: `${succeeded.length === 1 ? "Se agregó" : "Se agregaron"} ${countOf({ count: succeeded.length, noun })} ${target}`,
    });
  }
  if (failed.length > 0) {
    // The first failure's server message says why (a 403, role_assigned…)
    const { description } = getMutationErrorMessage({
      error: failed[0].error,
      fallback: "",
    });
    addNotification({
      variant: "danger",
      title: `${failed.length === 1 ? "No se pudo" : "No se pudieron"} agregar ${countOf({ count: failed.length, noun })} ${target}: ${failed
        .map((failure) => failure.label)
        .join(", ")}`,
      description,
    });
  }
};
