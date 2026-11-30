import { z } from "zod";

import { definePersistentState } from "@app/hooks/usePersistentState";
import { defineListState, PAGINATION_STATE } from "@app/utils/listState";

export const USER_LIST_STATE = defineListState({
  pagination: PAGINATION_STATE,
  filters: definePersistentState({
    key: "filters",
    // The API searches the username (contains) and the email (exact).
    schema: z.object({ usuario: z.string(), correo: z.string() }),
    defaultValue: { usuario: "", correo: "" },
  }),
});
