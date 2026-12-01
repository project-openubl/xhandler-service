# xhandler-service API notes

Behaviour of the xhandler API that shaped the code. The contract is `docs/DESIGN.md`
§12; the conventions are in the root `AGENTS.md`.

- **Paths** are pulpcore's: `/xhandler/{domain}/api/v1/…`; the UI calls them as
  `/api/xhandler/{domain}/api/v1/…`. Global resources take `default` as the domain. With domains
  disabled (`/status` `domain_enabled: false`) the API has no domain segment, as pulp's
  `find_api_root`: an axios interceptor (`setDomainsEnabled`, `withoutDomainSegment` in
  `apiInit.ts`) strips it from every generated path.
- **JSON is snake_case** everywhere, including bodies the UI sends. The spec documents the
  snake_case names, so the generated types match the wire ([api-clients.md](api-clients.md)).
- **Errors** are pulpcore's (DRF): `{ detail }`, or a 400 with messages per field and
  `non_field_errors` (the spec's `ApiError`), in Spanish
  ([ADR 0006](../../adr/0006-api-error-display.md)).
- **Lists.** Every list takes pulp's base filters on top of its own (`xh_id__in`, `prn__in` where
  objects have a PRN, `q`, `ordering`, `fields`/`exclude_fields`); free-text search is the list's
  own parameter (catalogs: `search`), since `q` is pulp's expression filter.
- **Domains.** Every domain route is `/{domain}/api/v1/…`, where `{domain}` is the domain's
  unique, case-sensitive name (`^[-a-zA-Z0-9_]+$`, up to 50 characters); a foreign and an
  unknown domain are both `404`. The domains resource itself is pulpcore's DomainViewSet: listed
  from any prefix (the UI uses `default`) and addressed by pk (`/default/api/v1/domains/{pk}/`,
  `idOf(domain.xh_href)`). `GET /domains` pages the domains the user may view, with pulp's filters
  (`name` and its lookups, `xh_label_select`, `xh_id__in`, `xh_href__in`, `prn__in`, `q`;
  `ordering`, newest first by default) and `fields`/`exclude_fields`. A domain has no status nor
  permissions: the UI reads them from `…/domains/{pk}/my_permissions` (`useDomainPermissions`)
  and shows in-flight operations from the domain's waiting or running tasks (pulp-ui-2's
  ResourceTaskStatus). `POST /domains` needs `xhandler.add_domain`; `PUT`/`PATCH` answer `202`
  with a task, or `200` with the domain when nothing changes, and once the task runs the old name
  stops resolving. Errors are DRF 400s per field (`name`, `storage_settings`, …); unknown body
  fields are a 400. `storage_class` is `xhandler.storage.FileSystem | S3 | Azure` with pulp's
  `storage_settings` names; write-only settings never come back, only
  `storage_settings.hidden_fields` (`[{name, is_set}]`). With the same class an update merges over
  what is stored, so an edit sends only the fields the user typed (`storageBackends.ts`). Labels
  are `xh_labels`, changed through `set_label` / `unset_label`, one per label.
  `POST /{domain}/api/v1/domains/migrate` acts on the domain in the path and answers `202` with a
  task. `DELETE` always answers `202` with a task, which fails (`error_code` `XH0029`) while the
  domain has companies. `GET /{domain}/api/v1/status` is public. The generator drops a `$ref`
  field that has a `description` beside it from the writable request types: describe the
  referenced schema instead.
- **Pages** are pulpcore's `{ count, next, previous, results }` (`limit` default 100); unknown
  query parameters are a 400.
