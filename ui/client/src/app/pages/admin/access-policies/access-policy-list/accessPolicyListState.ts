import { z } from "zod";

import { definePersistentState } from "@app/hooks/usePersistentState";
import {
  defineListState,
  defineSortState,
  PAGINATION_STATE,
} from "@app/utils/listState";

/** Columns the API orders by (pulpcore's AccessPolicyViewSet `ordering`). */
export const ACCESS_POLICY_SORT_KEYS = ["viewset_name", "customized"] as const;

export const ACCESS_POLICY_LIST_STATE = defineListState({
  pagination: PAGINATION_STATE,
  sort: defineSortState({
    columnKeys: ACCESS_POLICY_SORT_KEYS,
    defaultValue: { sortBy: "viewset_name", direction: "asc" },
  }),
  filters: definePersistentState({
    key: "filters",
    // `viewset_name__icontains`, as pulp-ui-2's list.
    schema: z.object({ viewset: z.string() }),
    defaultValue: { viewset: "" },
  }),
});
