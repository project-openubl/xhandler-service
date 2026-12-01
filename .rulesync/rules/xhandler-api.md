---
name: xhandler-api
description: "Apply when code calls or interprets the xhandler-service API: read the operation in client/openapi/xhandler.json, use snake_case JSON, domain-scoped paths with the hook-injected domain, its pulpcore (DRF) error bodies, pulpcore tasks, permission gates (the endpoint's xhandler.* permission, per domain or global), and only public endpoints from public pages."
root: false
targets: ["claudecode", "cursor"]
globs:
  [
    "ui/client/src/app/queries/xhandler/**",
    "ui/client/src/app/pages/platform/**",
    "ui/client/src/app/hooks/**",
    "ui/client/src/app/pages/xhandler/**",
    "ui/client/src/app/pages/admin/**",
    "ui/client/src/app/pages/public/**",
    "ui/client/config/**",
  ]
---

# xhandler-service API usage

Before wiring an endpoint, read its operation in `client/openapi/xhandler.json` (or the
generated client `@app/client/xhandler`): params, body and declared responses. The service's
design is `docs/DESIGN.md` §12; behaviour notes are in
`docs/ui/internals/xhandler-api-notes.md`.

## Shape

- Paths are pulpcore's: `/xhandler/{domain}/api/v1/…` (the generated client strips `/xhandler`; its
  base URL is `/api/xhandler`), called through the generated client; never a hand-built URL.
  Global resources (domains, users, groups, roles, permissions, `me`) also take a `domain`: pass
  `DEFAULT_DOMAIN`, as pulp-ui-2 does. A domain itself is addressed by pk (`domainPk(domain)`, from
  its `xh_href`), as pulpcore's DomainViewSet; migrate is sent on the domain's own prefix. With
  domains disabled the axios interceptor drops the domain segment (pulp's `find_api_root`): never
  build paths around it.
- JSON is **snake_case** in both directions. The spec documents the snake_case names, so the
  generated types match the wire; don't convert names by hand.
- Domain data lives under `/{domain}/api/v1/…`, where `{domain}` is the domain's unique name
  (never its id): the name comes from the URL through `useSelectedDomain()`
  ([queries](queries.md)). A `404` there can mean a foreign domain: show it as "no existe",
  never as "forbidden" ([ADR 0002](../../../docs/adr/0002-navigation-domain-company.md)).
- Pages are pulpcore's: `{ count, next, previous, results }` ([list-reads](list-reads.md)); a query
  parameter a list doesn't declare is a 400 `{"errors": ["Invalid Filter: 'x'"]}`.
- Only the documented filters exist (`state`, `name`, `reserved_resources` for tasks; `status`, `serie`, … for
  documents); don't filter client-side what the API can't.

## Errors

- Error bodies are pulpcore's (DRF): `{ detail }`, or a 400 with messages per field and
  `non_field_errors` (the generated `ApiError`). Turn them into UI text with
  `getMutationErrorMessage({ error, fallback })`; never parse `error.response.data` ad hoc.
- Put a field's messages on its form field with `getApiFieldErrors(error)` (a taken name is
  `{ name: [...] }`). There is no error code: tell refusals apart by status, field or by reading
  the resource again, never by the Spanish message.

## Writes and tasks

- Type a write by the responses its operation declares: `201` emit, `202` `{task}` (pulp's
  OperationPostponedResponse) for long
  operations, `409` guard violations, `400` invalid input and documents (DESIGN.md §12).
- Creates send an `Idempotency-Key` header (a fresh UUID per user intent, reused on retry of
  the same submission).
- Tasks are pulpcore's ([ADR 0007](../../../docs/adr/0007-task-reporting.md)): report a `202` with
  `useTaskReporter` (one toast linking to the task); terminal states via `isTerminalTaskState`
  (`skipped`, `completed`, `failed`, `canceled`; `canceling` still runs); cancel is
  `PATCH …/tasks/{id}/ {state: canceled}`, offered only while `isTaskCancelable`; a task is read
  by its href (`useTaskByHrefQuery`, `waitForTask`). Show a failed task's `error.description` as
  returned.

## Permissions

xhandler follows pulpcore's RBAC ([ADR 0017](../../../docs/adr/0017-users-groups-roles.md)):
roles are sets of `xhandler.*` permissions assigned to users and groups globally, on a domain (its
objects) or on one object, and each endpoint's access policy decides.

- Gate a domain action with the permission its endpoint's access policy requires (the
  condition in `DefaultAccessPolicies`, or the operation's summary):
  `useDomainPermissions().can("xhandler.emit_document")` / `disabledProps(…)`, read from
  `GET /domains/{pk}/my_permissions`. A list spanning domains gates each row with that domain's
  `my_permissions`. Never infer access from a role's name.
- Gate a platform action with `useGlobalPermissions()` (`GET /me`: the global permissions, and
  `is_platform_admin`, the superuser, who may do anything). Users, roles and role assignments are
  superuser-only (`SUPERUSER_ONLY`); their pages sit behind `IamGate`. Codenames and their tooltip
  wording live in `utils/permissions.ts`.
- A page whose list needs a permission the user lacks shows the unauthorized state instead of
  calling it.
- Batches (several roles, several groups) are one call per item through `settleBatch`, toasted
  with `notifyBatchResult` (what passed, what failed and why).

## Platform console (superuser endpoints)

- There is no admin API: the platform's operations are ordinary endpoints of the main client,
  superuser-only by pulpcore's fallback policy
  ([ADR 0012](../../../docs/adr/0012-platform-console-admin-api.md)). Platform-wide ones are called
  under `DEFAULT_DOMAIN` (`sunat-endpoints`, `pse-platform`, `sire-calendar`, `keys/rotate`,
  `migrations`, `repair/…`, from `queries/xhandler/platform*.ts` and `sireCalendar.ts`); actions
  on one domain's data take that domain explicitly (`platformDomains.ts`), since `pages/platform/`
  has no domain in its route.
- Only `platform-admin` (the superuser) may call them: show the Plataforma section and its pages
  through `usePlatformRoles().has("platform-admin")` (display only; the server decides and audits).
- Wide or destructive actions confirm, naming what they affect; one-time passwords are shown
  once with a copy button; secrets sent to it are never shown back.

## Public endpoints

- Public pages call only `/xhandler/api/v1/public/*` and `/xhandler/api/v1/status`, through
  `xhandlerPublicClient` (no token) ([ADR 0003](../../../docs/adr/0003-public-and-authenticated-routes.md)).
- A capability token is a credential: never log it or put it in a toast.

## Checklist

Pass/fail rubric for `/eval`. Check changed xhandler queries, hooks and pages.

- [ ] Calls go through `@app/client/xhandler` with snake_case types; no hand-built URLs.
- [ ] Domain-scoped calls take the domain from `useSelectedDomain()`; domain 404s read as
      "no existe".
- [ ] Errors become text via `getMutationErrorMessage`; field errors go to their fields via
      `getApiFieldErrors`; logic never branches on a message.
- [ ] Writes are typed from their declared statuses; creates send an `Idempotency-Key`.
- [ ] Task state uses `isTerminalTaskState` / `isTaskCancelable`; cancel is the `PATCH` with
      `{state: canceled}`; a `202` is reported with `useTaskReporter`.
- [ ] Actions are gated with `useDomainPermissions` / `useGlobalPermissions` at the permission the
      endpoint requires; no role names in gates.
- [ ] Public pages use `xhandlerPublicClient` and public endpoints only.
- [ ] Platform (superuser) calls go through `@app/client/xhandler` from `queries/xhandler/`;
      platform pages show the unauthorized state without `platform-admin`.
