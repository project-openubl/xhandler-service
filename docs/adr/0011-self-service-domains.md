---
name: self-service-domains
description: Any signed-in person can create domains from Dominios (self-service signup), choosing the domain's unique name, and becomes their owner (the locked role xhandler.domain_owner on it); the API's refusals (email not verified, name taken) are shown in the form. Owners delete empty domains from Configuración; companies are deactivated or deleted from their page.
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

- [ ] These rules hold with domains enabled (ADR 0002); with domains disabled there is only the
      default domain and nothing to create. The default domain (`default`) can't be renamed or
      deleted: its name field and its **Eliminar** actions are disabled with that reason.
- [ ] **Dominios** always offers **Nuevo dominio**, in its header, whether or not the user
      already belongs to domains; its empty state says the user can create one or be given a role in one.
- [ ] Creating asks for the domain's **name** (checked in the browser with the API's rule:
      letters, digits, `-` and `_`, up to 50 characters; the helper says it appears in the
      address) and an optional **description**, and says it makes the user its owner (`xhandler.domain_owner`) and that
      its companies start on the test environment.
- [ ] Creating keeps the user on **Dominios**, as Pulp does: the dialog closes, a toast names the
      domain and its row shows in the list.
- [ ] The UI doesn't guess whether the user may create one: the API's refusal (email not
      verified, or a limit set outside the service) is shown in the form (ADR 0006); a name
      already taken (`name_taken`) is shown on the name field.
- [ ] Owners delete a domain, as in Pulp, from its row's **Eliminar** on **Dominios** (gated by
      the row's own permissions) or from **Configuración** (**Eliminar dominio**); both ask for the
      name typed to confirm. The card says only a domain without companies can go, that deleting
      is for good, and points to **Exportaciones** to keep a copy first; the API's refusal is
      shown as returned. Deletion is asynchronous, as Pulp's: the toast says the domain is being
      deleted, the user lands on **Dominios**, where its row shows **Eliminando…** in an
      **Estado** column (shown only while a domain is being deleted), without a link or actions,
      and the list polls until it is gone. A deleting domain is no option of the domain selector
      nor the sidebar's last domain.
- [ ] A company's page offers **Desactivar** / **Reactivar** and **Eliminar** (the RUC typed to
      confirm) in its actions menu; a deactivated company is labelled **Desactivada** on its page
      and in the list. Deleting is permanent and asynchronous, as Pulp's repository delete: the
      dialog says the company goes with all its documents, receptions, reports, drafts, series,
      credentials and files, suggests exporting first and offers deactivating instead; the toast
      says it is being deleted and the user lands on **Empresas**, where it is gone already. A
      busy company (documents waiting for SUNAT) shows the API's refusal.

## Consequences

- Platform admins and new users reach the domain console without an invitation.
- The UI doesn't know how many domains a user may create: a limit enforced outside the service
  reaches the user as that refusal.
