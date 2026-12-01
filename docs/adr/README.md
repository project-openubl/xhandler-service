# Architecture decision records

Each record is one UI design decision: the problem, the rules the UI follows, and what follows
from them. Records describe the product, never the code.

**For AI agents:** before changing a screen or a flow, pick the records that apply from their
`description` (`grep -H '^description:' docs/adr/0*.md`) and follow their `## Rules`. The
rules are a pass/fail checklist for how the running UI behaves. Where a rule maps to code, a
self-contained code rule in [.rulesync/rules/](../../.rulesync/rules/) restates it for the code.

To change a decision, add a new record with the next number, set the old one's `status` to
`Superseded by NNNN` (or `Accepted (superseded in part by NNNN)` when only some rules change; the
newer record wins where they disagree), and update the code rules that cover the changed
behaviour. [0018](0018-pulpcore-reference-design.md) makes pulpcore and pulp-ui-2 the reference
design for everything they cover.

The UI follows [pulp-ui-2](https://github.com/pulp/pulp-ui-2)'s design (xhandler
`docs/DESIGN.md` §18). Its plugin ADRs (0001, 0010) have no counterpart here: xhandler has one
API and no plugins, so "plugins as data" is dropped until document types need it (U2, manual
issuing); its task ADRs become [0007](0007-task-reporting.md).

| #                                                 | Decision                                                            |
| ------------------------------------------------- | ------------------------------------------------------------------- |
| [0001](0001-one-shell-two-backends.md)            | One shell for two backends, each gated by its status                |
| [0002](0002-navigation-domain-company.md)         | Navigation follows domain → company; the URL carries them           |
| [0003](0003-public-and-authenticated-routes.md)   | Public routes never need a session; the rest always do              |
| [0004](0004-identity-and-permissions.md)          | Keycloak owns users; actions the user can't run are disabled        |
| [0005](0005-spanish-ui.md)                        | The UI is in Spanish (es-PE), with no i18n library                  |
| [0006](0006-api-error-display.md)                 | How API errors are shown (pulpcore's DRF error bodies)              |
| [0007](0007-task-reporting.md)                    | How xhandler tasks are reported, as Pulp's                          |
| [0008](0008-view-state-persistence.md)            | Where a screen's view state (lists) is kept                         |
| [0009](0009-manual-issuing-drafts.md)             | Manual issuing goes through drafts without a number                 |
| [0010](0010-public-lookup-captcha.md)             | The OSE validity page verifies with the provider's CAPTCHA widget   |
| [0011](0011-self-service-domains.md)              | Domains like Pulp's: creating, listing, editing, migrating, deleting |
| [0012](0012-platform-console-admin-api.md)        | The platform console uses ordinary, superuser-only endpoints        |
| [0013](0013-support-sessions.md)                  | Support sessions: operators ask, domains approve                    |
| [0014](0014-pse-first-no-ose.md)                  | PSE first: no OSE role and no OSE route until PSE is complete       |
| [0015](0015-no-support-sessions.md)               | No support sessions: operators work through superuser endpoints     |
| [0016](0016-scope-see-del-pse.md)                 | Scope: SEE-Del Contribuyente and PSE only                           |
| [0017](0017-users-groups-roles.md)                | Users, groups and roles as in Pulp                                  |
| [0018](0018-pulpcore-reference-design.md)         | pulpcore and pulp-ui-2 are the reference design                     |

## Template

```markdown
---
name: kebab-case-slug
description: One line an agent can match a change against.
status: Accepted
---

# NNNN. Title

## Context

What problem or constraint forces a decision.

## Rules

- [ ] Observable behaviour the UI must have. No code, file or component names.

## Consequences

What follows, good and bad.
```
