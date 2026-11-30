# E2E scenarios

High-level use cases the e2e suite must cover (imported from pulp-ui-2). **These files are the
source of truth**: the Playwright code under `e2e/tests/` is derived from them and may be
rewritten at any time; a scenario changes here first. Not every surface has a scenario file
yet: specs without one (most of `tests/`) keep their own titles and aren't linked.

## Test layering

Each scenario is covered by exactly one layer ([e2e rule](../../../.rulesync/rules/e2e.md)).
These files describe the e2e layer. In it the scenario's ID is a Playwright **tag**
(`@USR-LIST-01`) on the test, and the scenario's text is generated as a JSDoc block above it;
`npm run spec:links -w e2e` (from `ui/`) enforces that every `### ID` here has a tagged test and
vice versa, and `npm run spec:links:fix -w e2e` regenerates the blocks and titles.

- **Component (Vitest)** — `client/src/app/**/*.test.tsx`: client-only behaviour with the data
  hooks mocked: form validation, modal defaults, permission-gated disabling and tooltips, the
  permission picker, the principal lookup states.
- **E2E (this spec, Playwright `chromium`)** — only what needs the **real UI against the real
  backends**: create/edit/delete round-trips, one server error per form, permission effects,
  navigation and full workflows. Role **enforcement** belongs to the backend's own tests.

Cover the **main** cases, not every permutation.

| File                                 | Prefix | Covers                                                  |
| ------------------------------------ | ------ | ------------------------------------------------------- |
| [users.md](users.md)                 | `USR`  | Users list, activation, detail, Roles tab, Administración |
| [groups.md](groups.md)               | `GRP`  | Groups list, create/rename/delete, Users and Roles tabs |
| [roles.md](roles.md)                 | `ROL`  | Roles list, locked roles, create/edit/delete            |
| [domain-access.md](domain-access.md) | `ACC`  | A domain's Acceso page: roles held, assign, remove      |

## Writing a scenario

```markdown
### USR-LIST-01 List and filter

Summary: The Users list shows each user and filters them by username in the address.

When I open "Usuarios" from the "Administración" navigation
Then …
```

- **ID**: `<AREA>-<SECTION>-<NN>`, unique across all files, never renumbered or reused; a
  retired scenario is deleted, not recycled.
- **Summary** (required): one sentence, directly under the heading, saying what the scenario
  proves. It becomes the e2e **test title** (for a scenario realized by a single test). The
  heading stays a short label.
- **Language**: scenarios are written in English; quote the UI's Spanish labels, titles, toasts
  and messages exactly. No selectors, component names, endpoints or code.
- **Markers** (one line under the heading, only when they apply):
  - `Auth: second-user` — logs another dev-realm user in, in a context of its own.
  - `Seed: <what>` — needs data created first (the domain `auth.setup.ts` prepares, a group).
- **Data**: the stack outlives the run: names are random, nothing depends on fixed ids.

## Terms

- **Admin**: the e2e login user (`olga`, a platform admin in the dev realm).
- **Toast**: the alert at the top right; _success_ (green) or _danger_ (red).
- **In-form error**: the alert at the top of a modal form, or a field's error.
