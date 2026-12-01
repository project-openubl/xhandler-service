---
area: users
routes: [/administracion/usuarios, /administracion/usuarios/$userId]
---

# Users

## List

### USR-LIST-01 List and filter

Summary: The Users list explains that users come from Keycloak and filters them by username, kept in the address.

When I open "Usuarios" from the "Administración" navigation
Then the heading is "Usuarios" and the page says "Los usuarios se crean en Keycloak; aparecen
aquí al iniciar sesión por primera vez."
When I type my username in "Filtrar por usuario"
Then the address carries the filter and my row shows the "Activo" label
When I filter by a username that matches nobody
Then "Ningún usuario coincide con los filtros" shows

### USR-LIST-02 Deactivating yourself

Summary: Deactivating your own user is refused by the server and shown as a danger toast; the user stays active.

When I choose "Desactivar" on my own row and confirm
Then a danger toast "No se pudo desactivar a <me>" shows the server's reason
And my row still shows "Activo"

### USR-LIST-03 No Administración without a global permission

Summary: A user without any global identity permission sees no Administración section and gets "403: Acceso denegado" on its pages.

Auth: second-user

Given carol, who holds no global role
Then the navigation has no "Administración"
When she opens the users page by its address
Then "403: Acceso denegado" shows

## Detail

### USR-DET-01 Detail page and tabs

Summary: A user's page shows the username as its heading with a "Grupos (n)" tab and a "Roles (n)" tab kept in the address.

When I open my user from the list
Then the heading is my username and the tabs are "Grupos (n)" and "Roles (n)"
When I open "Roles"
Then the address keeps the tab and the roles table shows

### USR-ROL-01 Assign and remove a domain role

Summary: Assigning a role on a domain from a user's Roles tab lists it with the domain's link, and removing it takes it away.

Seed: the domain auth.setup prepared

Given my user's "Roles" tab
When I choose "Asignar rol", pick "Sobre los objetos de un dominio" and the domain, select "xhandler.company_viewer"
and press "Asignar (1)"
Then a success toast "Se agregó 1 rol al usuario <me> en el dominio <domain>" shows
And the row shows the role with a link to the domain
When I choose "Quitar" on it and confirm
Then the row is gone
