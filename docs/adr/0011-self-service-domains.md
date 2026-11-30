---
name: self-service-domains
description: Any signed-in person can create domains from Dominios (self-service signup), choosing the domain's unique name, and becomes their owner (the locked role xhandler.domain_owner on it); the API's refusals (email not verified, name taken) are shown in the form.
status: Accepted
---

# 0011. People create their own domains

## Context

xhandler-service lets a person sign up on their own (DESIGN.md §6): `POST /domains` creates a
domain and assigns its creator the locked role `xhandler.domain_owner` on it (pulpcore's creation
hook), only with a verified email. The domain's name is unique and appears in
every address (ADR 0002). Plans and how many domains a person may have are decided outside the
service (DESIGN.md §14), so the UI shows no plan. Without it, a person who belongs to no domain,
a platform admin included, has no way into the domain console.

## Rules

- [ ] **Dominios** always offers **Nuevo dominio**, in its header, whether or not the user
      already belongs to domains; its empty state says the user can create one or be given a role in one.
- [ ] Creating asks for the domain's **name** (checked in the browser with the API's rule:
      letters, digits, `-` and `_`, up to 50 characters; the helper says it appears in the
      address) and an optional **description**, and says it makes the user its owner (`xhandler.domain_owner`) and that
      its companies start on the test environment.
- [ ] A created domain opens at its address (`/dominios/<name>`), on its companies.
- [ ] The UI doesn't guess whether the user may create one: the API's refusal (email not
      verified, or a limit set outside the service) is shown in the form (ADR 0006); a name
      already taken (`name_taken`) is shown on the name field.

## Consequences

- Platform admins and new users reach the domain console without an invitation.
- The UI doesn't know how many domains a user may create: a limit enforced outside the service
  reaches the user as that refusal.
