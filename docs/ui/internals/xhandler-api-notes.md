# xhandler-service API notes

Behaviour of the xhandler API that shaped the code. The contract is `docs/DESIGN.md`
§12; the conventions are in the root `AGENTS.md`.

- **Base path** `/api/v1`; the UI calls it as `/api/xhandler/v1`.
- **JSON is snake_case** everywhere, including bodies the UI sends. The spec documents the
  snake_case names, so the generated types match the wire ([api-clients.md](api-clients.md)).
- **Errors** are `{ kind, message, detail }` (the spec's `ApiError`), `message` in Spanish
  ([ADR 0006](../../adr/0006-api-error-display.md)).
- **Domains.** Every domain route is `/domains/{domain}/…`, where `{domain}` is the domain's
  unique, case-sensitive name (`^[-a-zA-Z0-9_]+$`, up to 50 characters); a foreign and an
  unknown domain are both `404`. `GET /domains` lists the user's memberships (name, description,
  `role`: `owner > admin > operator > viewer`), which the UI uses to gate
  actions (`useDomainRole`, mirroring `Role#allows`). `POST /domains` answers `409 name_taken`
  for a used name and `422 invalid_request` for an invalid one; `PUT /domains/{domain}` renames
  the domain (same errors), and the old name stops resolving at once.
- **Pages** answer `{ items, limit, offset }` with no total; `limit`/`offset` are query params.
- **Jobs** (`/domains/{d}/jobs`) are Pulp-like: `state` in `waiting | running | completed |
failed | canceling | canceled`, filter by `state` and `name`; cancel is
  `POST /jobs/{id}/cancel` (operator), answering the job.
- **Status** `GET /api/v1/status` is public: versions (service, engine, xhandler-rust),
  workers, queues, component health and `sunat` (per environment, `available` plus each SUNAT
  service's breaker state and pause).
- **Creates take an `Idempotency-Key`** (documents, drafts, companies, series, members,
  webhooks…): a retry with the same key and body gets the stored `201`; a different body is
  `422 idempotency_key_reused`, one still running `409`. A replayed webhook create has
  `secret: null` (the secret is shown once).
- **Members** (admin): `PUT …/members/{id}` changes the role (never to owner), `DELETE` removes
  one; only an owner touches an owner (`403 owner_required`) and the last owner stays
  (`409 last_owner`).
- **Series**: `PUT …/series/{id}` moves `next_number` forward only (`409 series_number_used`)
  and sets `active`; a deactivated series refuses emits.
- **Documents** filter by buyer: `customer_numero` (exact) and `customer_nombre` (prefix,
  case-insensitive).
- **Public endpoints** (`/api/v1/public/*`) need no token; the UI calls them without one.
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
