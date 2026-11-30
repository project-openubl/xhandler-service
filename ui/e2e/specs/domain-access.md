---
area: domain-access
routes: [/dominios/$domain/acceso]
---

# Domain access

## Roles held

### ACC-01 The owner is listed

Summary: A domain's Acceso page lists the role "xhandler.domain_owner" held by the user who created the domain.

Seed: the domain auth.setup prepared

When I open "Acceso" of my domain
Then the "xhandler.domain_owner" row lists my username among its users

## Assign and remove

### ACC-02 Assign a role to a group, then remove it

Summary: A role is given on the domain to a group found by its exact name, and taken from it with the group's label.

Seed: a new group

When I choose "Asignar rol", pick "xhandler.domain_viewer", type the group's exact name and press
Enter
Then the group shows as a chip
When I press "Asignar"
Then the "xhandler.domain_viewer" row lists the group
When I remove the group from that row and confirm "¿Quitar el rol?"
Then the group is no longer listed

### ACC-03 An unknown name

Summary: Looking up a name nobody has says so, and assigning without a role or anyone shows both field errors.

When I choose "Asignar rol", type a name nobody has and press "Buscar"
Then "No se encontró ningún usuario ni grupo «<name>»." shows
When I press "Asignar"
Then "Elige un rol." and "Agrega al menos un usuario o grupo." show
