---
name: identity-and-permissions
description: Identities live only in Keycloak (OIDC, one realm); searchpe's basic-auth user management is dropped; xhandler's roles and groups are managed in the UI (ADR 0017); actions the user can't run are disabled with a tooltip, from searchpe's whoami permissions and xhandler's permissions per domain and global.
status: Accepted (superseded in part by 0018)
---

# 0004. Keycloak owns users; actions the user can't run are disabled

## Context

Both backends trust one Keycloak realm. searchpe's old UI also managed its own basic-auth users
(a Users page: create, edit, delete, passwords) and a profile form that renamed them; with OIDC
those users and forms have no meaning. Permissions differ per backend: searchpe grants `search`,
`version:write` and `admin:app` (realm roles, reported by `whoami`); xhandler follows pulpcore's
RBAC: roles (sets of `xhandler.*` permissions) are assigned to users and groups, on one domain or
globally, and each domain answers the caller's permissions there (DESIGN.md §6).

## Rules

- [ ] Login and logout are Keycloak's (OIDC authorization code with PKCE); the UI has no login
      form and stores no password.
- [ ] Identities are never created, edited or deleted in the UI: searchpe's Users page is gone,
      and name, email, password and two-factor settings change in Keycloak's account console,
      linked from **Mi perfil**. xhandler's users appear at their first sign-in; the UI only
      activates them, groups them and gives them roles (**Administración**, ADR 0017).
- [ ] **Mi perfil** shows who the user is, their searchpe permissions and their domains.
- [ ] An xhandler action is gated by the permission its endpoint's access policy requires
      (pulpcore's RBAC): domain actions by the caller's permissions in the domain
      (`GET /domains/{name}/my_permissions`: global, on the domain's objects and on the Domain
      itself), platform actions by the global ones of `GET /me`; users, roles and role assignments
      by being the superuser (`is_platform_admin`, who may do anything). The UI never infers access
      from a role's name.
- [ ] Buttons and menu actions the user can't run stay visible, disabled, with the tooltip
      "No tienes permiso para …" naming the action (for searchpe, the permission they need).
      Small inline controls may be omitted instead.
- [ ] Until permissions load, or when they can't be read, nothing is disabled; the server still
      enforces every call. A searchpe running with authorization off allows everything.
- [ ] A page the user may not use at all shows an unauthorized state in place of its content.
- [ ] An expired session renews silently (one renewal shared by concurrent requests). If it
      can't, xhandler pages send the user to log in again, back to the same page; searchpe's
      section shows as unavailable and the rest of the app goes on. The UI never signs the user
      out on its own.
- [ ] Logging out lands on the public **Sesión cerrada** page (`/sesion-cerrada`), which never
      starts a login by itself.

## Consequences

- Fewer screens, one source of truth for identity; deployments that used searchpe's basic auth
  must move their users to Keycloak before adopting this UI.
- The UI never decides access on its own: a wrong gate shows a button that the server refuses,
  never data the user shouldn't see.
