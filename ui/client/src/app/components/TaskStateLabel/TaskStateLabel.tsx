import type React from "react";

import { Label } from "@patternfly/react-core";

import { isTaskState } from "@app/queries/xhandler/tasks";

import { TASK_STATE_PRESENTATION } from "./taskStatePresentation";

interface ITaskStateLabelProps {
  state: string | undefined;
}

/** A task's state as the server reports it (ADR 0007); an unknown state shows as returned. */
export const TaskStateLabel: React.FC<ITaskStateLabelProps> = ({ state }) => {
  if (!state) return "-";
  if (!isTaskState(state)) {
    return <Label isCompact>{state}</Label>;
  }
  const { label, color, icon } = TASK_STATE_PRESENTATION[state];
  return (
    <Label color={color} icon={icon} isCompact>
      {label}
    </Label>
  );
};
