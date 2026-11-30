import { z } from "zod";

import { definePersistentState } from "@app/hooks/usePersistentState";
import { defineListState, PAGINATION_STATE } from "@app/utils/listState";

/** The users picker of the add modal (a modal list: kept in state). */
export const ADD_GROUP_USERS_STATE = defineListState({
  pagination: PAGINATION_STATE,
  filters: definePersistentState({
    key: "filters",
    schema: z.object({ usuario: z.string(), correo: z.string() }),
    defaultValue: { usuario: "", correo: "" },
  }),
});
