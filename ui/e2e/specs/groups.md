---
area: groups
routes: [/administracion/grupos, /administracion/grupos/$groupId]
---

# Groups

## List

### GRP-LIST-01 Create, rename and delete

Summary: A group is created, renamed and deleted from the Groups list, each change shown at once.

When I create a group with a random name
Then a success toast "Se creó el grupo <name>" shows and the group is listed
When I rename it from its row's "Renombrar"
Then the list shows the new name
When I delete it from "Eliminar" and confirm "¿Eliminar el grupo?"
Then it is no longer listed

### GRP-LIST-02 A taken name

Summary: Creating a group with a name already in use marks the name field and keeps the dialog open.

Given a group that exists
When I create another group with the same name
Then the "Nombre" field is marked invalid with the server's message and the dialog stays open

## Detail

### GRP-USR-02 Pick users to add, then remove one

Summary: Users are picked from a filterable list to join a group, members can't be picked twice, the tab counts them, and a member is removed.

Seed: a new group

Given the group's "Usuarios (0)" tab
When I choose "Agregar usuarios", filter by my username, select my row and press "Agregar (1)"
Then a success toast "Se agregó 1 usuario al grupo <name>" shows, the dialog closes, I am listed and the tab reads "Usuarios (1)"
When I open "Agregar usuarios" again and filter by my username
Then my row can't be selected
When I close it, choose "Quitar" on my row and confirm "¿Quitar del grupo?"
Then I am no longer listed and the tab reads "Usuarios (0)"

### GRP-ROL-01 Assign and remove a global role

Summary: A global role assigned to a group from its Roles tab is listed as "Global" and can be removed.

Seed: a new group

Given the group's "Roles (0)" tab
When I assign "xhandler.company_viewer" globally
Then the row shows the role with the scope "Global" and the tab reads "Roles (1)"
When I remove it
Then the row is gone
