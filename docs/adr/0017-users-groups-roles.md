---
name: users-groups-roles
description: xhandler's access follows pulpcore's RBAC and the UI copies pulp-ui-2's screens for it; Administración lists users (from Keycloak), groups and roles, a user's and a group's roles are assigned globally or on a domain, and each domain's Acceso page assigns its roles to users and groups named exactly; every action is gated by the permission its endpoint requires.
status: Accepted
---

# 0017. Users, groups and roles as in Pulp

## Context

xhandler first gave each person one role per domain ("Miembros": owner, admin, operator, viewer),
a model of its own. The backend now follows pulpcore's RBAC (DESIGN.md §6): a role is a set of
`xhandler.*` permissions; roles are assigned to users and groups, on one domain or globally;
xhandler ships locked roles (`xhandler.domain_owner`, `domain_admin`, `domain_operator`,
`domain_viewer`, `xhandler.iam_admin`, `iam_viewer`, and `domain_creator`, pulpcore's
`core.domain_creator`: only `xhandler.add_domain`) and lets the platform define its own.
pulp-ui-2 already solved the screens for this model, and one product line should look and work
the same. Identities still live in Keycloak (ADR 0004): users appear at their first sign-in. A
platform administrator (Keycloak realm role) holds every identity and access permission, but not
the domains' data.

## Rules

- [ ] An **Administración** section shows to a user with any global permission to view users,
      groups or roles (a platform administrator always); each of its pages shows only with its own
      view permission, else the unauthorized state.
- [ ] **Usuarios** lists users (username linking to the user, name, email, Activo/Inactivo,
      number of groups, date joined), filtered by username and by exact email in the address,
      and says users are created in Keycloak and appear at their first sign-in. A row
      activates or deactivates the user; deactivating asks first. There is no create, edit or
      delete.
- [ ] A user's page shows their data and tabs **Grupos (n)** (add to groups picked from a
      paged, selectable list; groups already joined can't be picked; remove asks first) and
      **Roles (n)**, both counted from the user's detail.
- [ ] **Grupos** lists groups by name, creates, renames (a name in use is shown on the field)
      and deletes them; deleting asks first and says their users lose the group's roles. A group's
      page has tabs **Usuarios (n)** and **Roles (n)**, counted from the group's detail and fresh
      after each add or remove. **Agregar usuarios** picks active users from a paged, selectable
      list (Usuario, Correo, Nombre; filtered by username and exact email; members can't be picked)
      for those who may see users; without that permission it takes one exact username. Removing
      asks first.
- [ ] A user's or group's **Roles** tab lists their assignments (role, description, number of
      permissions, the domain or "Global", date), filtered by role and by domain. **Asignar rol**
      picks one or more roles from a paged, selectable list and a scope: global, or one domain
      (one of the user's own, or any name typed exactly). Each role is assigned on its own: one
      toast says how many went through, another names those that failed and why. Removing asks
      first.
- [ ] **Roles** lists roles (name, description, number of permissions, Bloqueado/Propio),
      filtered by name and type. A role is created or edited with a name, a description and its
      permissions, picked from the service's catalog grouped by scope (domain or global) and
      searchable; at least one is required. Locked roles can't be edited or deleted: their
      actions are disabled with the reason.
- [ ] Each domain has an **Acceso** page: a row per role held on the domain, with its users and
      groups as removable labels (removing asks first). **Asignar rol** picks one role (the locked
      domain roles first, then those held there, and those the user may list; a typed name too)
      and adds users and groups by an **exact** username, email or group name: found ones become
      chips, otherwise the page says nobody matched. Roles given globally aren't listed there.
- [ ] The server's refusals (the last owner of a domain, assigning permissions the user doesn't
      hold, unknown users or roles, inactive users, a role already held) are shown as returned:
      in the form for a single submission, in the toast for a row action or a batch.
- [ ] Every action is gated by the permission its endpoint requires, never by a role's name:
      disabled with "No tienes permiso para …" (ADR 0004).

## Consequences

- Access can be given to teams (groups) and on every domain at once (global roles), as in Pulp.
- Domain admins can name people without browsing the platform's users: the exact lookup reveals
  only what they already know.
- Tab titles count only what the page already has (a user's groups); lists page with the API's
  `count`, as pulpcore's pages carry it.
