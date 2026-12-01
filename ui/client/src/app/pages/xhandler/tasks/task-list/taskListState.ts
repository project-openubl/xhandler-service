import { z } from "zod";

import { definePersistentState } from "@app/hooks/usePersistentState";
import { isTaskState } from "@app/queries/xhandler/tasks";
import {
  defineListState,
  PAGINATION_STATE,
  schemaFromGuard,
} from "@app/utils/listState";

export const TASK_LIST_STATE = defineListState({
  pagination: PAGINATION_STATE,
  filters: definePersistentState({
    key: "filters",
    schema: z.object({
      // The API filters one state at a time: a list of at most one (SingleSelectFilter).
      estado: z.array(schemaFromGuard(isTaskState)).max(1),
      nombre: z.string(),
    }),
    defaultValue: { estado: [], nombre: "" },
  }),
});
