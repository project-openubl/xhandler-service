import { defineTabState } from "@app/hooks/usePersistentTab";

/** The user page's tabs; the open one is kept in the URL (`pestana`). */
export const USER_DETAIL_TABS = defineTabState({
  param: "pestana",
  tabs: ["grupos", "roles"],
  defaultValue: "grupos",
});
