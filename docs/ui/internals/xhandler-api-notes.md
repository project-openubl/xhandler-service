# xhandler-service API notes

Behaviour of the xhandler API that shaped the code. The contract is `docs/DESIGN.md`
§12; the conventions are in the root `AGENTS.md`.

- **Paths** are pulpcore's: `/xhandler/{domain}/api/v1/…`; the UI calls them as
  `/api/xhandler/{domain}/api/v1/…`. Global resources take `default` as the domain.
- **JSON is snake_case** everywhere, including bodies the UI sends. The spec documents the
  snake_case names, so the generated types match the wire ([api-clients.md](api-clients.md)).
- **Errors** are pulpcore's (DRF): `{ detail }`, or a 400 with messages per field and
  `non_field_errors` (the spec's `ApiError`), in Spanish
  ([ADR 0006](../../adr/0006-api-error-display.md)).
- **Domains.** Every domain route is `/{domain}/api/v1/…`, where `{domain}` is the domain's
  unique, case-sensitive name (`^[-a-zA-Z0-9_]+$`, up to 50 characters); a foreign and an
  unknown domain are both `404`. `GET /domains` pages the domains where the user holds a role, as
  pulpcore's (filters `name`, `name__icontains`, `pulp_label_select`, …; `ordering`); each domain,
  there and in `GET /domains/{domain}`, carries `permissions` (the `xhandler.*` codenames the user
  holds there), which the UI uses to gate actions (`useDomainPermissions`, from the detail).
  `POST /domains` needs `xhandler.add_domain` and answers `409 name_taken` for a used name and
  `422 invalid_request` for an invalid or reserved one (`api`, `content`); `PUT`/`PATCH
  /domains/{domain}` answer `202` with a job (same errors, synchronously), and once it runs the
  old name stops resolving (`useDomainUpdateMutation` waits for it, looking the job up under both
  names). A domain's `storage_settings` never carry its keys (only `has_credentials`): an edit
  sends the storage only when it changed, keys included, since the API replaces it. Labels change
  through `set_label` / `unset_label`, one per label; `POST …/migrate` answers `202` with a job and
  the domain reads `status: migrating` until it ends (the list polls while any domain is
  `deleting` or `migrating`). The generator drops a `$ref` field that has a `description` beside
  it from the writable request types: describe the referenced schema instead.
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
  - `/users/{id}/roles` and `/groups/{id}/roles`: list (filters `role` contains, `domain` exact
    name, empty for the global ones), add `{role, domain: name | null}` (`409 role_assigned`,
    `403 permission_escalation`, `422 unknown_role`), remove by assignment id
    (`409 last_owner`). Adds are one role per call: the UI settles a batch one by one
    (`settleBatch`) and toasts what passed and what failed (`notifyBatchResult`).
  - Per domain (`xhandler.manage_roles_domain`): `GET …/roles` (one row per role held, with its
    users and groups; unpaged), `POST …/roles/add` and `…/roles/remove` `{role, users, groups}`
    by usernames and group names, `GET …/principals?q=` (active users by username or email and groups by
    name matching **exactly**: domain admins can't browse users), `GET …/my_permissions`.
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
