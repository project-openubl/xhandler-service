---
name: tab-state
description: "Apply when adding or changing a PatternFly Tabs group: its active tab is kept with usePersistentTab (url, session, local, state) from a module-scope defineTabState, never a bare useState, and nested groups are separated by the screen's scopes."
root: false
targets: ["claudecode", "cursor"]
globs:
  [
    "ui/client/src/app/pages/**",
    "ui/client/src/app/components/**",
    "ui/client/src/routes/**",
  ]
---

# Tab state (active tab)

[ADR 0008](../../docs/adr/0008-view-state-persistence.md) decides where a tab group's active tab
is kept. It shares the mechanism with lists ([list-state](list-state.md)): `usePersistentTab`
(`@app/hooks/usePersistentTab`) is built on `usePersistentState`, with tab-specific definitions.

```ts
// company-detail/companyDetailState.ts
export const COMPANY_DETAIL_TABS = defineTabState({
  param: "pestana",
  tabs: ["resumen", "configuracion", "certificado", "series", "credenciales"],
  defaultValue: "resumen",
});

// component
const { tab, setTab, selectTab } = usePersistentTab({
  ...COMPANY_DETAIL_TABS,
  storage: "url",
});
<Tabs activeKey={tab} onSelect={(_e, key) => selectTab(key)} … />
```

- Every `Tabs` group keeps its active tab with `usePersistentTab`, never a bare `useState`.
  A list filter shown as tabs (the catalog kind in `CatalogList`) is list state, not a tab group.
- `storage`: `"url"` for a page's tabs and the tabs nested in them, `"state"` for tabs in a
  modal, `"local"` for a tab group that is a preference.
- `setTab("series")` is type-checked against `tabs`; `onSelect` uses `selectTab`, which takes
  PatternFly's `string | number` key and ignores keys the group doesn't have, so no cast.
- Keys known only at runtime omit `tabs` and pass the rendered keys as `available`; so does a
  group with a tab shown conditionally (Acceso only for users who may manage roles). A stored key
  that isn't available opens the first available tab.
- The param is a short Spanish word (`pestana`). A second group on the same screen uses its own
  `param` (`seccion`); a nested group under a scope gets the scope's prefix (`envios.pestana`).
- Switching tabs replaces the address (no Back step) and the default tab stays out of it; the
  hook does both.
- Routes don't declare tab params: `defineTabState`'s schema is keyed by a runtime `param`, which
  would widen the router's search types. The hook reads and validates the param itself.

## Checklist

Pass/fail rubric for `/eval`. Check changed files that render `Tabs`.

- [ ] The active tab comes from `usePersistentTab` with a module-scope `defineTabState`, not a
      bare `useState`.
- [ ] `storage` is `"url"` for page and nested tabs, `"state"` in modals, `"local"` only for a
      preference.
- [ ] `onSelect` calls `selectTab`; programmatic switches call `setTab` with a declared key.
- [ ] Runtime or conditional tabs pass `available`; a second group on one screen has its own
      `param` or scope.
- [ ] No route passes a tab definition to `listSearch` / `validateSearch`.
