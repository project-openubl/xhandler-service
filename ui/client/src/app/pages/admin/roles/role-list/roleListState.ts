import { z } from "zod";

import { definePersistentState } from "@app/hooks/usePersistentState";
import {
  defineListState,
  PAGINATION_STATE,
  schemaFromGuard,
} from "@app/utils/listState";

/** The `locked` filter's values, as the picker and the URL write them. */
export const LOCKED_FILTER_VALUES = ["si", "no"] as const;

export type LockedFilterValue = (typeof LOCKED_FILTER_VALUES)[number];

export const isLockedFilterValue = (
  value: string,
): value is LockedFilterValue =>
  (LOCKED_FILTER_VALUES as readonly string[]).includes(value);

export const ROLE_LIST_STATE = defineListState({
  pagination: PAGINATION_STATE,
  filters: definePersistentState({
    key: "filters",
    // The API searches the name (contains) and filters by `locked`, one value at a time.
    schema: z.object({
      nombre: z.string(),
      bloqueado: z.array(schemaFromGuard(isLockedFilterValue)).max(1),
    }),
    defaultValue: { nombre: "", bloqueado: [] },
  }),
});
