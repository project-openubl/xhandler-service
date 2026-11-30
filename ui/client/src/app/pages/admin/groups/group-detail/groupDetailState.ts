import { defineTabState } from "@app/hooks/usePersistentTab";

/** The group page's tabs; the open one is kept in the URL (`pestana`). */
export const GROUP_DETAIL_TABS = defineTabState({
  param: "pestana",
  tabs: ["usuarios", "roles"],
  defaultValue: "usuarios",
});
