import { z } from "zod";

import { definePersistentState } from "@app/hooks/usePersistentState";
import { defineListState, PAGINATION_STATE } from "@app/utils/listState";

/** What a user's or group's role assignments list keeps; the screen showing it scopes it. */
export const ROLE_ASSIGNMENTS_STATE = defineListState({
  pagination: PAGINATION_STATE,
  filters: definePersistentState({
    key: "filters",
    // The API filters by role (contains) and by domain name (exact).
    schema: z.object({ rol: z.string(), dominio: z.string() }),
    defaultValue: { rol: "", dominio: "" },
  }),
});

/** The roles picker of the assign modal (a modal list: kept in state). */
export const ADD_ROLE_ASSIGNMENT_STATE = defineListState({
  pagination: PAGINATION_STATE,
  filters: definePersistentState({
    key: "filters",
    schema: z.object({ nombre: z.string() }),
    defaultValue: { nombre: "" },
  }),
});
