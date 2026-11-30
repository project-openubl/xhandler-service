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

### GRP-USR-01 Add and remove a user

Summary: A user is added to a group by their exact username and removed from it; an unknown username is an in-form error.

Seed: a new group

Given the group's "Usuarios" tab
When I choose "Agregar usuario" and enter a username nobody has
Then the in-form error "No se pudo agregar a <username>" shows
When I enter my username instead
Then the dialog closes and I am listed
When I choose "Quitar" on my row and confirm "¿Quitar del grupo?"
Then I am no longer listed

### GRP-ROL-01 Assign and remove a global role

Summary: A global role assigned to a group from its Roles tab is listed as "Global" and can be removed.

Seed: a new group

Given the group's "Roles" tab
When I assign "xhandler.iam_viewer" globally
Then the row shows the role with the scope "Global"
When I remove it
Then the row is gone
