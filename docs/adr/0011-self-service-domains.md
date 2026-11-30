---
name: self-service-domains
description: As in Pulp, whoever holds xhandler.add_domain (the locked role xhandler.domain_creator, or a platform admin) creates domains from Dominios, choosing the domain's unique name and labels, and becomes their owner (xhandler.domain_owner on it); the API's refusals are shown in the form. Dominios pages and filters by name; updates and deletes are asynchronous; owners delete empty domains; companies are deactivated or deleted from their page.
status: Accepted
---

# 0011. Creating and managing domains

The file keeps its name from when any person could sign up and create domains (self-service
signup); creating now needs a permission, as in Pulp.

## Context

As pulpcore (DESIGN.md §6), `POST /domains` needs the global permission `xhandler.add_domain`
(pulpcore's `core.add_domain`), held through the locked role `xhandler.domain_creator`, which a
platform administrator assigns from **Administración** (platform administrators hold it
themselves); it assigns the creator `xhandler.domain_owner` on the new domain (pulpcore's
creation hook). The domain's name is unique and appears in every address (ADR 0002). Domain
updates (`PUT`/`PATCH`) and deletes are asynchronous jobs, as pulpcore's tasks.

## Rules

- [ ] These rules hold with domains enabled (ADR 0002); with domains disabled there is only the
      default domain and nothing to create. The default domain (`default`) can't be changed or
      deleted at all: its fields, its save and its **Eliminar** actions are disabled with that
      reason.
- [ ] **Dominios** pages the user's domains (sorted by name) and filters them by name, kept in
      the address (ADR 0008); it always shows **Nuevo dominio** in its header, disabled with the
      reason for users without `xhandler.add_domain`; its empty state says the user can create one,
      if allowed, or be given a role in one.
- [ ] Creating asks for the domain's **name** (checked in the browser with the API's rule:
      letters, digits, `-` and `_`, up to 50 characters, not `api` nor `content`; the helper says
      it appears in the address) and an optional **description**, and says it makes the user its
      owner (`xhandler.domain_owner`) and that its companies start on the test environment.
- [ ] Creating keeps the user on **Dominios**, as Pulp does: the dialog closes, a toast names the
      domain and its row shows in the list.
- [ ] The API's refusals are shown in the form (ADR 0006); a name already taken (`name_taken`) is
      shown on the name field.
- [ ] Saving a domain's name or description on **Configuración** waits for its update job; a
      rename then follows the domain to its new address.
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

- Platform admins create domains; anyone else needs the domain creator role or a role on an
  existing domain to reach the domain console.
