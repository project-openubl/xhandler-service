import { z } from "zod";

import { definePersistentState } from "@app/hooks/usePersistentState";
import { defineListState, PAGINATION_STATE } from "@app/utils/listState";

/** The groups picker of the add modal (a modal list: kept in state). */
export const ADD_USER_GROUP_STATE = defineListState({
  pagination: PAGINATION_STATE,
  filters: definePersistentState({
    key: "filters",
    schema: z.object({ nombre: z.string() }),
    defaultValue: { nombre: "" },
  }),
});
