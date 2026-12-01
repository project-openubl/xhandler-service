---
name: pulpcore-reference-design
description: pulpcore (backend) and pulp-ui-2 (UI) are the reference design; domains, URLs, lists, errors, tasks, RBAC and their screens copy them, and only the divergences listed here are accepted.
status: Accepted
---

# 0018. pulpcore is the reference design

## Context

xhandler-service started with its own conventions for tenancy, URLs, errors, background work and
permissions. Each of them already had a mature answer in pulpcore, which the project had been
borrowing piecemeal (domains, roles, the job model), and the UI already followed pulp-ui-2. Two
designs side by side made every feature a translation exercise. The service is being rebuilt
top-down from its biggest mental model, the domain, on pulpcore's design and definitions; the
rest of the app follows the same way.

The reference code is pulpcore (`pulpcore/app`: `models/domain.py`, `viewsets/base.py`,
`viewsets/domain.py`, `serializers/domain.py`, `tasking/`, `models/task.py`, `role_util.py`,
`backends.py`, `access_policy.py`, `global_access_conditions.py`, `filters.py`) and pulp-ui-2
(`pages/system-management/domains/`, tasks, administration).

## Rules

- [ ] A change that has a pulpcore or pulp-ui-2 counterpart copies its semantics; read the
      counterpart first. Names get this project's prefix (`xh_` for `pulp_`, `xhandler.` for
      `core.`) and its language (Spanish texts), nothing else.
- [ ] URLs are pulpcore's: `{API_ROOT}{domain}/api/v1/…` (API_ROOT `/xhandler/`), and
      `{API_ROOT}api/v1/…` with domains disabled; objects are addressed by pk; status and public
      endpoints live without a domain.
- [ ] Lists are pulpcore's: `{count, next, previous, results}` with `limit`/`offset`; pulp's base
      filters (`xh_id__in`, `prn__in`, `xh_href__in`, `q`, `ordering` with a stable tiebreak,
      `fields`/`exclude_fields`); an undeclared query parameter is a 400.
- [ ] Representations carry pulpcore's identity fields: `xh_href` (relative, with its domain),
      `prn` (`prn:xhandler.<model>:<uuid>`), `xh_created`, `xh_last_updated`, `xh_labels`.
- [ ] Errors are pulpcore's (DRF): 400 with messages per field or `non_field_errors` for
      validation, `{detail}` otherwise; tasks fail with `{description, traceback, error_code}`
      (`XHnnnn`).
- [ ] Background work is pulpcore's tasks: `202 {task}`, shared and exclusive reservations with
      the implicit shared lock on the domain, cancel by `PATCH {state: canceled}`.
- [ ] Permissions are pulpcore's RBAC: global, domain-level and object-level role assignments,
      access policies with conditions, creation hooks and queryset scoping, locked roles per model
      (`<model>_creator/owner/viewer`), and a superuser who bypasses them.
- [ ] Screens that pulp-ui-2 has (domains, tasks, users, groups, roles) follow pulp-ui-2.
- [ ] Only the divergences below are accepted; a new one needs this record updated.

## Accepted divergences

- **No content guards or distributions**: `hide_guarded_distributions` and
  `default_content_guard` don't exist; exporters have no `path` (exports live in object storage).
- **Users come from Keycloak**: users are mirrored (read, deactivate), not created or deleted.
- **Superuser** is Keycloak's `platform-admin` realm role (pulp: `is_superuser`).
- **Row-level security** stays underneath pulp's application-level scoping, as defense in depth;
  it changes no observable behaviour.
- **Storage class names** are this project's (`xhandler.storage.FileSystem`, `S3`, `Azure`);
  remote storage endpoints (S3, Azure) pass the egress checks (DESIGN.md §16); the Azure
  connection string is write-only because it contains the account key.
- **Unknown body fields** are refused per endpoint, not globally (engine replies and task
  arguments must stay open).
- **`/me`** and domain-level permissions in a domain's `my_permissions` exist because the UI
  gates screens with them (pulp has no `/me`, and its domain `my_permissions` isn't wired).
- **Page size** is capped at 1000 (pulp has no maximum).
- **`q` on role assignments** isn't available: a principal's assignments are filtered in memory.
- **Domain-scoped resources not yet rebuilt** (documents, drafts, receptions, reports, SIRE,
  webhooks, catalogs, notifications) keep their own fields and `id` until their own refactor;
  they already follow the URL, list, error, task and RBAC rules.

## Consequences

- One mental model for both projects: pulp's documentation and code answer most "how should this
  work" questions.
- The API broke in place (pre-1.0): clients, SDKs and the Nubefact adapter URL changed.
- It supersedes in part ADRs 0002 (navigation: domains addressed by pk, selector per pulp-ui-2),
  0004 (permissions), 0006 (error display), 0007 (task reporting), 0011 (domains), 0012 (platform
  console) and 0017 (users, groups, roles); where they disagree, this record wins.
