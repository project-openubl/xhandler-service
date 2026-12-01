# AGENTS.md

Guide for AI coding agents (and humans) in this monorepo: the xhandler services for SUNAT (Peru)
electronic documents, built, tested and deployed together. This is the only agent guide.

**Scope: SUNAT SEE-Del Contribuyente and PSE only** ([ADR 0016](docs/adr/0016-scope-see-del-pse.md)),
plus the platform admin side that runs them. OSE, billing and plans, data-subject requests, support
sessions and an audit table, API or page are out of scope: don't add them back without an ADR.

**pulpcore is the reference design** ([ADR 0018](docs/adr/0018-pulpcore-reference-design.md)):
before designing anything pulpcore or pulp-ui-2 also has (domains, URLs, lists, errors, tasks, RBAC,
their screens), read their code (`pulp/pulpcore`, `pulp/pulp-ui-2`) and copy its semantics; only the
divergences listed in that ADR are accepted.

**Behavior is defined in [docs/DESIGN.md](docs/DESIGN.md)** (UI: the ADRs in
[docs/adr/](docs/adr/)). Read the relevant section before changing behavior; a behavior
change updates DESIGN.md or an ADR in the same commit. How to run the stack locally:
[CONTRIBUTING.md](CONTRIBUTING.md).

## Where guidance lives

| Layer                                    | Answers                                       | Use it                                                                                    |
| ---------------------------------------- | --------------------------------------------- | ----------------------------------------------------------------------------------------- |
| [docs/DESIGN.md](docs/DESIGN.md)         | **What** the services do and why              | Before changing backend behavior, read its section                                        |
| [docs/adr/](docs/adr/)                   | **What** the UI does and why (code-free)      | Before changing a screen or flow, match ADRs by `description` and follow their `## Rules` |
| [.rulesync/](.rulesync/)                 | **How** UI code is written: rules and skills  | Loaded automatically by your tool; check each matching rule's `## Checklist` (`/eval`)    |
| [docs/ui/internals/](docs/ui/internals/) | How the UI code works (data flow, API quirks) | Orientation; it explains, it doesn't set rules                                            |

A design change needs a new or superseding ADR (or a DESIGN.md update), and the rules that cover
it updated in the same change. `/eval` (`.claude/commands/eval.md`) checks changed files against
every rule whose `globs` match.

## Layout

```
xhandler/   multi-tenant document service (tenants are domains)
  src/        Quarkus app (Java 25, pom.xml beside it): everything but the SUNAT documents
  engine/     Rust sidecar on xhandler-rust: build, sign, send; also the SUNAT fake
  sdk/        clients generated from the OpenAPI document
  deploy/     Kustomize base: one pod = app + engine
searchpe/   RUC lookup over SUNAT's padrón reducido (Quarkus)
ui/         the one UI of both services (React 19, PatternFly 6, pulp-ui-2 blueprint)
operator/   Kubernetes operator (Go, OLM): XHandler and Searchpe kinds
docs/       DESIGN.md, adr/ (repo-wide decisions), research, runbooks, quickstarts, ui/
hack/       dev and CI tooling only
  compose.yaml       PostgreSQL, Keycloak :8180, Grafana :3001, SUNAT fake
  postgres/          database roles of each service
  keycloak/          the shared dev realm (never for a real environment)
  ui-e2e-stack.sh    every service, for the UI's Playwright suite
  xhandler-e2e.sh    full flow against SUNAT beta
  load/              k6 load tests
  minikube/          manifests of the CI minikube e2e
.rulesync/  agent rules and skills (source); generates .claude/, .cursor/, .mcp.json
.agents/    third-party and hand-written skills, linked from .claude/skills/ (skills-lock.json)
.claude/    generated rules and skills, plus commands/eval.md and settings.json (tracked)
```

## Commands

```bash
# xhandler
(cd xhandler && ../mvnw quarkus:dev)                 # :8080; Dev Services: PostgreSQL, Keycloak :8180, Mailpit
(cd xhandler && ../mvnw verify)                      # tests (need Docker or Podman)
(cd xhandler/engine && cargo run)                    # engine :8090
(cd xhandler/engine && cargo run --bin sunat-fake)   # SUNAT fake :8099
(cd xhandler/engine && cargo fmt --check && cargo clippy --all-targets -- -D warnings && cargo test)
hack/xhandler-e2e.sh                                 # full flow against SUNAT beta

# searchpe
(cd searchpe && ../mvnw quarkus:dev)                 # :8081, joins xhandler's Keycloak
(cd searchpe && ../mvnw verify)                      # tests (need Docker or Podman)

# operator
(cd operator && make lint verify-generated test bundle bundle-validate)

# ui (build before lint)
(cd ui && npm ci && npm run build && npm run lint && npm run format && npm test)
hack/ui-e2e-stack.sh build && hack/ui-e2e-stack.sh up && (cd ui && npm run test:e2e)
```

Toolchains: Java 25, Rust pinned in `xhandler/engine/rust-toolchain.toml` (needs `libxml2-dev`,
`libclang-dev`, `pkg-config`), Node 22, Go. searchpe runs on 8081 (dev mode and `ui-e2e-stack.sh`);
in dev mode both apps share one Keycloak from Dev Services (CONTRIBUTING.md).

## Conventions (all services)

- **Language**: user-facing text (UI, API errors, emails, PDFs) is Spanish; code, logs and
  comments English. SUNAT and domain concepts keep their Spanish names (`Detalle`,
  `tipoComprobante`); infrastructure is English (`Job`, `…Manager`, `…Provider`).
