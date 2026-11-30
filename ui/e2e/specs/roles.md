---
area: roles
routes: [/administracion/roles]
---

# Roles

## List

### ROL-LIST-01 Locked roles

Summary: Filtering by "Bloqueados" lists xhandler's locked roles, whose "Editar" and "Eliminar" are disabled.

When I open "Roles" and filter "Tipo" by "Bloqueados"
Then the address carries the filter and "xhandler.domain_owner" shows the "Bloqueado" label
When I open its actions
Then "Editar" and "Eliminar" are disabled

## Create, edit, delete

### ROL-CRUD-01 Create, edit and delete a role

Summary: A role is created with permissions picked from the catalog, edited to hold one more, and deleted.

When I choose "Nuevo rol", enter a random name and press "Crear" without permissions
Then "Elige al menos un permiso." shows
When I search "emitir", check "xhandler.emit_document" and press "Crear"
Then the role is listed as "Propio"
When I edit it and also check "xhandler.view_document"
Then it holds 2 permissions
When I delete it and confirm "¿Eliminar el rol?"
Then it is no longer listed
