---
name: list-reads
description: "Apply when a page, component or query reads a list from either backend: every read is one server page sized by the UI (table page, count, dropdown), never a hardcoded limit or a fetch-all; the few unpaged endpoints are named exceptions."
root: false
targets: ["claudecode", "cursor"]
globs:
  [
    "ui/client/src/app/queries/**",
    "ui/client/src/app/components/**",
    "ui/client/src/app/pages/**",
  ]
---

# Reading lists

Every list read is **one page** of a generic list query (`use<X>ListQuery({ params })`); the
caller passes its own filters, `limit` and `offset`. [queries](queries.md) owns the
one-query-per-endpoint rule.

## `limit` comes from the UI, never a literal

- **Paged table** — `toPageParams(pagination)` (`@app/utils/listState`): `perPage` from the
  list's pagination state ([list-state](list-state.md)), offset `(page - 1) * perPage`.
- **Count-only** — `limit: 1`, read the count (searchpe's `meta.count`, xhandler's `count`).
- **Dropdown** — `DROPDOWN_PAGE_SIZE`, `offset: 0`, with a server filter on the typed term when
  the endpoint has one.

Anything else is a violation.

## Totals

- searchpe lists answer `meta.count`: pass it as `itemCount`.
- xhandler pages are pulpcore's (`{ count, next, previous, results }`): pass `data?.count ?? 0`
  as `itemCount`; the pager uses `limit`/`offset` itself, never `next`/`previous`.

## Filters

- xhandler lists take pulpcore's base filters on top of their own: `xh_id__in`, `prn__in` where
  objects have a PRN, `q` (pulp's expressions: `NOT`, `AND`, `OR` over the list's filters),
  `ordering` (declared fields and `xh_created`, `-` for descending) and `fields` /
  `exclude_fields`. Use them instead of filtering client-side; free-text search is the list's own
  parameter (catalogs: `search`), never `q`.

## Never fetch every page

No fetch-all helper, no `useAll*` query, no client-side join/filter/sort over a whole
collection. A list the user scrolls gets a pager, a picker searches server-side.

**Named exceptions** (the API offers no paging; each is read whole and paged on screen, with a
comment at the call):

- searchpe `GET /versions` (the clean-up job keeps few versions);
- xhandler `listAdapterTokens` (a company has a few adapter tokens);
- xhandler `listCredentials` (one row per credential kind);
- xhandler `listPseAuthorizations` (a handful per company, newest first);
- xhandler `listSeries` (a company has a handful of series);
- xhandler `listDocumentEvents` (one row per status change of the document);
- xhandler `listEmailSuppressions` (one row per address that bounced or complained);
- xhandler `listDomainRoles` (one row per role held on the domain);
- xhandler `listPermissions` (the service's fixed permission catalog);
- xhandler `listSenderDomains` (a handful per domain);
- xhandler `listWebhooks` (a domain has a few subscriptions);
- xhandler `listCompanies` in the platform console (one domain's companies with their holds, read
  as one page of 100 on demand);
- xhandler `listSunatEndpoints` (one row per SUNAT environment and service);
- xhandler `listMigrations` (the database migrations, a few dozen);
- xhandler `listPseSolUsers` (the PSE pool, a handful of SOL users);
- xhandler `listPendingPseAuthorizations` (authorizations waiting for approval, a few);
- xhandler `listSireCalendar` (ten rows per period, filtered by period).

## Checklist

Pass/fail rubric for `/eval`. Check list reads in changed `queries/`, `components/` and
`pages/` files.

- [ ] List reads use the generic list query with caller-defined `params`.
- [ ] Every `limit` comes from `toPageParams`, is `1` for a count, or `DROPDOWN_PAGE_SIZE` for a
      dropdown — no other literal.
- [ ] Totals: `meta.count` for searchpe, `count` for xhandler.
- [ ] No read fetches every page, except the named unpaged endpoints, with a comment.
