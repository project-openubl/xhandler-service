---
name: self-service-domains
description: Domains like Pulp's, in UI and backend - whoever holds xhandler.add_domain (the locked role xhandler.domain_creator, or a platform admin) creates domains from Dominios in pulp-ui-2's domain modal (name, description, labels, storage class and settings, download redirect) and becomes their owner; Dominios pages, filters by name and labels, sorts by name, expands each row's storage and shows a status column while a task runs on a domain; each row offers Editar, Editar etiquetas, Migrar almacenamiento and Eliminar by its own permissions; updates, migrations and deletes are tasks; companies are deactivated or deleted from their page.
status: Accepted (superseded in part by 0018)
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
updates (`PUT`/`PATCH`), storage migrations and deletes are tasks, as pulpcore's; each domain has
its labels, its `storage_class` and `storage_settings` (FileSystem, S3 or Azure, pulp's settings)
and a download redirect, as pulpcore's domain fields (DESIGN.md §6). A domain has no status: what
runs on it is its tasks.

## Rules

- [ ] These rules hold with domains enabled (ADR 0002); with domains disabled there is only the
      default domain, though pulpcore still lets a user create domains. The default domain
      (`default`) can't be changed, migrated or deleted: those actions are disabled with that
      reason; its labels can change, as pulpcore's.
- [ ] **Dominios** is pulp-ui-2's domain list: it pages the user's domains, filters them by name
      and by labels (pulpcore's label select syntax, `xh_label_select`: `clave`, `!clave`, `clave=valor`,
      `clave!=valor`, `clave~texto`) and sorts by name, all kept in the address (ADR 0008).
      Columns: **Dominio** (a link to its companies, none while it is being deleted),
      **Descripción**, **Etiquetas** and **Almacenamiento** (the storage class: Sistema de archivos,
      S3 or Azure), which expands into the domain's storage settings (each setting by name, the
      write-only ones only as saved or not, how downloads go). An **Estado** column shows only while
      a task waits or runs on some domain (pulp-ui-2's ResourceTaskStatus: **Guardando cambios…**,
      **Migrando almacenamiento…**, **Eliminando…**), and the list polls meanwhile.
- [ ] It always shows **Nuevo dominio** in its header, disabled with the reason for users without
      `xhandler.add_domain`; its empty state says the user can create one, if allowed, or be given a
      role in one.
- [ ] Each row's actions, as pulp-ui-2's, follow that row's own permissions: **Editar**,
      **Editar etiquetas** and **Migrar almacenamiento** need `xhandler.change_domain`,
      **Eliminar** `xhandler.delete_domain`; all are disabled, with the reason, for the default
      domain (except **Editar etiquetas**).
- [ ] Creating and editing share one modal, pulp-ui-2's DomainModal: **name** (checked in the
      browser with the API's rule: letters, digits, `-` and `_`, up to 50 characters, not `api` nor
      `content`; the helper says it appears in the address), optional **description**,
      **labels** (`clave=valor` chips, checked with pulpcore's label rules), **storage** (a
      required class, Sistema de archivos, S3 or Azure, and that class's settings with pulp's
      names) and **descargar directamente del almacenamiento de objetos**
      (`redirect_to_object_storage`). Creating says it makes the user the domain's owner.
      Write-only settings (keys, connection string) start empty and say whether one is saved; as
      the API merges an update over the stored settings, an edit sends only what the user typed;
      changing the storage there doesn't move the files (the helper points to **Migrar
      almacenamiento**).
- [ ] Creating keeps the user on **Dominios**, as Pulp does: the dialog closes, a toast names the
      domain and its row shows in the list.
- [ ] The API's refusals are shown in the form (ADR 0006): per field, as pulpcore's 400s (`name`,
      `storage_class`, `storage_settings`: a storage that can't be used), the rest at its top.
- [ ] Saving an edit waits for the domain's update task (none when nothing changed, as pulpcore's) and toasts
      when it ends; a rename made on **Configuración** follows the domain to its new address.
      **Configuración** shows the domain's data, labels and storage and opens the same modal from
      **Editar dominio**.
- [ ] **Editar etiquetas** edits only the labels, as pulp-ui-2's labels modal: one `set_label` /
      `unset_label` per change; a change that fails keeps the modal open with the server's reason.
- [ ] **Migrar almacenamiento** (pulpcore's migrate, sent on the domain's own prefix) asks for the
      new storage class and settings and says the task copies every file and then switches, and
      that the old files stay; the toast says the migration started and the row shows **Migrando
      almacenamiento…** until it ends.
- [ ] Owners delete a domain, as in Pulp, from its row's **Eliminar** on **Dominios** (gated by
      the row's own permissions) or from **Configuración** (**Eliminar dominio**); both ask for the
      name typed to confirm. The card says only a domain without companies can go, that deleting
      is for good, and that a platform administrator can keep a copy first in **Exportaciones**
      (exporters are superuser-only, as Pulp's). Deletion is a task, as
      Pulp's: the toast says the domain is being deleted, the user lands on **Dominios**, where its
      row shows **Eliminando…** until it is gone; a task that fails (the domain still has
      companies, `XH0029`) is toasted with its error and the domain stays.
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
