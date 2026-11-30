import { z } from "zod";

import { definePersistentState } from "@app/hooks/usePersistentState";
import {
  defineListState,
  defineSortState,
  PAGINATION_STATE,
} from "@app/utils/listState";

/** Columns the API orders by (`ordering`, as pulpcore's). */
export const DOMAIN_SORT_KEYS = ["name"] as const;

export const DOMAIN_LIST_STATE = defineListState({
  pagination: PAGINATION_STATE,
  sort: defineSortState({
    columnKeys: DOMAIN_SORT_KEYS,
    defaultValue: { sortBy: "name", direction: "asc" },
  }),
  filters: definePersistentState({
    key: "filters",
    // `name__icontains` and `pulp_label_select`, as pulpcore's DomainFilter.
    schema: z.object({ nombre: z.string(), etiqueta: z.string() }),
    defaultValue: { nombre: "", etiqueta: "" },
  }),
});
