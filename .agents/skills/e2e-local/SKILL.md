---
name: e2e-local
description: Run the UI's Playwright e2e suite locally against the stack of hack/ui-e2e-stack.sh (xhandler :8080, searchpe :8081, engine :8090, SUNAT fake :8099, Keycloak :8180). Reuses a running stack and starts it only if it is down. Use when asked to run or debug e2e tests, a single spec, or "test against the local stack".
allowed-tools: Bash(curl:*) Bash(npm:*) Bash(npx:*) Bash(hack/ui-e2e-stack.sh:*)
---

# E2E against the local stack

The stack is the one CI uses (`.github/workflows/ui-e2e.yml`), described in
[`ui/e2e/README.md`](../../../ui/e2e/README.md). The default user is `olga` / `olga` (dev realm,
platform admin, every searchpe permission).

Run the stack commands from the repository root and the tests from `ui/`.

## 1. Check the stack — reuse it if it is up

```bash
curl -fsS -o /dev/null -w '%{http_code}\n' http://localhost:8080/q/health/ready
curl -fsS -o /dev/null -w '%{http_code}\n' http://localhost:8081/q/health/ready
curl -fsS -o /dev/null -w '%{http_code}\n' http://localhost:8180/realms/xhandler/.well-known/openid-configuration
```

All `200` → reuse it and go to step 3. Never stop, rebuild or `down --compose` a running stack:
the database outlives runs on purpose.

A backend running with `quarkus:dev` also answers on these ports; that is fine.

## 2. Start it only if it is down

```bash
hack/ui-e2e-stack.sh build   # only when the jars or engine binaries are missing or stale
hack/ui-e2e-stack.sh up      # waits until every service is healthy
```

`up` fails with the tail of the failing service's log (`/tmp/xhandler-ui-e2e/<service>.log`).
Show it and stop.

Without searchpe, export `E2E_SEARCHPE=false`: its specs skip.

## 3. Run the tests

```bash
cd ui
npm run test:e2e                                                   # whole suite
npm run test:e2e -- tests/xhandler/companies/company-list/company-list.spec.ts   # one spec
npm run test:e2e -- -g "crea una empresa"                          # by test title
npm run test:e2e -- --headed                                       # visible browser
npm run test:ui -w e2e                                             # Playwright UI mode
```

The full suite is long: run it in the background. Report passed / failed counts and the name
and error of each failing test.

## Gotchas

- **Dev server reuse**: Playwright reuses anything on `:3000`. Make sure it is `npm run start:dev`
  with `ui/.env` pointing at `:8080` / `:8081`; otherwise stop it and let Playwright start one.
- **Fixtures**: `auth.setup.ts` creates what the specs read (a domain, a company on the SUNAT
  fake, a document) and writes their ids to `e2e/.auth/fixtures.json`. A stale file after a
  database reset makes specs fail with 404: delete it.
- **Browser**: `npx playwright install chromium` once, or `E2E_BROWSER_CHANNEL=chrome`.
- **Results**: HTML report in `e2e/playwright-report/` (`npx playwright show-report` from
  `e2e/`), traces and screenshots in `e2e/test-results/`.
- **Afterwards**: leave the stack running.
