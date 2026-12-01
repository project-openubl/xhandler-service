---
name: self-service-domains
description: Domains like Pulp's, in UI and backend - whoever holds xhandler.add_domain (the locked role xhandler.domain_creator, or a platform admin) creates domains from Dominios in pulp-ui-2's domain modal (name, description, labels, storage, download redirect) and becomes their owner; Dominios pages, filters by name and labels, sorts by name, expands each row's storage and shows a status column while a domain is deleting or migrating; each row offers Editar, Editar etiquetas, Migrar almacenamiento and Eliminar by its own permissions; updates, migrations and deletes are asynchronous; companies are deactivated or deleted from their page.
status: Accepted
---

# 0011. Domains like Pulp's

The file keeps its name from when any person could sign up and create domains (self-service
signup); creating now needs a permission, and the domain screens follow pulp-ui-2's, as in Pulp.

## Context

As pulpcore (DESIGN.md §6), `POST /domains` needs the global permission `xhandler.add_domain`
(pulpcore's `core.add_domain`), held through the locked role `xhandler.domain_creator`, which a
platform administrator assigns from **Administración** (platform administrators hold it
themselves); it assigns the creator `xhandler.domain_owner` on the new domain (pulpcore's
creation hook). The domain's name is unique and appears in every address (ADR 0002). Domain
updates (`PUT`/`PATCH`), storage migrations and deletes are asynchronous jobs, as pulpcore's
tasks; each domain has its labels and its storage (the installation's or an S3 bucket of its own)
and a download redirect, as pulpcore's domain fields (DESIGN.md §6).

## Rules

- [ ] These rules hold with domains enabled (ADR 0002); with domains disabled there is only the
      default domain and nothing to create. The default domain (`default`) can't be changed or
      deleted at all: its fields, its save and its **Eliminar** actions are disabled with that
      reason.
- [ ] **Dominios** is pulp-ui-2's domain list: it pages the user's domains, filters them by name
      and by labels (pulpcore's `pulp_label_select` syntax: `clave`, `!clave`, `clave=valor`,
      `clave!=valor`, `clave~texto`) and sorts by name, all kept in the address (ADR 0008).
      Columns: **Dominio** (a link to its companies, none while it is being deleted),
      **Descripción**, **Etiquetas**, **Almacenamiento** (Predeterminado, or the S3 bucket), which
      expands into the domain's storage details (service, bucket, region, whether keys are saved,
      how downloads go; never the keys), and **Mis permisos**. An **Estado** column shows only
      while some domain is being deleted or migrating its storage (pulp-ui-2's task status), and the
      list polls meanwhile.
- [ ] It always shows **Nuevo dominio** in its header, disabled with the reason for users without
      `xhandler.add_domain`; its empty state says the user can create one, if allowed, or be given a
      role in one.
- [ ] Each row's actions, as pulp-ui-2's, follow that row's own permissions: **Editar**,
      **Editar etiquetas** and **Migrar almacenamiento** need `xhandler.change_domain`,
      **Eliminar** `xhandler.delete_domain`; all are disabled, with the reason, for the default
      domain, and disabled while the domain is being deleted or migrating.
- [ ] Creating and editing share one modal, pulp-ui-2's DomainModal: **name** (checked in the
      browser with the API's rule: letters, digits, `-` and `_`, up to 50 characters, not `api` nor
      `content`; the helper says it appears in the address), optional **description**,
      **labels** (`clave=valor` chips, checked with pulpcore's label rules), **storage** (the
      installation's or a bucket S3 of its own: service URL, bucket, region, access and secret
      keys) and **descargar directamente del bucket** (`redirect_to_object_storage`). Creating says
      it makes the user the domain's owner. The keys are write-only: on an edit they start empty,
      and the storage is sent only when its fields changed, then whole, keys included, as the API
      replaces it (the helper says so); changing the storage there doesn't move the files (the
      helper points to **Migrar almacenamiento**).
- [ ] Creating keeps the user on **Dominios**, as Pulp does: the dialog closes, a toast names the
      domain and its row shows in the list.
- [ ] The API's refusals are shown in the form (ADR 0006): a name already taken (`name_taken`) on
      the name field, the rest (a bucket that can't be used, `invalid_storage`) at its top.
- [ ] Saving an edit waits for the domain's update job (asynchronous, as pulpcore's) and toasts
      when it ends; a rename made on **Configuración** follows the domain to its new address.
      **Configuración** shows the domain's data, labels and storage and opens the same modal from
      **Editar dominio**.
- [ ] **Editar etiquetas** edits only the labels, as pulp-ui-2's labels modal: one `set_label` /
      `unset_label` per change; a change that fails keeps the modal open with the server's reason.
- [ ] **Migrar almacenamiento** (pulpcore's migrate) asks for the new storage (the installation's
      or a bucket S3 of its own) and says the job copies every file and then switches, that the old
      files stay and that the domain keeps working but can't be edited or deleted meanwhile; the
      toast says the migration started and the row shows **Migrando almacenamiento…** until it ends.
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
