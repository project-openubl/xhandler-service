import { defineTabState } from "@app/hooks/usePersistentTab";

/** The company page's tabs, in the order shown; the open one is kept in the URL (`pestana`). */
export const COMPANY_DETAIL_TABS = defineTabState({
  param: "pestana",
  tabs: ["resumen", "configuracion", "certificado", "series", "credenciales"],
  defaultValue: "resumen",
});

export type CompanyDetailTab = NonNullable<
  typeof COMPANY_DETAIL_TABS.tabs
>[number];