- **Tasks** (`/{d}/api/v1/tasks/`) are pulpcore's: `state` in `waiting | skipped | running |
  completed | failed | canceling | canceled`, pulp's filters (`state__in`, `name__contains`,
  `reserved_resources`, …); cancel is `PATCH /tasks/{id}/ {state: canceled}`
  (`xhandler.change_task`, 409 with the task when it already ended), delete of a finished one
  (`xhandler.delete_task`), `POST /tasks/purge/`. A write that starts work answers `202
  {"task": href}`; the href names the task's domain (domain operations run in the default
  domain), and `created_resources` names what it created. The UI reads ids from `xh_href`
  (`taskIdOf`, `extractTaskId`).
- **Status** `GET /xhandler/api/v1/status` is public: versions (service, engine, xhandler-rust),
  workers, queues, component health and `sunat` (per environment, `available` plus each SUNAT
  service's breaker state and pause).
- **Creates take an `Idempotency-Key`** (documents, drafts, companies, series, webhooks…): a retry with the same key and body gets the stored `201`; a different body is
  `422 idempotency_key_reused`, one still running `409`. A replayed webhook create has
  `secret: null` (the secret is shown once).
- **RBAC** (pulpcore's, DESIGN.md §6; [ADR 0017](../../adr/0017-users-groups-roles.md)). Roles
  are sets of permissions (`GET /permissions`: `{ codename, description, scope: domain | global }`),
  assigned to users and groups on one domain or globally. `GET /me` answers the caller's global
  permissions and `is_platform_admin` (who passes every identity and access check, but doesn't
  see domain data without an assignment): the UI gates Administración with it
  (`useGlobalPermissions`).
  - `/users` (no create or delete: users appear at their first sign-in) filter `username`
    (contains), `email`, `is_active`; `PATCH {is_active}` (`409 cannot_deactivate_self`).
    `/groups` CRUD (`409 name_taken`), `/groups/{id}/users` add `{username}` (`unknown_user`,
    `user_inactive`) / remove. Counts come on the detail only: `GET /users/{id}` has `role_count`,
    `GET /groups/{id}` `user_count` and `role_count` (assignments in any scope); lists answer
    them null. Mutations that change them invalidate the detail. A Keycloak identity deleted and
    recreated leaves its old row renamed `username~xxxxxxxx`, inactive and without email. `/roles` CRUD, filters `name`, `locked`; a locked role answers
    `403 role_locked`.
  - `/users/{id}/roles` and `/groups/{id}/roles` (pulp's UserRole/GroupRole, superuser only):
    list (filters `role` lookups, `content_object` and `domain` hrefs or `null`; a domain's href is by pk, so the UI looks a typed name up first and names listed domains through `xh_href__in`), add
    `{role, domain | content_object}` (hrefs; 400 for an unknown role or object, both at once, a
    role without permissions there, or already assigned), remove by the id in `xh_href`. Adds are
    one role per call: the UI settles a batch one by one (`settleBatch`) and toasts what passed
    and what failed (`notifyBatchResult`).
  - Domains have no role endpoints (pulpcore's DomainViewSet): `GET …/domains/{name}/my_permissions`
    answers the caller's permissions in a domain, which `useDomainPermissions` gates with.
- **Series**: `PUT …/series/{id}` moves `next_number` forward only (`409 series_number_used`)
  and sets `active`; a deactivated series refuses emits.
- **Documents** filter by buyer: `customer_numero` (exact) and `customer_nombre` (prefix,
  case-insensitive).
- **Public endpoints** (`/xhandler/api/v1/public/*`) need no token; the UI calls them without one.
- **Buyer portal.** `GET /public/documents/{token}` lists the downloadable `files` (`pdf`, `xml`,
  `cdr`) and the issuer's `libro_reclamaciones_url` when set; `…/{token}/{kind}` downloads one
  (binary: `responseType: "blob"`), and the first download marks the document delivered.
- **Drafts** (manual issuing, DESIGN.md §11.10) are domain-level (`/drafts/{id}`) but created
  under a company (`/companies/{c}/drafts`). `spec` is xbuilder JSON without `serie_numero`;
  `PUT` replaces it and takes the `version` edited (409 `draft_changed` when stale);
  `POST …/issue?version=` answers emit's `201 DocumentView`, `422` with SUNAT codes leaves the
  draft editable, `409 draft_issued` once issued.
- **Audience.** Access tokens must include `xhandler-service` in `aud`: the UI's Keycloak client
  needs an audience mapper.
