---
name: navigation-domain-company
description: xhandler pages follow the account hierarchy domain (dominio) → company (empresa); domain- and company-owned pages carry the domain's unique name and the company's id in the URL, a typeahead selector switches the domain in place, and the sidebar always shows the domain links, remembering the last domain.
status: Accepted (superseded in part by 0018)
---

# 0002. Navigation follows domain → company

## Context

xhandler-service's accounts are a hierarchy (DESIGN.md §1.2): a **domain** owns one or more
**companies** (one RUC each) and everything they issue. A user can belong to several domains with
a different role in each. Like Pulp's domains, a domain has a unique **name** (letters, digits,
`-` and `_`, up to 50 characters, case-sensitive) that every API call below it carries
(`/domains/{domain}/…`), plus an optional free-text description. The name can be changed.

## Rules

- [ ] In Spanish the domain is a **dominio** (masculine), the company an **empresa**.
- [ ] Pages of a domain carry its name in the address (`/dominios/<name>/…`); pages of a
      company carry both (`/dominios/<name>/empresas/<company>/…`). A copied link always opens
      the same domain and company while the domain keeps its name.
- [ ] **Dominios** lists the user's domains (name, description, how many permissions they hold
      there); picking one opens its companies, the domain's landing page.
- [ ] Domains can be disabled, as Pulp's (`/status` `domain_enabled: false`): then every domain
      page is the default domain's (`/dominios/default/…`) while the API calls carry no domain
      segment (pulp's `find_api_root`), there is no selector and no
      **Dominios** item in the sidebar, and **Dominios** itself says domains are disabled and links
      to the default domain's companies. The rules below are for domains enabled.
- [ ] Every domain page shows a typeahead selector of the user's domains, even when there is
      only one (it names the domain the page is in); as pulp-ui-2's, it searches the user's own
      domains on the server (`GET /domains?name__icontains=…`, one page, only while open), and
      switching keeps the page and re-scopes it.
- [ ] The sidebar always shows the domain links, as Pulp's does. They point at the domain in the
      address, else the last domain the user opened (if they still hold a role there), else their
      first domain by name; a user without domains sees them disabled. The domain selector, not
      the sidebar, is how the domain changes. The last domain is forgotten on logout. A domain has no access page: its roles are
      assigned in Administración (ADR 0017).
- [ ] Renaming a domain moves its pages to the new name: the settings page follows it (replacing
      the address) and says beforehand that links and bookmarks to the old name stop working.
- [ ] A domain or company that doesn't exist, or that the user can't see, is the same 404 page:
      the UI never tells "forbidden" from "unknown" for domain data.

## Consequences

- Deep links are readable and work for support and for documents shared between operators.
- Pages below a company (series, certificates, documents, U1) inherit the domain and the company
  from the address without any global "current company" state.
- A rename breaks old links on purpose, as in Pulp: the name is the address.
