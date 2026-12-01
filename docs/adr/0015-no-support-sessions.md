---
name: no-support-sessions
description: Platform operators never browse a domain's data — there are no support sessions, no Acceso de soporte or Soporte pages and no support role; operators work through superuser endpoints' identifiers and states, and domains share what a case needs.
status: Accepted (superseded in part by 0018)
---

# 0015. No support sessions: operators work through the admin API

> Superseded in part by [0018](0018-pulpcore-reference-design.md): the admin API became ordinary
> superuser-only endpoints, and the superuser (`platform-admin`) bypasses RBAC as pulp's does,
> so it can read domain data; there are still no support sessions or support role.

## Context

[0013](0013-support-sessions.md) let a platform operator ask a domain for a 4-hour,
read-only, audited session, approved by its administrators. It added a realm role
(`platform-support`), a domain role (support), two pages and an approval workflow: support
tooling, not SUNAT work. The service keeps to SUNAT SEE-Del Contribuyente and PSE and its
platform admin side (ADR 0012), so support sessions are removed. It supersedes 0013.

## Rules

- [ ] No page offers to ask for or approve a support session: there is no Acceso de soporte
      in the navigation and no Soporte page in a domain.
- [ ] The locked domain roles are owner, admin, operator and viewer (ADR 0017); no screen shows
      a support role.
- [ ] Platform screens show only to users whose token carries `platform-admin` (ADR 0012).

## Consequences

- Operators can't see a domain's documents; a support case starts from what the
  domain shares (a document's serie and number, its SUNAT answer) and the admin API's
  identifiers and states.
- One role fewer to check in every domain access, and no cross-domain session lookup.
