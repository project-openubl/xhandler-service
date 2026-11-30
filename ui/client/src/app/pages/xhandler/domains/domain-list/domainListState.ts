import { z } from "zod";

import { definePersistentState } from "@app/hooks/usePersistentState";
import { defineListState, PAGINATION_STATE } from "@app/utils/listState";

export const DOMAIN_LIST_STATE = defineListState({
  pagination: PAGINATION_STATE,
  filters: definePersistentState({
    key: "filters",
    // The API filters names by `name__icontains`, as pulpcore's DomainFilter.
    schema: z.object({ nombre: z.string() }),
    defaultValue: { nombre: "" },
  }),
});
