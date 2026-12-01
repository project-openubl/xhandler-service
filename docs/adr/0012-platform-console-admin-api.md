---
name: platform-console-admin-api
description: Platform admins (pulpcore's superuser, the realm role platform-admin) get a Plataforma section that calls ordinary endpoints of the main API, superuser-only by pulpcore's fallback access policy; there is no separate admin API or OpenAPI document; only platform-admin users see it, errors show as everywhere else, and every action is audited by the server.
status: Accepted (superseded in part by 0018)
---

# 0012. The platform console uses ordinary, superuser-only endpoints

## Context

Platform operations (PSE authorizations and the PSE pool, the SIRE calendar, sending holds per
domain and company, SUNAT endpoints, key rotation, repairs) first lived in a separate admin API
(`/api/admin/v1`) with its own OpenAPI document and generated client. xhandler now follows
pulpcore's design (docs/DESIGN.md §6): pulpcore has no admin API; a viewset that declares no
access policy is for the superuser only, and the superuser sees every domain through the ordinary
API. The realm role `platform-admin` is xhandler's superuser.

So the platform's operations are ordinary endpoints of the main API, under the default domain for
platform-wide ones (`/xhandler/default/api/v1/sunat-endpoints/`, `pse-platform/…`,
`sire-calendar`, `keys/rotate`, `migrations`, `repair/…`) and inside each domain for the rest
(documents, tasks, `sending-holds/`, `exporters/`, `orphans/cleanup/`, the domain and company
lists). One OpenAPI document and one generated client cover them.

## Rules

- [ ] A **Plataforma** section exists only for users with the `platform-admin` role: the
      navigation hides it from everyone else, and its pages show the unauthorized state when
      opened by someone without the role (ADR 0004). The rest of the app looks the same for
      platform admins.
- [ ] Its pages carry what they act on in the address (`/plataforma/dominios/<name>`), like
      domain pages (ADR 0002), and read the ordinary endpoints: the domain list (the superuser sees
      every domain), a domain's companies and sending holds. It never shows a domain's documents.
- [ ] Actions on one document or task of any domain ask for its domain and id: the endpoints are
      the domain's own (`/xhandler/<domain>/api/v1/documents/<id>/hold`), as pulpcore's hrefs carry
      the domain.
- [ ] Destructive or wide actions (holding a domain, a company or a SUNAT endpoint, key rotation,
      purging tasks) ask for confirmation naming what they affect.
- [ ] Passwords the API shows once are shown once, with a copy button and a warning that they
      can't be seen again; secrets sent to the API (SOL passwords, certificate passwords) are never
      shown back.
- [ ] Errors are shown as everywhere else: "No se pudo …" plus the server's message (ADR 0006).
- [ ] The UI decides nothing about platform access on its own: every action is checked by the
      server's access policies and audited (its audit log lines).

## Consequences

- Platform admins work in the same UI as everyone else; runbooks keep working with `curl` against
  the ordinary paths.
- No second OpenAPI document or client: a change to these endpoints is an API change like any
  other (`npm run openapi:refresh`). The SDKs now include them; they answer 403 to anyone but the
  superuser.