- **Acronyms are words**: `Ruc`, `Sunat`, `Cdr`, `Igv`, `Xml`.
- **SUNAT**: tests and scripts use beta or the fake, never production.
- **Services share nothing but their APIs**: each keeps its database, migrations and conventions.
- **Migrations**: never edit an applied one, add a new one. "Applied" includes your local test
  database (Dev Services reuse it). xhandler's migrations were squashed into `V1__baseline.sql`
  before the first deployment; a database migrated before that is reset (CONTRIBUTING.md).
- **Commits**: Conventional Commits, scoped when useful (`feat(ui):`, `fix(operator):`, `ci:`).
- Java in `searchpe/` carries the `tools/copyright.txt` header (`mvn license:format`).

## xhandler

Code in `xhandler/src` lives under `io.github.projectopenubl.xhandler`, layered as DESIGN.md §4:
`resources/` (JAX-RS) → `managers/` (business logic) → `models/` (`*Model`, `*Provider`) →
`models/jpa/` (`Jpa*Provider`, entities, repositories). API types are
`representations/idm/*Representation` records.

- All SQL goes into a `Jpa*Provider` (`@Transactional(MANDATORY)`), never into resources,
  managers or jobs. Providers return models, `Optional`s or records and never throw `ApiException`.
- Representations keep a stable `@Schema(name)`: the SDKs and the UI are generated from the OpenAPI.
  They carry pulpcore's identity fields with the `xh_` prefix: `xh_href` (build it through
  `resources/ApiPaths`, never by hand), `prn` (`utils/Prn`), `xh_created`, `xh_last_updated`.
- URLs are pulpcore's: `{API_ROOT}{domain}/api/v1/…` (`/xhandler/`); objects by pk; lists are
  `PageRepresentation` (`{count, next, previous, results}`) with pulp's base filters through a
  `FilterSet` (`models/jpa/filters/`: own fields, `xh_id__in`, `prn__in`, `q`, `ordering`); an
  undeclared query parameter is a 400.
- Background work is pulpcore's tasks: dispatch with exclusive/shared resources (PRNs); async
  endpoints answer `202 {"task": href}`.
- API errors are pulpcore's (DRF): a validation error is a 400 with Spanish messages per field
  (`{"name": ["…"]}`, `non_field_errors`), the rest `{"detail": "…"}`; no 422, no error code on the
  wire (`ApiException` names the case for code and logs). Internals are logged, not returned.
  JSON is snake_case.
- Java: Google Java Style, records for data between components, stateless CDI beans; entities
  and sessions never cross threads. Concurrency rules (§10.8) apply to jobs, documents, numbering.
- **Domains (§6)**, the tenants, as in pulpcore: paths name them (`/xhandler/{domain}/api/v1/…`,
  a slug that can be renamed); everything below the resource works on the `uuid`. Every
  `@Transactional` method on domain data enters the domain first (`access.idOf(domain)`, then
  `access.enter(domainId)`), which sets PostgreSQL row-level security (defense in depth under
  pulp's scoping); the app runs as `xhandler_app`, never as owner or superuser. Cross-domain
  lookups are `SECURITY DEFINER` functions in migrations. Unknown domains are 404.
- **RBAC** is pulpcore's: each resource class has a default access policy
  (`security/policy/DefaultAccessPolicies`: statements with pulp's conditions, creation hooks,
  queryset scoping), synced to the `access_policy` table at startup; roles are assigned globally,
  on a domain or on one object; locked roles per model (`<model>_creator/owner/viewer`,
  `security/LockedRole`) hold only their model's permissions (`security/Permission` is the
  catalog); Keycloak's `platform-admin` is the superuser.
- **Secrets**: private keys only through `KeyVault`, secrets only through
  `CredentialManager`/`SecretBox`; never log or return them; reads are audited (`AuditManager`:
  log lines on `xhandler.audit`, no table).
- **Engine**: stateless. Errors are `{ kind, message }`
  (`invalid_document | invalid_certificate | wrong_password | invalid_request` → 422,
  `other` → 500). Send outcome `unknown` means SUNAT
  may have the document (ask before resending); `not_delivered` means it never arrived. The
  app → engine timeout is longer than engine → SUNAT.
- **Tests** use real Keycloak tokens (`Api.as("alice")`) and must pass against a database that
  outlives the run (random RUCs, no fixed ids).

## ui

Run commands from `ui/`. Four npm workspaces: `common/`, `client/` (Vite SPA, `@app` →
`client/src/app/`), `server/` (Express: proxies, env injection) and `e2e/` (Playwright, specs
mirror `client/src/app/pages/`). The browser calls `/api/xhandler/*` and `/api/searchpe/*` on its
own origin; searchpe is optional (no `SEARCHPE_API_URL`, no section).

- Coding rules and skills live in `.rulesync/` at the repository root; `npm run rules` (from
  `ui/`) generates the root `.claude/`, `.cursor/` and `.mcp.json`. Never edit the generated copies. Check a change against the `## Checklist` of
  every rule matching the changed files.
- Never edit generated code: `client/src/app/client/`, `routeTree.gen.ts`. Regenerate the API
  clients with `npm run openapi:refresh` after an xhandler or searchpe API change.
- Iterate with `npm run lint:fast` / `format:fast`; finish with
  `npm run format:fix && npm run lint && npm run format` (ESLint, tsc and Prettier are the gate).
- Text is Spanish (es-PE), hard-coded, no i18n. API errors show "No se pudo …" plus the server's
  `message` and `detail`. Public routes never ask for a login.
- More: [docs/ui/](docs/ui/README.md) (internals, scripts, tech stack, environment variables).

## CI and releases

Every workflow runs on each push and PR and must stay green on `main`. `snapshots.yml` publishes
`:nightly` images to `ghcr.io/project-openubl/xhandler-service/`. Releases run only through
release-tools' `release-xhandler-service` workflow, which triggers `release.yml`.
