# xhandler-service — Design

Multi-tenant SaaS for SUNAT (Peru) electronic documents: create, sign, validate, send,
track, deliver and report them. **Its scope is SEE-Del Contribuyente and PSE only** (§1.1, ADR
0016), plus the platform admin side that runs them. Client systems (ERP, POS, xhandler-ui, later
xhandler-mobile) use a REST API. The fiscal core is
[xhandler-rust](https://github.com/project-openubl/xhandler-rust); everything else is a
Quarkus application.

License: Apache-2.0, developed in a **private** GitHub repository (project-openubl/xhandler-service). Status: in implementation; see §21 for what each phase delivered.

Inputs to this design:

- the requirement rounds held on 2026-11-13/14;
- [xhandler-mobile's design](https://github.com/project-openubl/xhandler-mobile), for the fiscal domain;
- [pulpcore](https://github.com/pulp/pulpcore), for platform patterns;
- [pulp-ui-2](https://github.com/pulp/pulp-ui-2), for the UI;
- vendor research (Nubefact, Bizlinks, APIsPERU);
- the regulatory research in [research/](research/README.md).

---

## 1. Scope

### 1.1 Roles

The service operates in two roles, and only these (ADR 0016):

| Role | Who signs | Who submits | Legal basis |
|---|---|---|---|
| **Software** (SEE-Del contribuyente) | Domain's own certificate | Domain's SOL user, to SUNAT | RS 097-2012 |
| **PSE** (Proveedor de Servicios Electrónicos) | Platform's PSE certificate | Platform's own SOL user; the domain authorizes the platform in SOL | RS 199-2015, RS 108-2022 |

### 1.2 Customers and accounts

- Customers:
  - SMEs through their ERP/POS;
  - large enterprises;
  - developers and startups;
  - software vendors reselling the service.
- Account hierarchy: **Domain → Company (RUC)**.
  - A domain is the tenant: the isolated space of a customer, as in pulpcore's domains (§6).
  - A domain owns one or more companies.

### 1.3 In v1

- Documents: everything xbuilder supports.
  - factura, boleta;
  - nota de crédito, nota de débito;
  - guía de remisión (GRE);
  - percepción, retención;
  - resumen diario (RC), comunicación de baja (RA), resumen de reversiones (RR).
- Inputs:
  - native xbuilder JSON;
  - adapters for UBL XML upload, SFS-style TXT and Nubefact-compatible JSON.
- Supplier invoice reception, uploaded through the API.
- PDF and email delivery; webhooks.
- Optional catalogs: customers (with RUC/DNI lookup), products, vehicles, drivers, addresses.
- SIRE automation; factura negociable conformity tracking; CSV/Excel reports.
- UI in xhandler-ui, a separate container (§18).

### 1.4 Not in v1

- Contingency (paper) documents.
- WhatsApp delivery.
- Selling RUC/DNI or exchange-rate data APIs as products.
- CAVALI integration.
- Mobile sync (the schema is ready for it, §7.2).
- Redis in xhandler-service (§10.9).
- **Billing, plans, quotas and usage rate limits** (§14): external systems (a billing platform, the API gateway)
  own them. The service does SUNAT work and keeps no plan, quota or usage counter.
- **Legal, support and compliance workflows** (ADR 0016): data-subject requests (Ley 29733; forwarded
  outside the service, §16), support sessions for platform operators (ADR 0015) and an audit log with its own
  table, API or page (audit records are `xhandler.audit` log lines, §16).
- **The OSE role** (RS 117-2017: validating issuers' documents, the CDR-OSE, forwarding to SUNAT, the public
  validity page) **and sending through a third-party OSE.** The service is software (SEE-Del) and PSE only
  until the PSE system is complete; the OSE work built earlier is kept in branch `archive/ose` and the law
  in `docs/research/roles.md` §3–§4.

---

## 2. Decisions

| Topic | Decision |
|---|---|
| Application stack | Java 25, Maven, Quarkus: Hibernate/Panache, Flyway, OIDC, Micrometer, OpenTelemetry, SmallRye OpenAPI, Scheduler, Qute, Mailer, Dev Services |
| Fiscal core | xhandler-rust, run as a stateless Rust sidecar ("engine") reached over localhost. The fallback is Panama FFM behind the same Java interface. |
| Rejected options | Go: viable, but it means rewriting xsender. A Rust web stack: too much plumbing. Chicory/wasm: no networking, so xsender would be duplicated. |
| Tenancy (domains) | One shared schema; `domain_id` on every table, enforced by Hibernate's discriminator plus Postgres row-level security |
| Identity | Keycloak OIDC for people (roles, 2FA) and machine clients (OAuth2 client credentials); domains created by holders of `xhandler.add_domain`, as pulpcore |
| Keys | PKCS#11 HSM. The platform PSE key is an HSM object. Domain keys are wrapped under an HSM master key and unwrapped only inside the HSM to sign. |
| Other secrets | Envelope encryption in Postgres; several master keys active at once; a rotation command |
| Async work | A Postgres job system modeled on pulpcore's tasking (exclusive resources, FIFO per resource, heartbeats on the lock connection, LISTEN/NOTIFY). Retry state lives on the document; a singleton reconciler with leases is the only creator of SUNAT attempts (§24). No Kafka, no Redis. |
| Files | S3-compatible storage, content-addressed by sha256 and immutable |
| Hosting | Cloud-agnostic Kubernetes/OpenShift. The same image runs as `api` and `worker` deployments, each with the engine sidecar. |
| Availability | Lose nothing (RPO = 0) and no noticeable downtime (seconds of automatic failover), delivered by the infrastructure layer (Kubernetes + cloud, a separate project). The application is built to be failover-safe (§25.1). ISO 27001 controls from day one. |
| License and repository | Apache-2.0; the code lives in a private GitHub repository |
| PDF | Qute HTML templates rendered with OpenHTMLtoPDF |
| Email | Platform default sender, or the domain's own SMTP |
| Numbering | Assigned by the service at emit |
| Emit | Build, number, validate and sign inside the request, reply `201 pending_send`, send asynchronously |
| Boletas | Sent individually up to D+5. A boleta still unsent after D+5 moves automatically into a resumen diario (RC, estado 1) before D+7. RC is also used for voiding. |
| Billing and limits | Outside the service (§14): a billing platform and the API gateway. |
| UI | xhandler-ui (separate container) built on the pulp-ui-2 blueprint |
| Retention | None yet (a later enhancement): a domain exports its data at will, and deleting it deletes everything, as pulpcore. |
| Operating company | A Peruvian legal entity in the general regime (required for PSE registration). It invoices its own subscriptions through xhandler-service. |

---

## 3. Legal constraints that shape the system

Sources: [research/](research/README.md). Values are the rules in force on 2026-11-13.

### 3.1 Deadlines

D is the issue date; days are calendar days.

| Document | Send deadline | Voiding | Source |
|---|---|---|---|
| Factura, and notes referring to it | D+3. Sent later, it is not a factura. | RA within 7 days. Before 2027 this counts from receipt of the CDR (needs `cdr_received_at`); from 2027-01-01, from when the RA is generated. | RS 000003-2023; RS 000048-2026; RS 000143-2026 |
| Boleta, and its notes (sent individually) | D+5. After that, only by resumen diario, which the service builds automatically (§9.2). | RC line with estado 3 within 7 days | RS 097-2012 art. 12 |
| Resumen diario | D+7 | — | RS 114-2019 |
| GRE (remitente/transportista) | Before transport starts. Always sent direct to SUNAT. | Only in SOL: before transport starts, or during transport if the destinatario changes | RS 000123-2022 |
| Percepción / retención | D+7 (RS 117-2017's text; the SEE-Del text in RS 274-2015 is unverified) | RR within 7 days of telling the provider/client about the reversal (needs a recorded `reversal_communicated_at`) | RS 117-2017 arts. 36, 38 |
| Factura negociable conformity | Buyer has 8 days | — | DU 013-2020; RS 000165-2021 |

Other rules:

- A document whose issue date is more than 2 days after the send date is rejected (code 2329).
- A boleta buyer must be identified above S/ 700 (validator code 2514).
- Only documents not yet delivered to the buyer can be voided. Otherwise a nota de crédito is required.
- From 2027-01-01 a credit or debit note may refer to exactly one document.
- No code ships before 2027-01-01, so the service implements only the 2027 rules. It has no dated feature flags.
- **Time zone.** Every legal date — D, deadlines, the 2329 future-date check, the `daily_counter` day — is computed in `America/Lima`. Timestamps are stored in UTC. The document stores D, the first send time and the CDR receipt time separately.
- **Currency.** For documents in foreign currency, the S/ 700 boleta check uses the PEN equivalent at the document's `tipo_cambio`. If the document carries none, the SBS rate for D is used.

### 3.2 Roles

- **Submission route.** A company using an OSE cannot also send directly to SUNAT; only SEE-SOL stays available (RS 117-2017 art. 12.2), and principal taxpayers with 300 UIT or more of income must use an OSE or SEE-SOL. The service doesn't send through an OSE (§1.4): every company sends to SUNAT directly, as software or through the platform as PSE, so such companies are not served yet.
- **PSE (RS 199-2015 art. 3, 5, 7).**
  - The PSE signs with its own certificate and its own SOL user; the issuer stays liable.
  - Registration needs ISO 27001, capital of 150 UIT or more, and at least 5 employees.
  - Rejected CDRs must stay at or under 10% in the first year, then 5%, measured every six months.
- **OSE (RS 117-2017).** Not offered (§1.4); its requirements are in `docs/research/roles.md` §3.

### 3.3 Buyers, retention, records

- **Buyer portal.** Issuers must give buyers authenticated web access to their documents for 1 year (RS 097-2012 art. 25; RS 117-2017 art. 29). The cited text explicitly covers boletas (and their notes) reported by resumen diario, and the CRE/CPE cases in art. 29.2 and 33.4. The service offers the portal for every document type anyway, since vendors do the same. It is served by xhandler-ui through capability links (§12).
- **Retention.** Issuers keep documents at least 5 years, up to the prescription period of 4, 6 or 10 years (Código Tributario arts. 87.7, 87.8, 43). The service enforces no retention yet (§13): keeping the copies is the issuer's duty, helped by exports; retention policies are a later enhancement.
- **SIRE** has replaced PLE for current periods (RS 112-2021, RS 040-2022, RS 000075-2026, RS 000125-2026).
  - SIRE's API needs the domain's client_id/secret plus a SOL user and password.
  - PLE remains only for adjusting old periods.

### 3.4 Non-tax law

- **Personal data (Ley 29733, DS 016-2024-JUS).**
  - For invoice data, the service is the processor (encargado); for its own customers' data, it is the controller.
  - Sub-processors need the domain's authorization (in the contract).
  - Audit records of every personal-data access, change and export, kept at least 2 years (log lines on `xhandler.audit`, §16).
  - Access reviews every six months; weekly backups with restore tests.
  - Breaches are reported to the domain immediately. The controller notifies the ANPD within 48 hours for serious incidents.
  - Data-subject requests are forwarded to the domain within 3 days, outside the service (§16).
  - After a contract ends, data is kept at most 2 years, or returned to the domain.
  - Hosting outside Peru must be communicated to the ANPD.
- **Signatures (Ley 27269, DS 052-2008-PCM).**
  - Holding a domain's key and signing for them is not an accredited "firma remota".
  - It is valid by contract, with an explicit authorization clause, HSM custody, and a log of every signature.
- **Consumer protection.** A virtual Libro de Reclamaciones with a permanently visible link (Ley 32495). Complaints answered within 15 working days.
- **Taxes on the SaaS.** A Peruvian operator charges IGV and issues a real comprobante for every subscription. The billing system issues them as an ordinary domain of the public API (§14).
- **Data residency.** No rule found requires XML, CDR or servers to be in Peru.

---

## 4. Architecture

```
 xhandler-ui (separate container)               API gateway: rate limits, bot
 buyer portal · domain console ·                 protection (billing and plans
 manual issuing                                  live outside the service, §14)
            │ REST (generated client)            │
 ┌──────────▼────────── Kubernetes / OpenShift ──┴─────────────────┐
 │ api pods     Quarkus: REST                             + engine │
 │ worker pods  Quarkus: jobs                             + engine │
 │ engine = Rust sidecar on localhost (xhandler-rust)               │
 └──────┬───────────────┬───────────────┬──────────────┬───────────┘
   PostgreSQL HA    S3-compatible    PKCS#11 HSM     Keycloak
   (PITR)           storage          (all keys)      (OIDC)
                                         │
     SUNAT: SOAP billService · GRE REST · SIRE · validity · conformity
```

- **api**: serves REST. It runs the emit transaction (number, build, validate, sign) synchronously.
- **worker**: runs jobs (§10).
- **One artifact**: the same image for api and worker, selected by configuration (`xhandler.role=api|worker`). Both scale horizontally.
- **engine**: a stateless sidecar; it holds no data, no keys and no HSM session. Signing takes two calls (§4.1): the engine prepares SignedInfo, Java signs it in the HSM through SunPKCS11, and the engine assembles the signature.
- Observability: OpenTelemetry traces cross Quarkus → engine → SUNAT, and Micrometer metrics are exported to Prometheus (§15).
- **Code layout** (`app/`), layered like [openubl's api](https://github.com/project-openubl/openubl/tree/master/api):
  - `resources/` (JAX-RS; platform operations are ordinary superuser-only resources, §15) call `managers/` (business logic) and providers;
  - `models/` holds the domain: `*Model` interfaces and `*Provider` storage interfaces (one per entity, plus area providers such as `JobQueueProvider` for SQL without an entity);
  - `models/jpa/` implements them: `Jpa*Provider`, `*Adapter` (a model over an entity), `entities/*Entity`, `repositories/*Repository`. All SQL lives here, SECURITY DEFINER calls included;
  - `representations/idm/` are the API's records (`*Representation`; `@Schema(name)` keeps the OpenAPI names), built by `models/utils/ModelToRepresentation` and applied by `RepresentationToModel`;
  - infrastructure: `jobs/` (runtime) and `jobs/handlers/`, `events/`, `security/` (domains, §6), `keys/`, `files/`, `xml/` (engine client), `mail/`, `pdf/`, `clients/`, `bootstrap/` (startup checks), `utils/`.
  - Providers are `TxType.MANDATORY`: they join the transaction that entered the domain (§6) and never open one, so no query runs without `app.domain_id`.

### 4.1 Engine API (HTTP on localhost, versioned `/v1`)

Mirrors xhandler-mobile's Rust bridge so the two stay aligned (a shared facade crate is optional, §19).

| Endpoint | Purpose |
|---|---|
| `POST /v1/build` | Document JSON (`{"kind": "Invoice", "spec": {...}}`) + defaults → `{xml, enriched_json}`. `enriched_json` (totals, legends) feeds PDFs and reports, so Java never computes taxes. |
| `POST /v1/validate` | XML → `{valid, errors, observations}` with SUNAT codes: XSD (R5, libxml2, schemas compiled once at startup, `XSD` per violation, `0306` unparseable) plus the first xvalidator rules (R3: `0151` RUC, `1001` serie, `2329` future date, `2514` boleta over S/ 700, `2524`/`3194` note references), in one call |
| `POST /v1/inspect` | XML → identity of a UBL document (type, RUC, serie-número, date, currency, total, buyer, digest, signed, sha256). Used by uploads and reception. Rejects DOCTYPEs. |
| `POST /v1/sign` | **P0 only**: single-step signing with SUNAT's beta demo key or a PKCS#12 in the request. Replaced by the two steps below in R1/P1. |
| `POST /v1/sign/prepare` | XML + certificate → `{signed_info, digest_to_sign, state}` |
| `POST /v1/sign/finalize` | `state` + signature bytes from the HSM → `{xml, digest_value}` |
| ~~`POST /v1/certificates/inspect`~~ | Not needed: Java reads the PKCS#12 itself, since it moves the key into the vault anyway (P1) |
| `POST /v1/send`, `/v1/verify-ticket` | SUNAT SOAP and GRE REST operations. Optional `credentials` (SOL user, GRE client). |
| `POST /v1/status-cdr` | billConsultService `getStatusCdr` → `accepted | rejected | voided | not_found | unknown | not_delivered` (+ CDR). Production and the fake only. |
| `POST /v1/validity`, `/v1/validity/file` | billValidService: `validaCDPcriterios` (status of a document by its data) and `verificaCPEarchivo` (does SUNAT hold exactly these bytes? The 1033 digest check). Production and the fake only. |
| `POST /v1/sire/*`, `/v1/conformity/*` | New SUNAT clients (§19) |
| `GET /v1/info` | Engine version and the pinned xhandler-rust revision (for `/xhandler/api/v1/status`) |

- Send results use the mobile `SunatStatus`: `Accepted | Rejected | Exception | InProgress | Unknown | NotDelivered`, plus `code` (SUNAT's numeric code), `code_class` (§9.2.3, codes 99–1999 only), `description`, `notes`, `cdr_zip` and `ticket`.
- `environment` is `beta`, `production` or `fake`. The **SUNAT fake** (`engine/src/bin/sunat-fake.rs`) speaks SUNAT's SOAP and GRE REST, keeps an in-memory registry of what it received (so resends, 1033, consult and validity answers behave like SUNAT), and picks a scenario from a marker in the document (`xhandler-fake:reject`, `observe`, `exception`, `collision`, `timeout`, `drop`, `in_progress`, `credentials`; default accept). `POST /fake/mode` simulates an outage or slowness. It is the CI gate (§15.2) and the sandbox every domain starts on (§26.2).
  - `NotDelivered`: the request never reached SUNAT (connection refused, DNS, TLS, SUNAT's front-proxy rate limit), so it is safe to resend.
  - `Unknown`: no usable answer after the request may have reached SUNAT (timeout, HTTP error, unreadable SOAP or CDR), so ask before resending (§9.2.1).
  - Everything that can be checked before contacting SUNAT (document type, signature present, credentials, the demo key not used in production) is checked first and returns 400.
- xsender's `Status` maps from SUNAT codes: 0 → Accepted, 98 → InProgress, 99–1999 → Exception ("not processed, can be sent again"), 2000–3999 → Rejected, ≥ 4000 → Accepted. Its `Unknown` means "any other code". §9.2 decides what each outcome does. The service's `unknown` status ("we don't know whether SUNAT has it") is a separate concept: it is set by crash recovery and by xsender `Unknown` codes.
- Errors carry `kind` (`invalid_document | invalid_certificate | wrong_password | invalid_request | other`) and `message`. SUNAT's beta demo key is used only on an explicit `demo_key: true`, and `/v1/send` refuses it in production.
- The sidecar API is versioned in its path. Quarkus and the engine ship in the same image release, so only one version is live at a time.

---

## 5. Inputs

| Input | Path |
|---|---|
| Native JSON (xbuilder, snake_case) | `POST /documents`. This is the internal format; every other input converts to it. |
| UBL XML upload | `POST …/documents/ubl` (`application/xml`, up to 5 MB). Validated. Signed if unsigned (software/PSE); XML signed by the issuer is accepted in software mode only (as PSE the platform signs everything it sends). Passes the same gates as any emit: company active, PSE authorization, issue-date window, bounded series waits. Stored and sent. |
| SFS-style TXT | `POST …/documents/sfs` with the file name (`RUC-TT-SERIE-NUMERO`) and the .CAB/.NOT and .DET contents; converted to native JSON. Amounts the conversion can't carry (ISC, ICBPER, an IGV rate other than 18%) are refused, not dropped. |
| Nubefact-compatible JSON | `POST /xhandler/api/v1/public/nubefact/{company}` with `Authorization: Token token="…"` (tokens per company, stored hashed, revocable): `generar_comprobante`, `consultar_comprobante`, `generar_anulacion`, `consultar_anulacion`, answered in Nubefact's shape, so their customers can switch by changing the URL and token. Sending is asynchronous: clients poll `consultar_comprobante`. Idempotent per company, environment and number. Unsupported input (`sunat_transaction` other than 1, IGV other than 18%, discounts, ISC, ICBPER, anticipos, detracción, percepción, debit notes 4/5) is refused with 422. A token voids only documents it emitted; its id is the actor in their history; tokens of deleted companies stop working; `GET …/adapter-tokens` lists them. |
| Supplier invoices (reception) | `POST …/receptions` (multipart: XML plus optional PDF/CDR). Checked with SUNAT's validity API and stored. Files are served as downloads (`Content-Disposition: attachment`, `nosniff`). The re-check job skips inactive domains and receptions older than a year, and stamps every attempt so none starves the rest. |

Adapter documents keep the client's own numbering: the series is created if needed and its counter moves past the number, so later service-numbered emits in it can't collide (the unique index is the backstop). A client number may jump at most 100,000 past the counter, deactivated series refuse numbers, and F/B/T series must match facturas/boletas/guías (digit-led contingency series excepted).

---

## 6. Domains (tenancy), identity, secrets

- **Domains.** The unit of tenancy is the *domain*, modeled after [pulpcore's domains](https://pulpproject.org/pulpcore/docs/admin/guides/domains-multi-tenancy/) (Spanish UI: "dominio").
  - `domain` and `company` are first-class rows.
  - **Enabled or not, as pulpcore's `DOMAIN_ENABLED`.** `xhandler.domains.enabled` (`XHANDLER_DOMAINS_ENABLED`) is `false` by default: the installation is single-tenant and everything lives in the **default domain**, named `default`, which every installation has (V3 migration; checked at startup like pulp's `get_default_domain`). With domains disabled the API has no domain segment, as pulp's `find_api_root`: `/xhandler/api/v1/…`; a path that names a domain is a 404. Creating domains is still allowed (pulp's viewset has no such check). Multi-tenant deployments (the SaaS, the e2e stacks) set it to `true`; dev mode and the tests do too. `GET /xhandler/api/v1/status` reports it as `domain_enabled`. The default domain can't be updated, deleted or migrated (400 with pulp's list body, e.g. `["El dominio predeterminado no se puede modificar."]`); its labels can change (pulp's LabelsMixin doesn't check it). It uses the installation's storage, shown with values from the configuration as pulp shows its default domain's.
  - **Resource shape, as pulpcore's DomainSerializer.** `xh_href` (`/xhandler/default/api/v1/domains/<pk>/`, by pk, under the default domain as pulp renders it; with domains disabled `/xhandler/api/v1/domains/<pk>/`), `prn` (`prn:xhandler.domain:<uuid>`), `xh_created`, `xh_last_updated`, `name`, `description`, `xh_labels`, `storage_class`, `storage_settings`, `redirect_to_object_storage`. The list and the detail answer the same; there is no status (pulp has none) and the caller's permissions come from `…/domains/{pk}/my_permissions`. Unknown body fields are a 400 `{"field": ["Campo inesperado."]}` (pulp's ValidateFieldsMixin).
  - **Storage per domain, as pulpcore's `storage_class`/`storage_settings`.** Classes `xhandler.storage.FileSystem` (`location`, `base_url`, `file_permissions_mode`, `directory_permissions_mode`), `xhandler.storage.S3` (`access_key`, `secret_key`, `bucket_name`, `region_name`, `endpoint_url`, `querystring_auth`, `querystring_expire`) and `xhandler.storage.Azure` (`account_name`, `account_key`, `azure_container`, `azure_ssl`, `endpoint_suffix`, `connection_string`, `expiration_secs`, `timeout`), pulp's names and defaults for the settings this app's stores honour (any other key: "Campo inesperado"). `storage_class` is required on create, as pulp's. Write-only settings (S3 keys, Azure account and key, the connection string) are sealed with the `SecretBox` (context `domain-storage:<id>`), never logged or returned, and shown only in `storage_settings.hidden_fields` (`[{name, is_set}]`, pulp's HiddenFieldsMixin); they are re-wrapped by key rotation and travel sealed in a task's arguments. On update with the same class the settings merge over the stored ones (pulp's StorageSettingsSerializer), so an omitted secret stays; another class replaces them. The backend is built and tried before it is accepted (pulp's `_validate_storage_backend`: a FileSystem directory must be writable, an S3 bucket must answer a ListObjectsV2, an Azure container must exist); errors are 400 on `storage_settings`. A FileSystem `location` is accepted as given, as pulp's. Remote endpoints (S3, Azure) also follow the egress rules (§16): this app's network policy, not a difference in the domain model. Settings live in `domain_storage` (one row per domain; none: the installation's storage); the file router reads them through the SECURITY DEFINER `domain_storage_of` and caches each domain's store for `xhandler.storage.domain-cache-ttl` (5 s), like pulp's `storages` cache.
  - **Migrate, as pulpcore's `POST /domains/migrate/`.** `POST /xhandler/{domain}/api/v1/domains/migrate` {storage_class, storage_settings} (`change_domain`; acts on the request's domain; the default domain is a 400) validates the target and answers `202 {task}`. The task holds the domain exclusively (its other tasks, SUNAT sending included, wait, as pulp's exclusive domain lock), copies every object under the domain's prefix the target lacks, again until a pass finds nothing new (content-addressed: same key, same bytes), switches the domain's storage, and after other pods' cached routes expire copies once more what they still wrote to the old storage. The old files stay, as pulp's. A failed migrate task leaves the domain on its old storage.
  - **`redirect_to_object_storage`, as pulpcore's** (default true): with its own S3 or Azure storage, file downloads (document files, receptions, reports, SIRE files, export parts, the buyer's public link) answer `302` to a presigned GET (S3: `querystring_expire` seconds; Azure: a service SAS valid `expiration_secs`, 3600 by default), with the file's name and type; otherwise, and always for the installation's storage (which may be private to the cluster), the API streams the file. pulpcore's other content-app settings (`hide_guarded_distributions`, `default_content_guard`) don't apply: xhandler has no distributions or content guards.
  - A domain has a `uuid` pk, which every table and row-level security use, and a **name**: a slug (`^[-a-zA-Z0-9_]+$`, at most 50 characters, case-sensitive) unique on the platform, not `api` nor `content` (any case), as pulpcore's. The free text shown beside it is the optional `description`.
  - **Paths.** The domain's name prefixes the API, as pulpcore's: `/xhandler/{domain}/api/v1/…`. Each request resolves the name to the pk once (`DomainAccess.idOf`, the `SECURITY DEFINER` function `domain_id_by_name`; an unknown domain is a 404, as pulp's DomainMiddleware) before row-level security is set. The domains resource is listed from any domain's prefix (the list ignores it) and addresses a domain by pk.
  - **Update, as pulpcore's AsyncUpdateMixin.** `PUT`/`PATCH /xhandler/default/api/v1/domains/{pk}` (`change_domain`) validates in the request (name format and uniqueness, labels, storage) and answers `202 {task}` with a `domains.update` task in the request's domain (the domain reserved exclusively) that applies it; nothing to change answers `200` with the domain. A rename makes the old name stop resolving at once; it is free for others.
  - **Labels**, as pulpcore's pulp_labels: `xh_labels`, keys of letters, digits, underscores, spaces, hyphens and dots, values without parentheses (400 otherwise). Set on create and update, or one by one with `POST …/domains/{pk}/set_label {key, value}` and `POST …/domains/{pk}/unset_label {key}` (`201` with the label; unsetting one that isn't set is a 400).
  - **The list**, as pulpcore's: `GET /xhandler/{domain}/api/v1/domains` answers a page (`count`, `next`, `previous`, `results`) of the domains the caller may view (scoped by `xhandler.view_domain`), filtered in SQL by `name` and its lookups (`__iexact`, `__in`, `__contains`, `__icontains`, `__startswith`, `__istartswith`, `__regex`, `__iregex`), `xh_label_select` (pulp's syntax: `key`, `!key`, `key=value`, `key!=value`, `key~text`, comma-separated), `xh_id__in`, `xh_href__in`, `prn__in` and `q` (those filters combined with `NOT`, `AND`, `OR` and parentheses, complexity at most 8, as pulp's ExpressionFilter), sorted by `ordering` (`name`, `description`, `xh_created`, `xh_last_updated`, `pk`; `-` for descending; newest first by default, always ending with `-xh_created` as pulp's StableOrderingFilter). Every response honours `fields`/`exclude_fields` (pulp's drf_queryfields).
  - **Status inside each domain**, as pulpcore's `/pulp/{domain}/api/v3/status/`: `GET /xhandler/{domain}/api/v1/status` answers `/xhandler/api/v1/status`'s body, public as pulp's; an unknown domain is a 404.
  - **Delete, as pulpcore's AsyncRemoveMixin**: always a task (§13).
  - **Orphan cleanup, as pulpcore's `orphans/cleanup/`**: not yet (a later enhancement); a company deletion removes the files only that company used.
  - Every business table has `domain_id`, and it is part of every domain-scoped uniqueness rule.
- **One RUC, one verified company.** SUNAT numbering is unique per RUC, so a RUC is *claimed* once on the platform per environment: a global partial unique index on `company(ruc, sunat_env) WHERE active AND ruc_verified_at IS NOT NULL`.
  - Typing a RUC claims nothing. Unverified duplicates are allowed, so nobody can squat a RUC by registering it first.
  - Verification proves ownership and claims the RUC: a successful SUNAT SOL login (`POST …/companies/{id}/verify`), limited to 5 failures per RUC per hour across domains, so the platform is no password-guessing oracle against SUNAT. The company's SOL user, which must start with its RUC, asks SUNAT production's consult service about one of the company's own numbers. Any answer other than an authentication error (0101–0106, 0110–0113, 0154) proves the credentials work for that RUC. A matching RUC in an uploaded certificate is only informative, because anyone can create a self-signed certificate with any RUC. Checking the chain against the CAs SUNAT accepts may become a second proof later.
  - Moving a company to another domain is an explicit transfer, never a second registration.
- **Row-level security mechanics.**
  - **The app never holds owner or superuser rights.** In production it logs in as a non-owner role that is a member of `xhandler_app` (NOSUPERUSER, NOBYPASSRLS); migrations run with separate owner credentials (`quarkus.flyway.username/password` or a migration job). `DatabaseRoleCheck` refuses to start otherwise. In dev and tests the login is a superuser, and the pool interceptor runs every connection as `xhandler_app` (`SET ROLE`).
  - Every domain table has `ENABLE ROW LEVEL SECURITY`, without `FORCE`: the owner is never the app, and the owner-run `SECURITY DEFINER` lookups must see all rows.
  - The domain is set with `set_config('app.domain_id', …, true)` inside each transaction (`DomainAccess`), never per session, so it can't leak across pooled connections. A missing setting matches no rows.
  - Cross-domain work goes only through narrow `SECURITY DEFINER` functions (`search_path` pinned, EXECUTE revoked from PUBLIC): permission lookups (`domain_permissions`, `domains_of`), signup checks, the domain list for platform jobs; later the job unblocker, schedules and public capability-link lookups.
  - Hibernate's domain discriminator sits on top as a second layer.
  - Tests deliberately try to cross domains, including with the setting missing.
- **Deletion, as pulpcore.** A company is deleted for good with all its data, as pulpcore deletes a repository; a domain is deleted for good only once it has no companies (pulpcore refuses to delete a domain while repositories remain), §13. Retention policies are a later enhancement.
  - `DELETE …/companies/{id}` (`delete_company`, admins) answers `202 {task}` (`companies.delete`, in the domain, the company as its exclusive resource). It is refused with `409 company_busy` while a document of the company waits for SUNAT (`pending_send`, `in_progress`, `unknown`, `voiding`) or a task about one of its documents, reports or SIRE periods is waiting or running. It takes the company row lock, so it waits for running emits; once it commits the company is gone for every endpoint (`deleted_at`) and its RUC claim is released (`active` false). The job deletes, in one transaction, its documents with every row hanging from them (events, files, deliveries, access links, notifications, signature log, conformity), then every row of every table with a `company_id` (receptions, reports, drafts, series, daily counters, credentials, signing keys, catalog entries, adapter tokens, PSE authorizations, SIRE periods and notices) and the company (the SECURITY DEFINER `purge_company`, in as many passes as foreign keys need); then the files only it referenced (files are content-addressed per domain: a key another row still uses stays) and its private keys in the vault. A crash after the rows commit leaves orphan files at worst. An hourly `operations.recover` job enqueues again every deletion whose job is gone (a deleted company, a deleting domain) and every storage migration whose job is gone.
  - `POST …/companies/{id}/deactivate` and `…/activate` (`change_company`): a deactivated company (`active: false`) refuses every emit (`409 company_inactive`: API, drafts, UBL uploads, adapters) and releases its RUC claim; its documents stay readable and keep going to SUNAT. Reactivating is refused with `409 ruc_claimed` when another company verified the same RUC meanwhile.
- **Identity.** Keycloak owns identities (people with 2FA, stronger authentication for platform operators; machine clients with OAuth2 client credentials). The API only accepts tokens whose audience includes `xhandler-service` (hack/keycloak/README.md).
  - **Users are mirrored.** On every authenticated `/api/` request (`UserSyncFilter`) the caller is upserted into `app_user` by (`kind`, `subject`): a person (`user`, token `sub`) or a machine client (`client`, its client id). A token counts as a machine client only when `client_id` = `azp` and the username is `service-account-<azp>`; its username is `service-account-<azp>`, a person's is `preferred_username` (a person can't take a `service-account-` name). Email and names are refreshed when they change, `last_login` at most every 5 minutes. When a new (`kind`, `subject`) arrives with a username another row holds (the Keycloak identity was deleted and recreated), that row is moved aside in the same statement: renamed `username~<first 8 characters of its id>`, deactivated and its email cleared, so it no longer matches lookups or blocks the new row; its group memberships and role assignments stay with it, never transferred. No job cleans these rows up. xhandler never creates or deletes users; it can deactivate one (`is_active`), and a deactivated user gets `403 user_inactive` ("Tu usuario está desactivado.") on every `/api/v1` call except the public ones.
  - **Creating domains**, as pulpcore's `core.add_domain` (domains enabled): `POST /xhandler/{domain}/api/v1/domains` needs the global permission `xhandler.add_domain` (`403` otherwise), held through the locked role `xhandler.domain_creator`, assigned globally by a platform administrator (who holds every global permission); the creator becomes the domain's owner. Every new company starts on the SUNAT fake (§26.2). There is no self-service signup.
- **Permissions (pulpcore's RBAC).** Access is pulpcore's role-based model, copied: **permissions** (each about one model, its content type) are grouped into **roles**, and roles are assigned to **users** and **groups** **globally** (the whole model), **on a domain** (the domain's objects: every model but the domain itself and the platform's users, groups and roles) or **on one object** (`content_type` + `object_id`, pulp's `content_object`); a domain and an object are mutually exclusive. The IAM tables (`app_user`, `app_group`, `group_user`, `permission`, `role`, `role_permission`, `user_role`, `group_role`, `access_policy`) are global: no `domain_id` column of their own, no row-level security. Checks follow pulp's `ObjectRolePermissionBackend` (`security/Rbac`), and the **superuser** — the Keycloak realm role `platform-admin` — holds every permission, in every domain.
  - **The catalog** is the `Permission` enum: codenames `xhandler.<action>_<model>` (`xhandler.view_company`, `xhandler.emit_document`, `xhandler.view_senderdomain`, …), a Spanish description and its model (`domain`, `company`, `document`, `draft`, `report`, `reception`, `sire`, `catalog`, `webhook`, `senderdomain`, `emailsuppression`, `notification`, `task`, `group`). `GET …/permissions` lists it with `content_type`.
  - **Access policies** (pulp's `AccessPolicyFromDB`): every resource class is a viewset with a `DEFAULT_ACCESS_POLICY` (`security/policy/DefaultAccessPolicies`): statements `{action, principal, effect, condition}` by action (the resource method), conditions `has_model_perms`, `has_domain_perms`, `has_obj_perms`, `has_model_or_domain_perms`, `has_model_or_obj_perms`, `has_model_or_domain_or_obj_perms`, creation hooks (`add_roles_for_object_creator`, `add_roles_for_users`, `add_roles_for_groups`) and queryset scoping. They are synced into `access_policy` at startup unless `customized`, read from there (refreshed every 10 seconds) and enforced before each method runs; no allowing statement is 403, a viewset without policy is superuser-only (pulp's fallback). Lists of domains, companies, tasks and groups are scoped (`get_objects_for_user`): everything with the view permission on the model or the domain, else the objects with it on the object; outside the scope a detail is 404. A path naming an unknown domain is 404; in a known domain where the caller may do nothing, actions and policy-gated lists answer 403 and scoped lists (domains, companies, tasks, groups) an empty page, as pulp. Row-level security stays underneath as a second wall. Administrators manage the policies through pulp's AccessPolicy API (`…/access_policies/`: list, update — which marks it customized —, `reset`; superuser-only), in drf-access-policy's statement grammar (principals `*`, `authenticated`, `anonymous`, `admin`, `group:<name>`, `id:<user>`; actions, principals and conditions as one string or a list). pulp's RolesMixin (`list_roles`, `add_role`, `remove_role` with NestedRole's validation, object-level `my_permissions`) is on domains, tasks and groups, gated by `manage_roles_<model>`, so a domain owner hands out `domain_owner`/`domain_viewer` on their domain. `GET {domain}/api/v1/domains/my_permissions/` answers the caller's effective permissions in the request's domain even without `view_domain`. A task purge deletes only the tasks its dispatcher may delete (`delete_task`).
  - **Locked roles**, as each pulp viewset's `LOCKED_ROLES`: `xhandler.domain_creator` (`add_domain`), `xhandler.domain_owner` (view, change, delete and manage_roles on a domain), `xhandler.domain_viewer`; for the domain's models `<model>_creator` / `<model>_owner` / `<model>_viewer` (company, document, draft, report, reception, sire, catalog, webhook, senderdomain, emailsuppression, notification), `task_owner`, `task_viewer`, `task_user_dispatcher`, and `group_creator` / `group_owner` / `group_viewer`. `PermissionSync` (pulp's `adjust_roles`) upserts the catalog (with content types) and the locked roles at startup under an advisory lock; locked roles can't be changed or deleted (`403`, "El rol está bloqueado."); the `xhandler.` prefix is reserved for them. V10 mapped the former level-based roles: a domain owner became `domain_owner` on the Domain object plus every `<model>_owner` and `company_creator` on the domain; an admin `domain_viewer` on the Domain plus the same; an operator `domain_viewer` plus the operating models' owners and the others' viewers; a viewer `domain_viewer` plus every viewer; `iam_admin` and `iam_viewer` were dropped (users, roles and assignments are the superuser's).
  - **Custom roles** are any set of catalog permissions (unknown ones refused; names unique). Deleting one deletes its assignments.
  - **Creation hooks**: creating a domain makes its creator `domain_owner` **on the Domain object** (working inside it takes domain-level roles, which the superuser assigns, as pulp); creating a company gives `company_owner` on it, a group `group_owner` on it; dispatching a task gives `task_owner` and `task_user_dispatcher` on it.
  - **Assigning roles**: `GET|POST /users/{id}/roles/`, `GET|DELETE /users/{id}/roles/{assignment}/` and the same under `/groups/{id}/roles/` (pulp's UserRole/GroupRole; superuser only): `{role, content_object | content_object_prn, domain}` (hrefs or PRNs), pulp's validation — mutually exclusive object and domain; a role on an object must carry a permission on its model, a role on a domain one on a domain-scoped model; an assignment exists once (400) — and filters `role`, `role__in`, `role__contains`, `role__icontains`, `role__startswith`, `content_object`, `domain` (`null` for none), `ordering`. There are no escalation or last-owner guards (pulp has neither) and no per-domain role endpoints; `GET /domains/{name}/my_permissions` answers the caller's permissions in a domain (global, domain-level and on the Domain object).
  - Role changes on a domain are audited on the domain (`role.assigned`, `role.removed`); changes to users, groups, roles and global assignments go to the platform audit logger (`xhandler.audit.platform`, §16).
- **Keys.**
  - The HSM is reached through PKCS#11 (SunPKCS11 in Java).
  - The platform's PSE key is a separate, permanent HSM object.
  - **Domain keys are wrapped**, so thousands of domains don't hit HSM object limits and costs:
    - at import, the private key is wrapped under an HSM master key and stored as ciphertext;
    - at signing time, it is unwrapped into a session-only object inside the HSM.

    The key is only ever in clear text inside the HSM.
  - At import, the .pfx and its password pass through application memory once. They are never logged or stored, and the buffers are cleared.
  - Development and CI use SoftHSM.
  - Every signature is logged: who, document, key, time.
  - PKCS#11 keys are created sensitive and non-extractable. Master keys are created out of band and must exist at startup. Replaced signing keys are deleted from the vault after the change commits, and a key from a rolled-back upload is deleted too.
  - `finalize` verifies the HSM signature against the certificate (R1), and import checks that the key matches the certificate.
- **Secrets** (SOL, GRE and SIRE credentials, SMTP passwords, lookup tokens).
  - Each secret is encrypted with its own data key, which is wrapped by a master key. Master keys live in the HSM.
  - Decryption tries every active master key, and the superuser endpoint `keys/rotate` (§15) re-wraps data keys without downtime, row-locked against concurrent updates, including deleted domains and replaced keys.
  - The credential's identity (id, domain, company, kind) is AES-GCM associated data, so a ciphertext only opens in its own row.
- **Contract.** The domain contract includes the data processing agreement, the sub-processor list, and the clause authorizing the platform to sign on the domain's behalf (§3.4).

---

## 7. Data model (PostgreSQL)

Every table has:

- `id` (UUIDv7);
- `domain_id` (except platform tables);
- `created_at` and `updated_at`.

Editable configuration and catalog rows also have `deleted_at` (soft delete). Issued documents, their events, files and deliveries are never deleted: no `deleted_at`, and there are no partial unique indexes on deletion.

```
domain            id, name, description, labels, redirect_to_object_storage (storage in domain_storage)
company           id, domain_id, ruc, razon_social, nombre_comercial, direccion(...), email,
                  logo_ref, firmante_*, sunat_env (beta|production), emission_mode
                  (software|pse),
                  cuenta_detracciones, es_agente_percepcion, es_agente_retencion,
                  pdf_template_*, pdf_options (json), email_* settings, lookup_provider,
                  delivered_on_emit_default, ruc_verified_at, switching (bool), active,
                  libro_reclamaciones_url   -- the issuer's own, shown in the buyer portal (§12)
                  UNIQUE(ruc, sunat_env) WHERE active          -- global, across domains (§6)
sending_hold      id, domain_id, company_id? (null = the whole domain), created_by -- a pause of the
                  sending to SUNAT, its own resource (`{root}{domain}/api/v1/sending-holds/`: list
                  and detail with view_sendinghold, through sendinghold_viewer, which V13 gives
                  whoever holds a company role on the domain; create with
                  add_sendinghold and delete with delete_sendinghold, which only the locked role
                  sendinghold_owner and the superuser hold); the reconciler sends nothing it covers
notification_setting domain_id, notification_email -- the notification address, off the domain
exporter          id, domain_id, name (unique in the domain) -- pulpcore's Exporter; domain_export
                  rows (its exports) hang from it
credential        id, owner_type (company|platform), owner_id?, kind (sol|gre|sire|validity|
                  smtp|lookup), secret (envelope-encrypted), pool (platform SOL pool)
signing_key       id, owner (company|platform_pse), hsm_label | wrapped_key,
                  subject, ruc, valid_from, valid_until, status
pse_authorization id, company_id, authorized_at, evidence_ref, approved_at/by, revoked_at
series            id, company_id, sunat_env, tipo_comprobante, serie, next_number, is_default,
                  active, device_id?, UNIQUE(company_id, sunat_env, tipo_comprobante, serie)
daily_counter     company_id, sunat_env, kind (RC|RA|RR), day (America/Lima), next_number
catalog_entry     id, company_id, kind (customer|product|vehicle|driver|address), key, data (json),
                  device_id?, deleted_at       -- optional catalogs (§17), one table typed by kind
document          id, company_id, sunat_env, origin (api|adapter|reception|summary),
                  tipo_comprobante, serie, numero, fecha_emision, deadline_at,
                  customer snapshot, moneda, tipo_cambio, total, status, status_before_voiding,
                  sunat_code, sunat_description, sunat_notes (json), ticket, digest_value,
                  input_ref, enriched_ref (S3), affected_document_id, voided_by_document_id, summary_document_id,
                  endpoint, hold_reason (null|needs_attention|operator),
                  delivered_at, delivered_source (service|client), attempts, next_attempt_at,
                  send_started_at, first_sent_at, cdr_received_at, reversal_communicated_at,
                  labels (json), device_id?,  -- partitioned by issue year (§25)
                  UNIQUE(company_id, sunat_env, tipo_comprobante, serie, numero)
document_draft    id, company_id, kind, tipo_comprobante, serie?, spec (json, no number), labels,
                  status (draft|issued), version, document_id?, created_by, deleted_at
                                                                  -- manual issuing (§11.10)
document_file     document_id, kind (xml_signed|cdr_zip|pdf|input), storage_key, sha256, size
document_event    document_id, at, status, code, message, actor, correlation_id   -- timeline/audit
delivery          document_id, channel, recipient, at, result
access_token      document_id, token_hash, created_at, expires_at   -- buyer capability links (§12)
idempotency_key   domain_id, key, request_hash, response (json), created_at,
                  UNIQUE(domain_id, key)                          -- §11.1
conformity        document_id, state (pending|agreed|objected|silent_agreed), due_at, details
reception         id, company_id, supplier_ruc, tipo, serie, numero, validity_state, files
sire_period       company_id, register (rvie|rce), period, state, proposal_ref, ticket, submitted_at
sunat_endpoint    id, url, kind (bill|summary|consult|gre), breaker_state, breaker_until,
                  concurrency_cap, paused         -- written only by the reconciler (§24.2)
job, job_schedule, worker (§10)    webhook_subscription, webhook_delivery
```

### 7.1 Rules

- Issued documents never change. Only their status columns change, and corrections are new documents.
- Every status change writes a `document_event` carrying the request's `correlation_id`.
- Credentials can belong to the platform (`platform_credential`): the PSE SOL users (a pool) and the validity API. The platform's PSE key is a `platform_key` row pointing into the vault.
- A company's own SOL and GRE credentials are only ever sent to SUNAT production. Beta and the fake use SUNAT's public test user.

### 7.2 Ready for mobile sync

This follows xhandler-mobile's design §3.1:

- UUIDv7 ids and timestamps;
- soft deletes on editable rows;
- `device_id` on rows that are created once;
- files with sha256;
- series that can belong to a device.

Sync itself is not in v1.

---

## 8. Numbering

- Default series are created with each company:
  - `F001` factura, `B001` boleta;
  - `FC01`/`BC01` nota de crédito, `FD01`/`BD01` nota de débito;
  - `T001` GRE remitente, `V001` GRE transportista;
  - `P001` percepción, `R001` retención.

  Clients may choose another active series. POS integrations should use **one series per terminal**: this is common practice, and it removes contention on a shared series (see §11.1).
- A number is reserved inside the emit transaction (§11.1):
  `UPDATE series SET next_number = next_number + 1 WHERE … RETURNING next_number - 1`.
  The unique constraint on `document` is the backstop.
- RC/RA/RR are numbered `RC-YYYYMMDD-n` through `daily_counter`, with the same atomic update. The day is computed in America/Lima.
- **A number is consumed when its document commits.** From then on it stays used, even if SUNAT rejects the document.
  - If the transaction fails, the number is reissued.
  - The XML signed in that transaction was never sent; the signing log records it as discarded.
- Every company starts on the SUNAT fake (sandbox, §26.2). Switching environment (`POST …/companies/{id}/environment`: fake → beta → production) is the gate:
  1. the switch locks the company row (`FOR UPDATE`); every emit holds it `FOR SHARE`, so running emits finish first and new ones wait;
  2. series are per environment, so the new environment gets its default series and numbering starts there, while the old environment's documents stay as they are (read-only history) and their pending attempts finish in their own environment;
  3. production needs a verified RUC (§6), a valid certificate and SOL credentials.

  No `switching` column is needed: the row lock is the gate.

---

## 9. Document lifecycle

### 9.1 Status

| Status | Meaning |
|---|---|
| `draft` | Being edited, no number (manual issuing in xhandler-ui). Drafts live in `document_draft`, not `document` (§11.10): a `document` row always has its number. |
| `pending_send` | Signed and stored; no definitive answer yet |
| `in_progress` | Ticket issued or answer 98; verification scheduled |
| `accepted` | CDR with code 0 and no notes |
| `accepted_with_observations` | Accepted with code ≥ 4000 or notes |
| `rejected` | Codes 2000–3999 |
| `exception` | A permanent error: a permanent SUNAT code (§9.2) or a local error |
| `unknown` | We don't know whether SUNAT has the document: crash during a send (§10.4) or a code xsender can't classify. SUNAT is consulted before anything else. |

Independently of status, `hold_reason` marks documents that need a person: `needs_attention` (repeated identical failures, still retried every 6 hours) or `operator` (held, not retried until released).
| `voiding` | RA/RC/RR sent, waiting for its result. The previous status is kept in `status_before_voiding`. |
| `voided` | Voiding accepted |

```
draft ─emit─▶ pending_send ─send─▶ accepted | accepted_with_observations | rejected | exception
                 ▲   │  ▲               ▲
   transient ────┘   │  └─ consult ── unknown (crash mid-send / unclassified code)
                     └─▶ in_progress ─┘ (verify ticket)
accepted* ─void─▶ voiding ─▶ voided
                     └── voiding rejected ─▶ back to status_before_voiding
```

### 9.2 Retries and definitive answers

- A document **may be sent to SUNAT more than once**; retries are required, and SUNAT is expected to fail (§24).
- Every SUNAT interaction for a document is serialized through the job system's exclusive `document:{id}` resource (§10.2).
- Each attempt is **fenced on the document** (§10.4): it re-reads the document after taking the resource, does nothing once a definitive answer exists, and writes its outcome only if `document.attempts` still matches.
- A retry always sends the **same signed XML bytes** from storage. The only exception is a summary whose ticket is lost and that SUNAT doesn't have; it gets a new RC number (§9.2.2).

#### 9.2.1 Outcomes

Codes are matched in this order:

| Outcome | Definitive? | Action |
|---|---|---|
| Accepted / accepted with observations | Yes | None; later attempts do nothing |
| Rejected (2000–3999) | Yes | None; the number stays used; "duplicate as new" is offered |
| 1033 "registrado previamente con otros datos" | Depends | Recover SUNAT's record (§9.2.2) and **compare it with our `digest_value`**. If they match: accepted. If they differ: `exception` "number collision" (e.g. the number was already used by a previous provider; onboarding sets each series' starting number, §8). Matched before the generic 99–1999 branch. |
| Voided | Yes | None |
| Transient SUNAT error (table below) | No | Retry with backoff |
| Permanent SUNAT error (table below) | Stops automatic retries | `exception`; the user fixes the cause; manual resend (with the same number) |
| **Failure after the request may have reached SUNAT** (timeout, connection reset mid-request, HTTP 5xx after sending, unexpected body, crash after `send_started_at`) | No | `unknown`: resolve the ambiguity first (§9.2.2), never resend blindly. The resolving attempt waits until `send_started_at` + SUNAT read timeout + margin, so a stale call can't still be in flight. |
| Failure before anything was sent (DNS, connection refused, TLS handshake) | No | Retry with backoff |
| Ticket answer 98 (in progress) | No | Check the ticket again later |
| Ticket answer 99 | — | The outcome is the code inside the returned CDR; classify that code, not "99" |

#### 9.2.2 Resolving ambiguity, per document type

SUNAT's consult service (`billConsultService`: `getStatus`/`getStatusCdr`) exists **only in production**. It answers with its own codes ("0001" accepted, "0002" rejected, "0011" doesn't exist, …), which xsender maps explicitly (R2) and never through the 99–1999 ranges.

| Document | Production | Beta |
|---|---|---|
| Factura and its notes | `getStatusCdr` → accepted (store the CDR) / rejected / "doesn't exist" → resend the same bytes | Resend the same bytes. Beta has no validity API, so a 1033 can't be checked: on the first attempt it is a number collision (beta's shared demo RUC is used by everyone), on a later attempt it is taken as our earlier send. Beta has no legal effect. |
| Boleta and its notes (sent individually) | Resend the same bytes; 1033 → validity API (`estadoCp`) + digest check, then accepted **without a CDR** (boletas get no `getStatusCdr` coverage) | Same |
| Summaries (RC/RA/RR) with a known ticket | Check the ticket | Same |
| Summaries with a lost ticket | Only once the ticket is known lost (0126/0127) or SUNAT had 6 hours to process the summary (until then: ask again hourly). Check each line through the validity API (`validaCDPcriterios`); any line SUNAT can't answer for, or `not_found` before 6 hours, means "ask again later", never a decision. Lines SUNAT already has are done (accepted or voided); RC lines it lacks go back to the D+5 fallback, which puts them in a **new** RC with a new number; voidings it didn't register put the original back in its previous status and tell the domain (the void is requested again). The summary ends in `exception` with `code_class = ticket_lost`. | No validity API: the summary needs attention |
| GRE (REST) | Query by document through the GRE API; resend the same bytes if absent | (no GRE beta) |

#### 9.2.3 SUNAT codes 99–1999 ("not processed")

- **Source.** SUNAT publishes these codes in the *CódigosRetorno* sheet of its CPE validation rules workbook (`AjustesValidacionesCPE vYYYYMMDD.xlsx`, cpe.sunat.gob.pe → Guías y manuales). Changes are logged in its *Control de Cambios* sheet. The current copy is v2026-02-12 (1,987 codes).
- **Where the classification lives.** In xhandler-rust (xsender), as data generated from that sheet, so the service, the CLI and mobile all classify the same way (§19, R2).
- **Unknown codes.** A code that isn't in the table: resolve the ambiguity first (§9.2.2). If the document is still not definitive, set `hold_reason = needs_attention` and alert, so the table gets updated.

| Class | Codes (v2026-02-12) | Meaning | Action |
|---|---|---|---|
| **Transient: SUNAT system** | 0100, 0109, 0130–0138, 0200, 0201, 0253, 0254 | "El sistema no puede responder", authentication service down, storage, queue, database or batch failures on SUNAT's side | Retry with backoff; counts toward the endpoint's breaker |
| **Transient: constancia** | 0125, 0307 | SUNAT could not produce or return the receipt | Resolve via §9.2.2, then retry |
| **Transient: in process** | 0140 | "Existe un Documento igual en Proceso" | Wait, then resolve via §9.2.2; never resend in parallel |
| **Already registered** | 1033 | Registered before "con otros datos" | Digest comparison (above) |
| **Already final** | 1032 | Already reported, voided or rejected | Resolve via §9.2.2; definitive |
| **Route change** | 1079 | Boleta can only go in a resumen diario | Move it into the RC fallback (below) |
| **Ticket lost** | 0126, 0127 | Ticket not ours or doesn't exist | Lost-ticket path (§9.2.2) |
| **Permanent: credentials and authorization** | 0101–0106, 0110–0113, 0154, 1078, 1080, 1085, 1086 | Bad SOL user/password, inactive user, missing CPE profile, user must be secondary, PSE not authorized for the RUC, issuer not authorized for SEE-Del, wrong system (GRE), issuer without operating capacity (SSCO) | `exception`. Alert the domain: fix credentials, authorization or route. The issuer is blocked from sending until it's fixed. |
| **Permanent: package or file** | 0151–0161, 0202–0204, 0250–0252, 0300–0306 | ZIP or XML name, empty, corrupt or missing file, too many files, unzip failure, wrong method, schema directory or file not found (e.g. a wrong UBLVersionID), unparseable or unprocessable XML | `exception`. Most likely our bug; alert the platform. These fail every time with the same bytes, so retrying would loop. |
| **Permanent: document content** | 1001–1077, 1083 | Format and required-field errors in the XML | `exception`. Fix and resend with the same number. |
| **Permanent: references** | 0403, 0404, 1039, 1040 | Affected document missing or rejected; invalid note target | `exception` |
| **Not applicable** | 0400–0402, 1081, 1082, 1084 | Homologation test cases; utility-services channel; contingency | `exception` + alert |

The GRE REST API and SIRE have their own error codes, published in their manuals. They are classified the same way when R2 implements those clients.

#### 9.2.4 Retry rules

- Backoff steps are 1m, 5m, 15m, 1h, then hourly, with ±20% jitter. Retries are scheduled on the document (`next_attempt_at`), and the reconciler is the only component that turns due documents into attempts (§24). Jobs never schedule follow-up jobs.
- **No hot loops.** After 10 identical transient outcomes, or 24 hours without progress, the document gets `hold_reason = needs_attention` and an alert. **It keeps being retried, every 6 hours,** until it is definitive or someone acts on it. This keeps "always retryable" without hammering SUNAT with a request that keeps failing the same way.
- During an outage, the endpoint's circuit breaker stops attempts for all its documents (§24). Deadline alerts fire before the legal limit (§3.1).
- **Boletas past D+5.** A boleta still not accepted when D+5 (Lima) passes stops being sent individually.
  - A scheduled job groups such boletas by issue day into a resumen diario (RC, estado 1) and sends it before D+7. It only takes boletas SUNAT can't have: `pending_send` (or `exception` after 1079) with no attempt in flight; `unknown` ones are resolved first. Each RC is its own transaction (number reserved, then lines locked with `SKIP LOCKED`); lines whose RC can't be built are set aside (`summary_failed`, `needs_attention`) instead of blocking the group. A retried boleta past D+5 goes back to this job, never on its own.
  - Each boleta gets `summary_document_id` set and `next_attempt_at` cleared; from then on it follows the RC's outcome.

### 9.3 Guards

- **Delivery.** A document counts as delivered when:
  - the service delivered it (email, portal download);
  - the client attests it, with `delivered: true` on emit (the default comes from `company.delivered_on_emit_default`: false unless the company sets it, usually POS), or `POST /documents/{id}/delivered`.

  `delivered_source` records which of the two.
- **Voiding** is allowed only when all of these hold:
  - the document is `accepted`/`accepted_with_observations`;
  - it is within its deadline (§3.1, using `cdr_received_at` or `reversal_communicated_at` as the rule requires);
  - it is not delivered.

  The void request must also attest "not delivered". Otherwise the API returns 409 and suggests a nota de crédito.
- Status changes are conditional: `UPDATE document SET status = :new WHERE id = :id AND status IN (:allowed)`. If zero rows change, the API returns 409.
- A document already delivered that later ends up `rejected` raises a warning (webhook + email) listing who received it.

---

## 10. Tasks

pulpcore's tasking (`pulpcore/tasking/worker.py`, `tasks.py`, `models/task.py`), kept entirely in Postgres. Background work runs as **tasks** (the table and the internal code keep the older name `job`).

- **Every task belongs to a domain.** A request dispatches its task in the request's domain (pulp's `get_domain()`), so a domain operation requested under `/xhandler/default/api/v1/domains/{pk}/` runs in the default domain, where a rename can't move it; platform work (schedules, the reconciler's system tasks) runs in the default domain too.
- **Reservations are pulp's.** Model resources are PRNs (`prn:xhandler.domain:<uuid>`, `prn:xhandler.company:<uuid>`); other resources keep a free name (`document:<id>`, `sire:<id>`, `schedule:<name>`). A `shared:` prefix marks a shared reservation. Every task takes its domain's PRN as an implicit **shared** resource unless it reserves the domain exclusively (a trigger adds it to every row, whoever inserts it): a task exclusive on a domain (update, migrate, delete) waits for the domain's other tasks and blocks new ones.
- **The API is pulp's** (`/{domain}/api/v1/tasks/`, `xhandler.view_task`): the list with pulp's filters (`state`, `state__in`, `state__ne`, `name`, `name__contains`, `name__in`, `name__ne`, `logging_cid`, datetime bounds on `xh_created`, `started_at`, `finished_at`, `unblocked_at`, `reserved_resources[__in]`, `exclusive_resources[__in]`, `shared_resources[__in]`, `created_resources`, `xh_id__in`, `prn__in`, `ordering`, newest first), the task (`xh_href`, `prn` `prn:xhandler.task:<uuid>`, `xh_created`, `xh_last_updated`, `state`, `name`, `logging_cid`, `created_by`, times, `error` `{description, traceback, error_code}`, `worker` (always null, as pulp), `parent_task`, `child_tasks`, `created_resources` + `created_resource_prns`, `reserved_resources_record`, `result`, `xh_domain`), cancel by `PATCH {"state": "canceled"}` (`xhandler.change_task`; 200 once canceling or canceled, 409 with the task otherwise, 400 for another state), `DELETE` of a finished task (`xhandler.delete_task`; 409 while it runs) and `POST …/tasks/purge/` (`finished_before`, `states`) → `202 {task}`. Tasks are scoped by `xhandler.view_task`; whoever dispatched one holds `task_owner` and `task_user_dispatcher` on it (pulp's).
- **Every write that starts work answers `202 {"task": href}`** (pulp's OperationPostponedResponse): domain update, migrate and delete, company delete, exports, reports, SIRE proposals and replacements, document emails, task purge. What a task creates is in its `created_resources`. An update with nothing to change answers `200` with the object and dispatches nothing (pulp's AsyncUpdateMixin).
- **Task errors** carry an `error_code` only for known failures (`XHnnnn`, numbered after pulp's `PLPnnnn` where pulp has the same failure: `XH0000` internal error, `XH0007` domain protected, `XH0015` export error, `XH0029` protected resource).

### 10.1 Tables

```
job            id, seq bigserial (ordering), domain_id (never null), name,
               state (waiting|skipped|running|completed|failed|canceling|canceled),
               priority_class, run_at, unblocked_at?,
               reserved_resources text[] (exclusive, or shared: prefixed), credential_id?,
               attempt, args (json), result (json), error (json), worker, started_at,
               finished_at, correlation_id (logging_cid), created_resources (json),
               parent_task_id?, created_by? (the dispatching user)
job_schedule   name, job_name, interval, next_run_at, last_job_id
worker         name, role, last_heartbeat
```

Indexes:

- partial GIN on `reserved_resources WHERE state IN ('waiting','running')`;
- partial btree on `(priority_class, seq) WHERE state = 'waiting'`;
- partial btree on `(unblocked_at) WHERE state = 'waiting' AND unblocked_at IS NOT NULL`.

The task API is pulp's (above), so pulp-ui-2's task-reporting patterns apply to xhandler-ui (ADR 0007).

### 10.2 Resources

- **Exclusive `document:{id}`.** Taken by every attempt on that document: send, ticket check, consult or voiding.
  - A voiding job also takes `document:{id}` of every original it voids.
  - Attempts run one at a time, in `seq` order.
- **Credential slots (`credential_id`).** At most N running jobs per SUNAT credential.
  - Beta: N = 1.
  - Production: configurable. The value is an **assumption to measure**: SUNAT publishes no per-user limit.
  - PSE mode sends with a **pool** of platform SOL users, so the shared credential is not one global bottleneck.
- Endpoint health (breaker, concurrency cap) is enforced by the reconciler (§24.2), not here.

### 10.3 Unblocking and claiming

This is pulpcore's two-step design: a single "unblocker" decides what may run, and workers just claim.

**Unblocker.** At most one worker runs it at a time, under a global `pg_try_advisory_xact_lock(UNBLOCK)`. It runs on `NOTIFY xhandler_job_wakeup` and periodically. In one pass over incomplete jobs in `seq` order, it sets `unblocked_at` on a waiting job only when all of these hold:

- `run_at <= now()`. Jobs scheduled for later reserve nothing, so they never block.
- None of its exclusive resources is held, exclusively or shared, by a running task or an earlier due task, and none of its shared resources is held exclusively (FIFO per resource: a blocked task still reserves its resources for the ones behind it).
- Its credential has a free slot, counting running plus already-unblocked jobs.

The `job` table stays small (the reconciler creates attempts only up to capacity, §24.2), so this pass is cheap. Priority is by `priority_class`, then `seq`.

**Claim.** The worker first takes the job's session advisory lock with `pg_try_advisory_lock(job.id)`, on the pod's lock connection (§10.8), **before** the waiting → running compare-and-set, as pulpcore does:

```sql
SELECT id FROM job WHERE state = 'waiting' AND unblocked_at IS NOT NULL
ORDER BY priority_class, unblocked_at FOR UPDATE SKIP LOCKED LIMIT 1;
-- then pg_try_advisory_lock(id); if false, skip it
-- then UPDATE job SET state = 'running', worker = :me WHERE id = :id AND state = 'waiting'
```

### 10.4 Running, fencing and recovery

- **Document fencing.** At the start of an attempt, transaction 1 increments `document.attempts` (to n), records `send_started_at` and commits. The outcome is written in transaction 2 with `UPDATE document … WHERE id = :id AND attempts = :n`. A stale worker (paused or partitioned) that wakes up after a newer attempt has started finds `attempts ≠ n` and writes nothing. `job.attempt` fences only the job row.
- **Ownership.** While a job runs, its worker holds the job's session advisory lock on the pod's lock connection (§10.8).
- **Heartbeat on the lock connection.** As in pulpcore, the worker's heartbeat (`UPDATE worker SET last_heartbeat = now()`) runs **on the same connection that holds the job locks**, so a missing heartbeat always means the locks are gone too. If the lock connection breaks, the worker:
  1. stops claiming;
  2. lets in-flight SUNAT calls finish;
  3. writes their outcomes (still fenced on the document);
  4. exits the process, so Kubernetes restarts it.
- **Recovery.** A singleton under `WORKER_CLEANUP` fails every running job whose lock it can take (`pg_try_advisory_xact_lock(seq)` succeeds). A job's lock is taken before `start_job` commits and released only after `finish_job` commits (a worker that can't record the end keeps the lock), so a running job with a free lock is always orphaned, whatever its worker's heartbeat says. The lock connection sets server-side TCP keepalives (`tcp_keepalives_*`, `tcp_user_timeout`), so PostgreSQL drops a dead worker's session, and its locks, within about a minute. Their documents are never lost:
  - each stays non-definitive;
  - one that had `send_started_at` set moves to `unknown`;
  - the reconciler starts the next attempt when its `next_attempt_at` lease expires (§24.2). Recovery creates no jobs itself.
- Workers name themselves and sleep until `NOTIFY` (wake-up or `xhandler_job_cancel`).
- The state machine has no loops: `waiting → running → completed | failed`, plus `canceling → canceled` from waiting or running.
- Finished jobs are purged after a protection period. The permanent audit trail is `document_event`.

### 10.5 Priority classes

1. Unused (it was OSE forwarding, §1.4).
2. Document attempts (send, ticket check, ambiguity resolution, voiding). Within this class, the reconciler already orders by legal deadline (§24.2).
3. Webhooks and email.
4. Reports, SIRE, exports, purges.

### 10.6 Schedules

- The **reconciler** (§24.2): every few seconds, enqueue attempts for due non-definitive documents, up to capacity.
- Deadline alerts and the boleta D+5 → RC fallback.
- Certificate expiry (30 days ahead).
- Conformity polling.
- SIRE calendar.
- PSE rejected-rate report.
- Circuit-breaker probes (driven by the reconciler, §24.2).
- Job purge.

### 10.7 Guards summary

1. Exclusive `document:{id}` with FIFO, plus the definitive-answer check at the start of each job.
2. Credential slots (pooled for PSE).
3. Atomic counters for numbering (§8).
4. Conditional status updates (§9.3).
5. Document fencing on `attempts`, plus the reconciler lease; recovery goes through `unknown` (§10.4, §24.2).

The beta → production switch uses the company's `switching` gate (§8), not a job resource.

### 10.8 Concurrency and thread-safety rules

These rules apply pulpcore's tasking discipline to a multi-threaded JVM. Every PR touching jobs, documents or numbering is reviewed against them.

**Invariants (database)**

1. **Postgres is the only source of truth.**
   - No mutable state is shared across requests or jobs in memory.
   - The only in-memory state is immutable configuration and read-through caches (Caffeine) of data that may be stale without harm: catalogs, compiled schemas.
2. **Every state change is a compare-and-set** inside a transaction: `UPDATE … WHERE id = :id AND status IN (:allowed) [AND attempts = :n]`, which must change exactly one row. Nothing reads, decides in Java, and then writes without a row lock or this conditional.
3. **No remote call while holding row locks**, with one documented exception: the emit transaction (engine, HSM, S3; §11.1). SUNAT calls always follow three steps:
   1. transaction 1 records `send_started_at` and commits;
   2. call SUNAT, with no transaction open;
   3. transaction 2 writes the result with a compare-and-set.
4. **Lock ordering**, to prevent deadlocks: company → document draft → series/daily_counter → documents (sorted by id) → job rows. A draft issue locks its draft right after the company and keeps it to the end (§11.10); a draft edit or delete locks only the draft, so it waits for a running issue and can't deadlock with it. Advisory locks use the two-integer form `(namespace, key)`, with one namespace per purpose. They are never taken inside a row-lock section in any other order.
5. **Singleton activities** run under `pg_try_advisory_xact_lock(namespace, constant)`. If the lock isn't acquired, the activity is skipped, because another worker is doing it. This is the pulpcore model (`TASK_UNBLOCKING_LOCK`, `TASK_SCHEDULING_LOCK`, `TASK_METRICS_LOCK`, `WORKER_CLEANUP_LOCK`). Ours:
   - `UNBLOCK`;
   - `RECONCILE`;
   - `SCHEDULE_DISPATCH`;
   - `WORKER_CLEANUP`;
   - `METRICS`;
   - `RETENTION_PURGE`.
6. **Job ownership.**
   - Only the worker holding a job's session advisory lock may move it from `running` to a final state.
   - `canceling` may be set by anyone, without the lock (as in pulpcore), and is signalled with `NOTIFY xhandler_job_cancel`.
   - The running worker checks for cancellation at safe points. **It never abandons a SUNAT call after `send_started_at`**: it finishes, records the result, then honors the cancellation.
7. **Idempotent handlers.** Every job handler can safely run again from the start: it re-reads state, resends the same bytes, and writes results with a compare-and-set. Fencing with `attempt` makes a stale run harmless (§10.4).

**Connections**

- Each worker pod has one **lock connection**. It holds the session advisory locks of all jobs currently running in that pod, and it is never returned to the pool. Calls on it are serialized by a single mutex-guarded component.
- Only **non-blocking** `pg_try_advisory_*` calls are allowed on the lock connection. A blocking call would stall every job behind the mutex, and Postgres's deadlock detector can't see waits that span the pool and the lock connection.
- The worker's **heartbeat runs on the lock connection** (§10.4). So a live heartbeat proves the locks are held, and a lost connection stops the heartbeat and makes recovery possible.
- If the lock connection breaks, the locks are gone. The worker stops claiming, lets in-flight calls finish, writes their outcomes (fenced on `document.attempts`), and exits (§10.4).
- The lock and listener connections are direct to Postgres. They never go through a transaction-pooling proxy such as PgBouncer.
- A separate dedicated **listener connection** handles `LISTEN`/`NOTIFY`.
- The pool size covers concurrent jobs, concurrent requests and headroom; the lock and listener connections are outside it. An emit holds two connections at once (its transaction and the signature log), so `PoolSizeCheck` refuses to start unless `max-size ≥ 2 × emit permits + job slots + 8`. Waits on a series row are bounded by `lock_timeout` (`xhandler.emit.lock-timeout`), answered with 503.

**Threads (Quarkus / Java)**

- HTTP requests run on virtual threads. **JNI calls pin virtual threads** (SunPKCS11/HSM), so HSM calls run on a bounded platform-thread executor sized to the HSM session pool. Emits take a permit from a bounded semaphore, and connection-pool acquisition has a timeout, so a slow HSM degrades emits only, not reads.
- Jobs run on a bounded executor with N slots per worker pod. N is configured, and the unblocker never hands out more work than slots exist.
- CDI beans are stateless (`@ApplicationScoped` with no mutable fields). Data passed between components is immutable (Java records).
- Hibernate sessions and entities never cross threads or transactions; IDs are passed instead.
- Objects that are not thread-safe are never shared:
  - XML: `javax.xml.validation.Validator`, `DocumentBuilder`, `Transformer`, StAX readers. Their compiled factories (`Schema`, `Templates`) are thread-safe and shared.
  - JCA `Signature` and `Cipher` instances.
  - PKCS#11 sessions come from a bounded HSM session pool, one thread per session at a time.
- The engine client (REST client over Vert.x) is shared and thread-safe. The engine itself is stateless: Rust holds no global mutable state, and its template and catalog statics are immutable.
- Timeouts everywhere: database statement timeout, engine call timeout, HSM timeout, SUNAT connect and read timeouts. Nothing waits forever while holding a slot. **Timeouts nest outward:**
  - SUNAT call (xsender: 120 s);
  - < app → engine read timeout (130 s);
  - < app shutdown timeout (135 s);
  - < pod termination grace period (150 s).

  So no layer gives up on, or kills, a send that an inner layer may still complete.

**Verification**

- Static checks: Error Prone, plus a rule banning mutable fields in application-scoped beans.
- Property-based tests of the unblocker: random job and resource mixes; assert no overlap, FIFO per resource, slot limits and no starvation.
- Concurrency integration tests with real Postgres:
  - N threads emitting on one series give no duplicate or skipped numbers;
  - concurrent void and send on one document stay serialized;
  - concurrent idempotent retries produce one document.
- Chaos tests: kill workers or the lock connection mid-SUNAT-call, pause workers past the heartbeat window, and assert no duplicate sends and that recovery goes through `unknown` (§15.2).

### 10.9 Why not Redis

- pulpcore's Redis worker exists for hosted-scale database load.
- Its changelog shows lock leaks, orphaned and stale locks, stalls and FIFO bugs, because state lives in Postgres while locks live in Redis.
- Our throughput is bounded by SUNAT's latency, and Postgres is enough.
- Redis may be added to xhandler-service later only if a metric demands it (shared rate limits, queue load on the database).

---

## 11. Flows

### 11.1 Emit (software and PSE)

`POST /xhandler/{domain}/api/v1/companies/{company}/documents` with `{document: {kind, spec}, serie?, delivered?, labels?}` and an `Idempotency-Key` header. The service fills the issuer from the company and the number from the series (an explicit `serie`, the serie part of `spec.serie_numero`, or the default series; notes pick the F or B family of the document they affect). Summaries are never emitted by clients.

1. **Idempotency.** Insert `(domain_id, key, request_hash)` into `idempotency_key`, in its own committed transaction so concurrent retries see it.
   - On conflict with the same hash and a stored response: return that response.
   - On conflict while the first request is still running: 409. A key left running by a crashed process is taken over after two minutes. Every claim has its own token: `complete` and `abandon` only touch their own claim, so a request that outlives a takeover rolls back instead of creating a duplicate, and can't free the new owner's key.
   - The request hash is over canonical JSON (keys sorted). The stored response omits the buyer link (its token is never stored); a replay gets everything else.
   - On conflict with a different hash: 400.
   - A request that fails deletes its key, so the client can retry. Keys are purged after 24 hours.
2. **One short transaction** (an emit permit from a bounded semaphore is taken first; pool acquisition has a timeout):
   1. reserve the number (§8);
   2. `engine build` with the real number, then `engine validate` (XSD + rules). On errors: roll back (no number is consumed, since numbers are consumed only on commit) and return 400 with SUNAT codes;
   3. `sign/prepare`, then the HSM signs the digest (domain key in software mode, platform PSE key in PSE mode), then `sign/finalize`. HSM calls run on a **bounded platform-thread executor** sized to the HSM session pool, because SunPKCS11 is JNI and would pin virtual threads;
   4. upload the signed XML to S3. It is content-addressed, so an orphan left by a rolled-back transaction is harmless and purged later. `input_json` and `enriched_json` are stored the same way (§25). The signature is written to `signature_log` in its own transaction: if the emit then rolls back, the entry's document id matches no document, which marks the signature discarded (§8);
   5. insert `document` (`pending_send`, `next_attempt_at = now()`), `document_file` and the stored idempotency response, then `NOTIFY xhandler_reconcile`;
   6. commit.

   The series row stays locked for the engine call, the HSM call and the S3 upload, so emits on one series run one at a time. One series per POS terminal (§8) keeps that off the critical path. Per-series throughput is a measured SLO. If measurements show the S3 upload dominates, the fallback is to store the signed XML in Postgres within the transaction and copy it to S3 asynchronously.
4. Reply `201` with id, serie-número, digest/QR data, the buyer access link and the status.

Emit never creates jobs. The reconciler sends the document (§24.2), usually within a second.

### 11.2 Send

- The reconciler leases the document and creates an attempt (§24.2).
- The worker holds `document:{id}` and a credential slot. It re-reads the document, increments `attempts` and records `send_started_at` (transaction 1), then sends to SUNAT:
  - SOAP for comprobantes and summaries;
  - GRE over REST.
- Transaction 2, fenced on `attempts`, applies §9.2:
  - sets `first_sent_at` and `cdr_received_at`;
  - writes events and emits webhooks;
  - for a non-definitive outcome, sets `next_attempt_at` (backoff, ticket check or ambiguity resolution).

### 11.3 Voiding

`POST …/documents/{id}/void` with `{motivo, not_delivered: true, reversal_communicated_at?}` answers `202` with the voiding document. Each request creates its own RA or RC (several per day are allowed). RRs are cumulative: a later RR of the same type and day replaces the earlier one at SUNAT (RS 117-2017 art. 38), so each RR repeats that day's reversals of the same type and issue date. The voiding follows the original's route (an RA for a factura sent directly goes directly), whatever the company's route now. The 2027 windows apply: RA and RC estado 3 up to the 7th calendar day after the document's issue date; RR up to the 7th day after the reversal was communicated (required for percepciones and retenciones). GRE can only be voided in SOL (409).

1. `POST /documents/{id}/void` checks the §9.3 guards.
2. It builds the RA, RC (estado 3) or RR line and numbers it from `daily_counter`.
3. It moves the original(s) to `voiding`, saving `status_before_voiding`, with one conditional update after the summary is built (lock order: company → daily counter → documents). If the original changed meanwhile, the whole transaction rolls back and the summary's number is not consumed.
4. It sets the voiding document's `next_attempt_at = now()`. The reconciler creates its attempts, and each attempt holds `document:{voiding_id}` and `document:{original}` for every original.
5. Outcome:
   - voiding accepted: originals move to `voided`;
   - voiding rejected: originals return to `status_before_voiding`, and the user is told;
   - voiding in `exception` (credentials, a permanent code): not a rejection. The RA/RC/RR can be fixed and resent, so the originals stay in `voiding`; the user may cancel the void instead (`POST …/documents/{id}/void/cancel`).

### 11.5 Supplier reception

`POST …/receptions` takes XML plus optional files, all treated as untrusted input (size caps; the engine refuses DTDs). The document must be addressed to the company (the buyer's RUC). It is checked with SUNAT's validity API (`validaCDPcriterios`, with the company's SOL user or the platform's validity credential; the SUNAT call runs outside any transaction), stored, and indexed by issue date for the purchases side of SIRE. Receptions SUNAT couldn't answer for are re-checked by a job.

### 11.6 Delivery

- The PDF is rendered on demand from `enriched_json` + company data + status (so the banner always matches the current status; nothing is stored), by `GET …/files/pdf`, the buyer's link and emails. The renderer only accepts `data:` URIs (QR, logo), so templates can't make it fetch anything; logos are re-encoded at upload, at most 2000 × 2000 pixels.
- **Test documents never pass for real ones**: a sandbox or beta document's PDF says "SIN VALOR LEGAL - DOCUMENTO DE PRUEBA", the buyer portal answers `documento_de_prueba`, documents are emailed automatically only in production, and an unverified company (any RUC can be typed) can't email test documents at all.
  - Formats: A4 and 80/58 mm tickets.
  - Contents: SUNAT QR (`RUC|TIPO|SERIE|NUMERO|IGV|TOTAL|FECHA|TIPO_DOC|NUM_DOC|HASH|`, with GRE using SUNAT's QR), the company's logo and color, and a "pendiente" banner until there is a definitive answer.
  - Templates are Qute code shipped with the service; companies customize them through options.
- Email goes through the platform sender (Quarkus Mailer) or the domain's SMTP (credential kind `smtp`: host re-checked at send time, ports 25/465/587/2525 only, failures reported to the domain generically). The domain's body template is sanitized (an allow-list of formatting tags, https/mailto links only) and subjects are one line. With a verified sender domain, mail goes out as the company's own address; with per-company subject/body templates (`{tipo}`, `{serie_numero}`, `{razon_social}`, `{link}`…). Attachments: PDF, XML and optionally the CDR. Each email carries the buyer's capability link (§12). Emails go out as jobs: on request (`POST …/documents/{id}/email`, 202) or when SUNAT accepts, if the company enables `email_on_accept` and the document carries the buyer's email (`cliente.contacto.email`).
- `delivered_at` is set by the first successful delivery (`delivered_source = service`) or by the client's attestation (`client`, §9.3). It drives the voiding guard. Every delivery is logged.

### 11.7 SIRE

For each company and period:

1. Download SUNAT's proposal (RVIE and RCE) through SIRE's API.
2. Reconcile it with stored documents and receptions.
3. Generate replacement and adjustment files.
4. Submit them and poll the tickets.
5. Track the deadline calendar (RS 281-2022 annex II).

PLE files are generated only to adjust old periods.

How it runs:

- Credential kind `sire`: the API client (client_id/secret) plus the SOL user with the SIRE profile. One OAuth password grant per engine call (the engine stays stateless).
- `sire_period` per company, environment, register (`rvie`, `rce`) and period: `requested` → `proposal_ready` (proposal stored and reconciled: what SUNAT lacks, what it has that isn't stored, different totals) → `submitting` → `submitted` → `accepted`, plus `error`, `credentials` (resumes by itself when the `sire` credentials are saved) and `unknown`. Requests and replacements are jobs; the `sire.poll` job (every 5 minutes) follows the tickets. A proposal request is claimed on the row before SUNAT is called; every later change is a compare-and-set on the state and the ticket. Failed exchanges back off exponentially (up to 6 hours) and end in `error` after 20 attempts.
- The replacement is generated from the stored rows (§11.9) in SUNAT's layout, zipped, and sent with its SHA-256. Submitting is ADMIN, and refused while documents of the period have no final answer, while amounts are missing, and — unless the admin acknowledges it (audited) — when the reconciliation doesn't match, because what SUNAT has and the platform doesn't would be dropped.
- A replacement whose answer was lost (timeout, a crashed job left in `submitting` for 10 minutes) is `unknown`: SUNAT may have it, so it is resent only after the admin confirms in SOL that SUNAT didn't get it (`confirm_not_received`, audited). Starting over after `accepted` or a reviewed proposal needs ADMIN.
- The deadline calendar (`sire_calendar`, by period and RUC last digit) is loaded by platform admins (`PUT /xhandler/default/api/v1/sire-calendar`); the daily `sire.deadlines` job notifies once per company and period (`sire_deadline_notice`) 3 days before an unaccepted sales register is due.
- The engine's SIRE calls answer within 100 seconds (below the app's read timeout); only `invalid_grant`/`invalid_client` answers count as rejected credentials (429 and others are retried).
- SIRE has no beta: production, or the SUNAT fake (whose proposals come from the documents it received). The REST paths follow SUNAT's SIRE manual and are verified against the fake only until a production round trip (C-track).

### 11.8 Factura negociable

- Credit facturas carry FormaPago, cuotas and the net pending amount (already in xbuilder).
- After acceptance, a `conformity` row starts the 8-day window. The service polls SUNAT's conformity API and sends webhooks on agreed, objected or silent agreement, plus reminders.
- An objection leads to a guided credit note type 13.
- An export is provided for factoring. There is no CAVALI integration.

How it runs: emits record `payment_terms` (`credito` when `forma_pago` has cuotas or `tipo: Credito`; UBL uploads from `cac:PaymentTerms`). When SUNAT accepts a credit factura to a RUC buyer (production or fake), a `conformity` row opens the 8-day window (calendar days from the acceptance the service recorded: an approximation; SUNAT decides silent agreement, and the window only drives reminders and polling). Voiding the factura closes it; rows are not polled beyond 3 days after the window. The hourly `conformity.poll` job asks SUNAT with the company's `sire` credentials (no credentials: the row records why and waits), records `agreed`, `objected` or `silent_agreement`, publishes `document.conformity_<state>` webhooks and notifications, and reminds 2 days before the window closes (`document.conformity_reminder`). `GET /documents/{id}/conformity` suggests the credit note type 13 for an objection; `GET /companies/{id}/conformity/export` is the CSV for factoring.

### 11.9 Reports

One row generator feeds CSV, Excel, SIRE and legacy PLE. Reports run as jobs (`202` + job link).

- Sales come from the company's documents (01, 03, 07, 08; accepted, voiding or voided) by issue date; purchases from its receptions SUNAT didn't report as voided, rejected or nonexistent. Amounts by tax come from the signed XML (the engine's inspect reads the document-level TaxSubtotals) and are stored with each document and reception; the `documents.amounts-backfill` job completes older rows, and reports and SIRE refuse to run while any row lacks them (never zeros in their place). Credit notes are negative; voided documents keep their row with zero amounts (estado 2 in PLE). PLE amounts are in soles (the document's tipo de cambio, else SUNAT's selling rate of the day); SIRE keeps the document's currency with its rate. The SIRE and PLE layouts are checked against the fake and unit tests only until the C-track production round trip.
- `POST …/companies/{id}/reports` `{register: sales|purchases, format: csv|xlsx|ple|sire, period: YYYYMM}` → `202`; `GET …/reports/{id}` and `…/file`. CSV is UTF-8 with a BOM and neutralizes formula injection; Excel is a minimal OOXML workbook written by the service; PLE is 14.1 (sales) or 8.1 (purchases) with SUNAT's file name.

### 11.10 Manual issuing (drafts)

xhandler-ui issues documents by hand (§18) through drafts: `POST …/companies/{c}/drafts` (`Idempotency-Key` as on every create), `GET …/drafts?company_id=&status=draft|issued`, `GET|PUT|DELETE …/drafts/{id}` and `POST …/drafts/{id}/issue`. `xhandler.change_draft` writes (operators); `xhandler.view_draft` reads (viewers).

- A draft is an xbuilder document (`kind`, `spec`) **without a number**: a `spec.serie_numero` is refused, and the optional `serie` chooses the series as on emit. It is stored as given (it may be incomplete) in `document_draft`, outside the partitioned `document` table, so the reconciler, registers, retention and uniqueness never see it.
- Every change increments `version`. `PUT` replaces the content; with the `version` the user edited it is a compare-and-set, and a stale one is `409 draft_changed`. Delete is soft (`deleted_at`). An issued draft can't be edited, deleted or issued again (`409 draft_issued`).
- An Invoice draft without `spec.tipo_comprobante` takes its type from `serie` (B… → boleta 03, otherwise factura 01), since it has no `serie_numero` to tell; the issue sends that type to emit.
- **Issue** (`?version=` optionally names the version the user reviewed; another one is `409 draft_changed`) reads the draft (content and version) in its own transaction, then runs the normal emit (§11.1) with that content. Inside the emit transaction, right after the company lock and before a number is reserved, it locks the draft row `FOR UPDATE` (lock order §10.8: company → draft → series → documents) and goes on only if the draft is still `draft` at the version read; otherwise the emit stops with `409` before it reserves a number, signs or writes a signature log entry. After the document insert it checks the draft again and marks it `issued` with the document's id. So a draft gives at most one document and one signature, concurrent issues of one draft give one `201` and `409`s (or `503 busy` if the winner holds the draft past the lock timeout), and an invalid document (`422`) leaves the draft editable. The reply is emit's (`201`, `DocumentView` with the buyer link).
- **Idempotency.** The issue's `Idempotency-Key` hash covers the draft id and its content. A retry with the key of an issue that succeeded gets the stored `201` (same document, without the buyer link), even though the draft is now issued; any other issue of an issued draft is `409 draft_issued`.
- **Personal data.** A draft's `spec` holds the buyer. A deleted draft is purged for good 30 days after `deleted_at` (`xhandler.drafts.purge-after`; the daily `drafts.purge` job, through the SECURITY DEFINER `purge_deleted_drafts`). Issued drafts are kept with their document.

---

## 12. API

- **URL shape, as pulpcore's** (`find_url.py`): every endpoint lives under the API root (`xhandler.api-root`, pulp's `API_ROOT`, default `/xhandler/`, a build-time setting). A domain's endpoints are `{root}{domain}/api/v1/…` (pulp's `/pulp/{domain}/api/v3/…`), and the ones pulpcore mounts under every domain are too: domains, users, groups, roles, permissions, `me`, exchange rates (the UI uses `default`). A domain's own operations address it by pk, `{root}{domain}/api/v1/domains/{pk}/…`, and its `xh_href` renders under `default`, as pulpcore's. Status and the public endpoints have no domain: `{root}api/v1/status`, `{root}api/v1/public/…`. With domains disabled there is no domain segment: `{root}api/v1/…` is the default domain's (`DomainPathFilter`, pulp's DomainMiddleware), and any other domain is a 404, as an unknown one always is.
- The OpenAPI spec is generated by SmallRye. It must be good enough for `@hey-api/openapi-ts`: stable operation ids, typed error schemas, consistent pagination and filters. How (checked by `OpenApiTest`):
  - every operation names its `operationId` (`@Operation`, `verbNoun`: `listDocuments`); duplicates fail the build;
  - property names are snake_case, as on the wire (SmallRye's naming strategy is Jackson's `SnakeCaseStrategy`);
  - errors are pulpcore's (Django REST framework's defaults): a validation error is a `400` with Spanish messages under each invalid field (`{"name": ["Ya existe un dominio con ese nombre."]}`, a bean-validation violation under its snake_case field) and the rest under `non_field_errors` (the reason, then its precision, e.g. a SUNAT code); every other error is `{"detail": "…"}`. There is no `422` and no error code on the wire: the error names in this document (`409 domain_has_companies`, `422 invalid_document`, …) name the case for the code and the logs (`ApiException`), and on the wire a `422` is a `400`. `ApiError` is that shape's schema, referenced by the `4XX`/`5XX` responses of every operation (`OpenApiDocumentFilter`); an OIDC `401` has no body;
  - an operation that returns a raw `Response` documents its real statuses and bodies with `@APIResponse` (`201`/`202` with the body's record, `204` without content, downloads as `string`/`binary` under their media types); bodies are records, not untyped maps;
  - operations require the `bearer` scheme except the public paths (`/xhandler/api/v1/status`, `/xhandler/api/v1/public/**`);
  - lists answer pulpcore's page (DRF's LimitOffsetPagination): `{count, next, previous, results}`, `?limit=&offset=` (default 100, at most 1000; pulp has no maximum), `count` from a SQL `COUNT` with the same filters, `next`/`previous` absolute links or null. A query parameter the list doesn't declare is a `400 {"errors": ["Invalid Filter: 'x'"]}` (pulp's BaseFilterSet). Every list takes pulp's base filters on top of its own: `xh_id__in`; `prn__in` and `xh_href__in` where its objects have a PRN (domains, companies, users, groups, roles, tasks, sending holds, exporters); `q` expressions (`NOT`, `AND`, `OR` over the list's filters, complexity at most 8; not on role assignments, which are filtered in memory); `ordering` over its declared fields and `xh_created`, with pulp's stable tiebreak; and `fields`/`exclude_fields` on every response. Datetime filters take pulp's lookups (`__lt`, `__lte`, `__gt`, `__gte`, `__range`, `__isnull`).
  - representations carry pulpcore's identity fields: `xh_href` (relative, with its domain; global objects under `default`), `prn` (`prn:xhandler.<model>:<uuid>`), `xh_created`, `xh_last_updated` — on domains, tasks, companies, users, groups, roles, role assignments, sending holds and exporters so far; the other resources keep `id` and `created_at` until they are rebuilt (ADR 0018).
- `201` for emit; `202` + job link for long operations; `409` for guard violations; `400` with SUNAT codes for invalid documents.
- `Idempotency-Key` on every create (documents, drafts, companies, series, webhooks), stored with a request hash and the response (§11.1). The key is checked after the caller's permission; a replay never carries what is shown once (a webhook's secret, a document's buyer link).
- Console endpoints (§18):
  - **Identity and access** (§6; paged lists, `?limit=&offset=`; per-row counts come only on a detail, where one `COUNT` per figure is cheap, and are null in lists):
    - `GET /xhandler/{domain}/api/v1/me`: the caller's user, `is_platform_admin` and global permissions.
    - `GET /xhandler/{domain}/api/v1/users` (`username` contains, `email`, `is_active`), `GET /xhandler/{domain}/api/v1/users/{id}` (with its groups and `role_count`), `PATCH /xhandler/{domain}/api/v1/users/{id}` `{is_active}` (nobody deactivates themselves, `409 cannot_deactivate_self`): superuser only (pulp's UserViewSet). No create or delete: Keycloak owns identities.
    - `GET|POST /xhandler/{domain}/api/v1/users/{id}/roles`, `GET|DELETE …/users/{id}/roles/{assignment}` and the same under `/groups/{id}/roles`: pulp's UserRole/GroupRole (§6), superuser only.
    - `GET|POST /xhandler/{domain}/api/v1/groups` (`name`), `GET|PATCH|DELETE /xhandler/{domain}/api/v1/groups/{id}` (the one group carries `user_count` and `role_count`, its assignments in any scope), `GET|POST /xhandler/{domain}/api/v1/groups/{id}/users` (`{username}`; the user must have logged in once, `422 unknown_user`), `DELETE /xhandler/{domain}/api/v1/groups/{id}/users/{userId}`, `GET|POST|DELETE /xhandler/{domain}/api/v1/groups/{id}/roles[/{assignmentId}]`.
    - `GET|POST /xhandler/{domain}/api/v1/roles` (`name`, `locked`), `GET|PATCH|DELETE /xhandler/{domain}/api/v1/roles/{id}` (superuser only; locked roles 403); `GET /xhandler/{domain}/api/v1/permissions` (with each permission's `content_type`).
    - Per domain: `GET …/domains/{name}/my_permissions` (the caller's permissions there). pulpcore's DomainViewSet has no role endpoints: a domain's roles are assigned through the users' and groups' role assignments.
    - `GET /xhandler/{domain}/api/v1/domains` (a page, filtered as pulpcore's DomainFilter, scoped by `view_domain`) and `GET /xhandler/default/api/v1/domains/{pk}` (§6).
  - **Domain** (§6): `GET|POST /domains` (`add_domain`), `GET|PUT|PATCH|DELETE /domains/{pk}` (update and delete answer `202 {task}`), `POST …/{pk}/set_label` and `…/unset_label`, `GET …/{pk}/my_permissions`, `POST /domains/migrate` (on the request's domain), `GET /{domain}/api/v1/status`; `GET|PUT …/notification-settings` reads and sets the notification email (§26.6).
  - **Series**: `PUT …/companies/{c}/series/{id}` with `next_number` (forward only: a compare-and-set `next_number <= :new` on the row an emit holds locked, so no number is handed out twice, `409 series_number_used` otherwise) and `active` (a deactivated series refuses emits and client-numbered claims, §8).
  - **Reads**: `GET …/companies/{c}/sire?book=` (the company's SIRE periods in its current environment, paged, latest first), `GET …/receptions/{id}`, `GET …/webhooks/{id}`.
  - **Documents** filter by buyer: `customer_numero` (exact) and `customer_nombre` (case-insensitive prefix), both indexed.
- Rate limits (per IP, per account, per domain) are applied at the gateway; the service has none (§14).
- Free-form `labels` on documents (ERP ids), with filtering.
- One identifier format across the API, webhooks and logs: `xh:<type>:<uuid>`.
- Permissions are exposed per resource so the UI can hide or disable actions (pulp-ui-2 ADR 0008).
- Webhooks:
  - payload is a CloudEvent 1.0 (`application/cloudevents+json`; types `document.accepted`, `document.rejected`, `document.rejected_after_delivery`, `document.exception`, `document.voided`, `document.delayed`, `conformity.objected`, …) with a versioned `dataschema` (`urn:xhandler:schema:document-event:v1`);
  - signed with HMAC-SHA256 over `"<timestamp>.<body>"`: `X-Xhandler-Signature: t=<unix seconds>,v1=<hex>`; the per-subscription secret (`whsec_…`) is shown once and stored envelope-encrypted;
  - written to `webhook_delivery` in the transaction that caused the event (an outbox), leased and delivered by a job every 2 seconds, retried 10 s, 1 min, 5 min, 30 min, 2 h, then every 6 h, up to 12 attempts; every delivery is logged and can be redelivered or tested through the API;
  - sent through the egress proxy (§16), and checked in the app too: https, ports 443/8443, public addresses only (including IPv4 embedded in NAT64, 6to4 and Teredo), no redirects; production refuses to call out without the proxy (`xhandler.egress.require-proxy`), since only the proxy pins DNS. Each delivery has a hard 15-second deadline for headers and body, so a slow receiver can't stall the others. Every use of a webhook secret is audited.
- Client SDKs are generated from the OpenAPI spec.
- **Versioning.** Until 1.0 the API follows pulpcore's design and `v1` changes in place (the rebuild on pulpcore, plan in AGENTS.md); webhook payloads keep their `dataschema` versions.
- **Public endpoints** (no login, rate limited, behind the gateway's bot protection):
  - The buyer's page also links the issuer's own virtual Libro de Reclamaciones (Ley 32495) when the company set one (`libro_reclamaciones_url` in `PUT …/companies/{id}/settings`, https only; `GET /public/documents/{token}` returns it).
  - **Buyer access by capability link** (revocable: `POST …/documents/{id}/access-links/revoke`). Each document gets a random 128-bit token, stored hashed in `access_token`. It is printed in the PDF QR, sent in emails and returned by the emit API (`access_url`, the buyer's page in the UI, `{public-url}/p/documentos/{token}`; a new one can be created later, the token itself is never stored). The page reads `GET /xhandler/api/v1/public/documents/{token}`, which shows the document's status and files, and `/{xml|cdr|pdf}` downloads them for the legal access period (366 days). The first download marks the document delivered (`delivered_source = service`) and is logged in `delivery`. This is the primary path.
  - **Lookup by data.** RUC + serie-número + date + total is low-entropy and guessable, so it returns **only status and validity**, never the files. Bot protection (CAPTCHA) and rate limits per IP and per RUC belong to the gateway in front of it.

---

## 13. Storage and domain deletion

- Files are stored under `domain/{domain_id}/{sha256}` and never modified, in the installation's S3-compatible storage or the domain's own bucket (§6). Postgres keeps the metadata.
- No retention policy: the service keeps what its users keep and deletes what they delete. Retention rules (keeping documents for the legal period, tax-audit holds) are a later enhancement.

How it runs:

- Export, as pulpcore's exporters (superuser only, no access policy): `{root}{domain}/api/v1/exporters/xhandler/domain/` (create `201`, rename by `PUT`/`PATCH` and delete as tasks, `last_export`), and its `…/{pk}/exports/` (create → `202 {task}` holding the exporter; list, detail with `task`, `exported_resources` and `output_file_info` by file name; delete `204`, its files become orphans; download `…/exports/{pk}/files/{name}`). The export task writes parts of at most 300 documents (XML, CDR, PDF and a JSON each, named `env/RUC-TT-SERIE-NUMERO` like SUNAT, so two companies never collide), parts of receptions, and an index; memory stays bounded by one part. Parts are downloaded one by one (audited). An export whose job died shows as failed.
- Deletion, as pulpcore: `DELETE /xhandler/default/api/v1/domains/{pk}` (`delete_domain`, owners) always answers `202 {task}` (the default domain is a 400). The `domains.delete` task (in the request's domain, the domain reserved exclusively; asked from the domain's own prefix it runs in the default domain, since a task of the domain would be among the rows it deletes) fails with a protected-resource error (`error_code` `XH0029`, pulp's ProtectedResourceError) while the domain still has companies, as pulp's PROTECT foreign keys; otherwise it deletes every file under the domain's storage prefix, then every row of every table with a `domain_id` and the domain row itself (the SECURITY DEFINER `purge_domain`, in as many passes as foreign keys need, which refuses again if a company appeared meanwhile). Nothing of it is kept: its name is free again. A failed task leaves the domain as it was (there is no recovery, as pulp's). Keycloak users are closed by the platform's offboarding (outside the service).

---

## 14. Billing and limits (outside the service)

The service does SUNAT work. Billing, plans, quotas and usage rate limits are owned by external systems, so the service keeps no plan, entitlement, quota, usage counter or billing address, and answers no `402`.

- **Rate limits** (per IP, per account, per domain) and **bot protection** (CAPTCHA on the public endpoints, §12) are the API gateway's (§26.4). The gateway sees the domain in the path and the account in the token.
- **Plans and quotas** belong to the billing platform. To enforce a quota it can suspend a domain or limit it at the gateway; the service only knows a domain's `status`.
- **Usage** is read from the service's own records: the documents API (per domain, with filters by date, environment and status), webhooks (`document.accepted`, …) and the superuser endpoints (§15). Nothing is pushed to a billing system.
- **The platform's own invoices** are comprobantes like any other: the billing system emits them through the public API, as a domain of the platform with its own issuing company.
- What the service does keep are SUNAT and correctness guards, not usage limits: emit permits (§10.8), the failed-SOL-verification limit per RUC (§6, §26.8), payload sizes and page sizes.

---

## 15. Observability and operations

- **Logs**: structured JSON. A correlation id flows from the API request to its jobs, to the engine and to the SUNAT call, and is stored on jobs and events.
- **Metrics**:
  - queue wait time (ready but unclaimed) and depth per priority;
  - SUNAT latency and response codes per environment and document type;
  - documents per status;
  - deadlines at risk;
  - PSE rejected-CDR rate;
  - certificate expiry;
  - API latency histograms;
  - HSM latency and errors.
- **Traces**: OpenTelemetry across Quarkus and the engine. The app samples every trace and exports OTLP over gRPC (`:4317`) unless the deployment sets the endpoint and protocol (the operator: one OTLP/HTTP endpoint for app and engine); OpenTelemetry metrics and logs stay off, metrics go through Micrometer/Prometheus. These are pinned in `application.properties`, since Quarkus 4 changed the defaults.
- **Health and status**: `/q/health` (liveness/readiness) for Kubernetes. `/xhandler/api/v1/status` reports versions (service, engine, xhandler-rust revision), online workers, database, storage and HSM health, queue depth, and SUNAT availability per environment (`sunat`: each SUNAT service's breaker state and pause, §24.2; `available` when every service seen answers).
- **Engine performance budget** (per document, typical invoice, one core): build + validate (XSD + rules) + sign-prepare under 5 ms at p99, excluding the HSM signature. It is tracked with `criterion` benchmarks. CI gates on **instruction counts** (`iai-callgrind`), which are stable on shared runners, failing on a regression above 10%. Wall-clock benchmarks run nightly on dedicated hardware.
- **Platform endpoints, superuser only** (pulpcore's fallback policy: a viewset without an access policy is for the superuser, here the Keycloak realm role `platform-admin`, e.g. the `xhandler-admin` service account): platform operations over HTTP under the ordinary API, called under the default domain (`/xhandler/default/api/v1/…`), so operators need no database credentials and every action on domain data is audited (`xhandler.audit` log lines, §16). There is no separate admin API or OpenAPI document any more (it was `/xhandler/api/admin/v1`). There is no dedicated CLI: the runbooks call it with `curl` through a small `api` shell helper (`docs/runbooks/README.md`).
  - `POST keys/rotate` (re-wrap every secret and key with the current master key), `GET migrations`, `POST repair/partitions` and `POST repair/requeue-stuck` (pulp's `repair/`);
  - `sunat-endpoints/` (list, detail, `PATCH` the concurrency cap, `POST …/hold` / `…/release`);
  - `pse-platform/…` (the platform's PSE certificate, SOL users, authorizations to approve and their evidence, the rejected-CDR rate) and `sire-calendar` (SUNAT's deadline calendar);
  - in each domain: the superuser acts on any document (`POST documents/{id}/retry|hold|release`, `POST documents/retry` in bulk by filter), task (`PATCH tasks/{id}` to cancel, `POST tasks/purge`), sending hold, exporter and email suppression (`POST email-suppressions`), and sees every domain in the domain list and every domain's companies (pulp's superuser bypasses queryset scoping); the console's domain pages read those ordinary endpoints;
  - `POST orphans/cleanup/` in each domain (pulp's orphan cleanup: a task deletes the domain's files no row references, older than `orphan_protection_time` minutes, default `xhandler.orphans.protection-time` = 1440).
  Resetting a Keycloak user's password is done in Keycloak itself (admin console or `kcadm.sh`).
- **Runbooks**: a stuck queue, SUNAT outage, HSM outage, a certificate expiring, a breach.

### 15.1 Schema migrations

- Flyway, with the **expand/contract** rule, because api and worker pods of two versions run side by side during a rolling deploy:
  1. add columns and tables in release N;
  2. backfill;
  3. switch reads in N+1;
  4. drop in N+2.
- No migration may take long locks on `document` or `job`. Large backfills run as jobs.

### 15.2 Testing strategy

- **Unit tests** (JUnit), including property-based tests of the unblocker and claim logic: no overlap on a resource, FIFO per resource, credential slots respected, no starvation.
- **Integration tests** with Dev Services: Postgres, Keycloak, SoftHSM, MinIO.
- **A SUNAT fake** (SOAP + REST) is the CI gate. It can return any code, delays, timeouts and 1033, and it can drop a response after accepting the document. SUNAT beta is flaky and lenient, so beta e2e runs nightly, not as a gate.
- **Golden files**: built XML per document type (as in xhandler-rust), adapter inputs/outputs, CDRs.
- **Chaos tests**: kill workers mid-SUNAT-call, kill the lock connection, and pause workers past the heartbeat window. Assert no duplicate sends and that recovery goes through `unknown`.
- **Domain isolation tests**: deliberately cross domains, including with the domain setting missing.
- Engine benchmarks (`criterion`): build, XSD validation, rules and sign-prepare per document type, gated in CI (§15).

---

## 16. Security and compliance in the product

- ISO 27001 controls: access control, logging, change management, secure development (OWASP), penetration tests, supplier management, backups.
- Private keys only ever in clear text inside the HSM; every signature logged; secrets envelope-encrypted with rotation.
- **SSRF.** Every outbound connection to a user-supplied host (webhook URLs, SMTP hosts, lookup URLs, a domain's own S3 endpoint) goes through an egress proxy:
  - private, loopback, link-local and metadata ranges are denied, so it can't reach the engine on localhost, cloud metadata, or Keycloak admin. The engine's outbound calls (SUNAT) go through it too (`HTTPS_PROXY`), and the engine itself refuses non-https and internal literal addresses in overridden URLs in production;
  - DNS is resolved and pinned before connecting;
  - only allowed ports are open.
- **Untrusted files** (UBL uploads, receptions):
  - DTDs and external entities are disabled in every XML parser (Java and Rust);
  - ZIP entry count, size and compression ratio are capped;
  - request sizes are limited.
- Audit records of changes and of every read of personal data or secrets are **log lines**, not a table, as Pulp does with its access log: `AuditManager` writes one line per event on the `xhandler.audit` logger (tenant, actor, action, object, details; also as `audit.*` MDC attributes, so JSON logs carry them next to the trace id). The log pipeline keeps them at least 2 years and is where they are searched; the service has no audit table, API or page. `document_event` stays the per-document trail (§10). Access reviews every six months.
- Data minimization: personal data that is no tax record isn't kept indefinitely. Soft-deleted drafts (the buyer in their `spec`) are purged 30 days after deletion (§11.10).
- Weekly backups with restore tests; Postgres point-in-time recovery; disaster-recovery drills.
- Data-subject requests (access, rectification, cancellation, opposition) are out of the service's scope: the service does SUNAT SEE-Del Contribuyente and PSE work only. The operator forwards a request that reaches the platform to the domain within 3 days, outside the service (`docs/runbooks/data-protection.md`); the domain, as controller, answers it with its own tools (documents and exports).
- Breach runbook: notify domains immediately, and support the controller's 48-hour notice to the ANPD and CNSD.
- Sub-processor list published; the data processing agreement and signing-authorization clause in the domain contract.
- Libro de Reclamaciones link in xhandler-ui: the platform's own, and on the buyer portal the issuer's (`company.libro_reclamaciones_url`, §12).
- Domain isolation tests and dependency scanning in CI.

---

## 17. Catalogs and lookup

- Optional CRUD for customers, products, vehicles, drivers and addresses (`…/companies/{id}/catalogs/{kind}`; `search` looks in the values people search for, and pulp's base filters apply). Reads of customers and drivers are audited (personal data). They live in one table typed by kind: each kind has its required fields and natural key (a customer by its identity document, a product by its code, a vehicle by its plate), validated by the app. Soft-deleted and sync-ready (§7.2).
- A document may reference catalog entries or carry everything inline.
- RUC/DNI lookup behind one interface, `lookup(tipo, numero)` (`…/lookup/{ruc|dni}/{numero}`): a commercial provider (credential kind `lookup`: URL template and the domain's token, checked as a user-supplied host) or the platform's `searchpe` (`xhandler.lookup.searchpe-url`). Results are merged into the customer catalog (fields the user entered are kept) and cached 30 days. Every lookup is audited and limited per domain per hour.

---

## 18. xhandler-ui

xhandler-ui (`ui/` at the root of this monorepo, separate container) is the only UI, for both xhandler-service and searchpe (RUC lookup). Its Express server proxies `/api/xhandler/*` to xhandler-service and `/api/searchpe/*` to searchpe; login is OIDC against the one Keycloak realm (public client `xhandler-ui`, audiences `xhandler-service` and `searchpe`). It **must follow the design, patterns, skills, rules and tooling of [pulp-ui-2](https://github.com/pulp/pulp-ui-2)**:

- **Stack**:
  - React 19 + PatternFly 6, Vite, TypeScript;
  - TanStack Router (file-based routes) and TanStack Query, axios;
  - an API client generated with `@hey-api/openapi-ts`;
  - react-hook-form;
  - Vitest, and Playwright e2e tests whose folders mirror `pages/`;
  - an Express production server; OIDC login.
- **Repo layout**: npm workspaces `common/`, `client/`, `server/` and `e2e/`, with the same `client/src/app/` structure (`pages/`, `queries/`, `components/`, `hooks/`, generated `client/`, `axios-config/`).
- **Guidance**:
  - the root `AGENTS.md` (the only agent guide of the monorepo);
  - `docs/adr/` (what the UI does, each ADR with `## Rules`; design changes need a new or superseding ADR);
  - `.rulesync/` rules and skills (at the repository root) generated into the root `.claude/` and `.cursor/`;
  - `docs/ui/` (internals, scripts, tech stack, environment variables).
- **Tooling**: oxlint/oxfmt for the fast loop; ESLint, tsc and Prettier as the gate; husky and commitlint; PatternFly skills.
- **Adaptations**: Pulp-specific rules are rewritten (e.g. `pulp-api` → `xhandler-api`). Plugin concepts are adapted where useful (document types as data, after pulp-ui-2 ADR 0001) or dropped, and the U0 ADRs record which.

**Language:** the UI is in Spanish (es-PE), and so are emails, PDFs and API error messages (§26.9).

v1 screens:

- buyer portal (capability links, 1-year access). It is a **public route outside the OIDC login flow**: no session, and the generated client calls only the public endpoints (§12). A U0 ADR defines how public and authenticated routes coexist;
- domain admin console (companies, certificates, series, API clients, webhooks, browsing and resending documents);
- manual issuing;
- SIRE and conformity screens.

---

## 19. Changes in xhandler-rust

| Item | Change |
|---|---|
| R1 | **xsigner external-signer mode**, in two steps: `prepare` returns the canonical SignedInfo and its digest, and `finalize` takes the signature bytes and assembles the `ds:Signature`. Java does the HSM signing in between (engine `sign/prepare` / `sign/finalize`). Output must match .pfx signing byte for byte. |
| R5 | **Runtime XSD validation in Rust, built for speed.** A **separate crate, `xxsd`**, validates against SUNAT's XSDs. It is kept apart from `xvalidator` (R3, the SUNAT rules) and from xbuilder/xsigner, which all stay pure Rust for mobile. It with **libxml2 through the `libxml` crate**: the fastest proven option, and the same validator xbuilder's tests use today, so results match the current suite.<br>• The UBL/SUNAT schemas are parsed and compiled **once at engine startup**, one compiled schema per document type.<br>• libxml2 validation contexts are not thread-safe, so validation runs on a **fixed-size dedicated thread pool**, one context per thread. tokio's blocking pool would create and reap threads and churn contexts.<br>• Known libxml2 integration points:<br>  – `xmlInitParser` once at startup;<br>  – a global `xmlSetExternalEntityLoader` that resolves `xs:import`/`include` from the embedded schemas only;<br>  – thin `unsafe` Send wrappers around the crate's schema types where needed.<br>• libxml2's maintenance and CVE record is a tracked risk: pin it and patch it promptly.<br>• Parsing is hardened: no network (`XML_PARSE_NONET`), no entity expansion or DTD loading (no `XML_PARSE_NOENT`/`DTDLOAD`), and input size caps. Schemas come only from embedded files.<br>• XSD validation and the xvalidator rules run in **one engine call** (`/v1/validate`), parsing the document once where possible.<br>• Running inside the sidecar process also isolates libxml2: a crash in C code restarts the engine container, never the JVM.<br>• The engine image ships libxml2 (fine in a container). Mobile keeps working without XSD validation, or with a pure-Rust validator later.<br>• Behind an `XsdValidator` trait, so a pure-Rust crate (`xsd-schema`, `oxixml-schema`) can replace libxml2 once it passes the conformance corpus (all xbuilder snapshots plus negative cases) at equal or better speed. |
| R2 | **New xsender clients**: validity check (consulta integrada); factura negociable conformity; SIRE (OAuth password grant, ZIP + SHA-256, tickets). **Plus SUNAT code classification** (transient/permanent/special, §9.2), generated from the workbook's CódigosRetorno sheet and exposed through the engine API. |
| R3 | **xvalidator crate**: SUNAT's validation rules, data-driven and versioned from the v2026-02-12 catalog, returning SUNAT codes. Built incrementally: factura/boleta, then notes, summaries, percepción/retención. |
| R4 | ~~OSE CDR builder~~: built in the engine, then removed with the OSE role (§1.4, branch `archive/ose`) |
| Optional | A shared facade crate used by both the engine and the xhandler-mobile bridge |

**Where R2–R5 live for now.** The engine pins a fork of xhandler-rust (R1, project-openubl/xhandler-rust#610) that can't take further changes until that PR lands. So the first versions of R2 (consult and validity clients, code classification), R3 (the first rules) and R5 (XSD validation with libxml2) are modules of the engine (`codes.rs`, `consult.rs`, `rules.rs`, `xsd.rs`), each written to move into xhandler-rust as is. Moving them is one PR to xhandler-rust plus a pin bump here. The engine image ships libxml2; building the engine needs `libxml2-dev`, `libclang-dev` and `pkg-config`.

---

## 20. Repository layout

```
xhandler/                        the service, inside the monorepo (see AGENTS.md)
├── pom.xml                      Quarkus application (Java 25; api + worker roles)
├── src/main/java/…              domains, identity, documents, numbering, jobs, sunat,
│                                reception, delivery, sire, conformity, catalogs,
│                                reports, webhooks, admin
├── engine/                      Rust sidecar (Cargo; depends on xhandler-rust pinned by rev)
├── sdk/                         SDKs generated from the OpenAPI document
├── deploy/                      Kustomize base, monitoring, examples
└── examples/                    sample documents
(docs, dev tooling and the dev Keycloak realm live at the repository root: docs/, hack/)
(CI lives at the repository root: .github/workflows/xhandler*.yml — Java, Rust, images, e2e against SUNAT beta)
```

---

## 21. Roadmap

Four tracks run in parallel. In this repo, each phase is committed straight to `main`; work in xhandler-rust goes in one single PR. xhandler-ui lives in this monorepo (`ui/`) and is committed to `main` like the service. Every phase is followed by a senior-engineer review. Phases are internal milestones; the public v1 launches at GA with the software and PSE roles. The OSE role (P10, M3, R4, C3) was built and then removed until the PSE system is complete (§1.4); it is kept in branch `archive/ose`. Pilot domains at M1 and M2 can still run in production before GA.

```
Service      P0 ─ P1 ─ P2 ─ P3 ─ P4 ─ P5 ─ P6 ─ P7 ─ P8 ─ P9 ─ P10 ─ P11 (GA)
                                 M1 ▲          M2 ▲          M3 ▲
xhandler-rust  R1 ───── R2 ───────── R3 (incremental) ───────── R4
xhandler-ui                  U0 ─ U1 ──── U2 ──── U3 ──── U4
Certification  C1 (company, ISO 27001, legal) ──── C2 (PSE) ──── (C3 OSE: deferred)
Infrastructure I1 (dev/staging) ─── I2 (production HA: sync replication, multi-zone, HSM cluster) ── I3 (DR drills)
```

### 21.1 Service

| Phase | Goal | Deliverables | Exit criteria |
|---|---|---|---|
| **P0** Walking skeleton | Prove the architecture | Repo with `AGENTS.md`/`CLAUDE.md` conventions (§26.9); Maven parent + `app` module (Quarkus 3.40, Java 25); `engine/` Rust sidecar (axum, xhandler-rust pinned by rev) with `/v1/build`, `/v1/sign` (single-step with SUNAT's beta demo key or a PKCS#12, until R1), `/v1/send`, `/health` and a `--health` exec probe; dev-only `POST /api/v1/dev/documents` (build → sign → send to beta); Dev Services PostgreSQL + Flyway baseline; health, metrics, OpenAPI; OpenTelemetry across both containers (W3C trace context); `hack/compose.yaml` (PostgreSQL, Grafana LGTM) and `hack/e2e.sh`; container images; Kustomize base (one pod = app + engine); CI (app, engine, images, manifests) and a nightly SUNAT-beta e2e. Keycloak, MinIO and SoftHSM move to P1, where they're first used. Publishing and signing images and the dev/staging GitOps environments belong to the infrastructure track (I1). | Done: `hack/e2e.sh` gets an invoice accepted by SUNAT beta through the engine, and one trace spans `xhandler-service` → `xhandler-engine` → `sunat.send` |
| **P1** Platform core | Multi-tenant (domain) foundations | Done:<br>- Domain, member (people and machine clients) and company.<br>- PostgreSQL row-level security: the app runs as the non-owner `xhandler_app` role on every pooled connection, the domain is set per transaction, and cross-domain lookups go through `SECURITY DEFINER` functions.<br>- Keycloak OIDC with Dev Services and a dev realm; self-service signup (verified email; the one-free-domain rule was later removed, §14).<br>- An append-only audit log (later replaced by `xhandler.audit` log lines, §16).<br>- `KeyVault`: PKCS#11 (HSM) for production, a software vault refused in production; envelope-encrypted credentials with master-key rotation (`KeyRotation`).<br>- Certificate import (PKCS#12 parsed in Java, RUC read from the subject; expired, wrong-password and non-RSA keystores refused). A matching RUC is the first ownership proof; the SOL login proof comes in P3.<br>- Two-step signing through the vault (engine prepare → vault → engine finalize; R1).<br>- Default series; Spanish API errors (later pulpcore's DRF bodies, ADR 0018); pagination.<br>- Engine logs carry `trace_id`; `hack/xhandler-e2e.sh` covers the API flow.<br><br>Not in P1: MinIO moves to P3 (files); the PKCS#11 vault is untested until SoftHSM is installed locally; the rotation command goes in the P2 admin CLI. | Done: cross-domain tests fail closed; private keys never reach the engine (the e2e signs through the vault and SUNAT beta accepts); rotation re-wraps without downtime |
| **P2** Job system | Pulp-style tasking + SUNAT resilience | Done:<br>- `job`, `job_schedule`, `worker`; the no-loop state machine; the unblocker as one SQL pass (FIFO per resource, credential slots); claim with `pg_try_advisory_lock(seq)` on the pod's lock connection before the compare-and-set; heartbeat on the lock connection; recovery under `WORKER_CLEANUP` moves interrupted sends to `unknown`; LISTEN/NOTIFY wake-ups; schedules; purge.<br>- `document` (partitioned by issue year) with its retry state, `document_event` (monthly), `document_file`; the reconciler as one SQL function (leases, deadline order, per-endpoint caps, holds per document, company, domain and endpoint); breakers from the last 30 s of `sunat_call`; the fenced three-step attempt (§10.4) with per-type ambiguity resolution and the 1033 digest check; `needs_attention` after 10 identical outcomes or 24 h.<br>- Content-addressed storage (`FileStore`: S3 with SigV4, or a directory in dev/tests).<br>- `/xhandler/api/v1/status`, domain jobs API (Pulp-task shaped, later pulp's tasks), admin API (later superuser endpoints, ADR 0018) and `xhandler-admin`.<br>- The engine's consult, ticket, validity, validation, inspect and CDR endpoints, and the SUNAT fake (§4.1, §19).<br><br>Every cross-domain step is a `SECURITY DEFINER` function. | Done: property test of the unblocker (no overlap, FIFO, slots, no starvation); chaos tests: dead worker → `unknown` → resolved without resending; paused worker keeps its lock and no second attempt runs; lost lock connection stops claims; a stale attempt writes nothing; outage opens the breaker, and the backlog drains through one probe in deadline order |
| **P3** Emit and send (software mode) | Real factura/boleta | Done:<br>- `POST …/documents` with `Idempotency-Key`, the emit permit, and one transaction that numbers, builds, validates (`/v1/validate`), signs through the HSM executor and stores; `signature_log`; buyer capability links and public endpoints; the documents API (list with filters and labels, timeline, files, retry/hold/release, delivered attestation).<br>- Webhooks (outbox, signed CloudEvents, retries, delivery log, redelivery, test events) with the egress guard.<br>- The boleta D+5 → resumen diario fallback (also on 1079) and the RC outcome propagated to its boletas; deadline alerts (`document.delayed`, America/Lima); usage events on acceptance (outbox for P6).<br>- Every company starts on the SUNAT fake; the environment switch; RUC verification by SOL login.<br>- `hack/xhandler-e2e.sh` emits through the API and checks the attempt's trace.<br><br>Not in P3: PDFs and email (P5); the per-line lost-ticket path for summaries (P4). | Done: emit → accepted through the job system; idempotent and concurrent retries give one document; concurrent emits on one series give consecutive numbers with no gaps; an invalid document consumes no number; a boleta answered 1079 goes by RC and follows it; signed webhooks verify |
| **P4** All documents | Complete the set | Done: notes (series follow the affected document; the 2027 one-reference rule in the engine); percepción/retención; GRE through the REST API with its own credentials (SOL user + API client); voiding by RA, RC estado 3 and RR with the delivered guard, the 2027 windows and rollback when the voiding is rejected; the lost-ticket path for summaries; SUNAT/SBS exchange rates and the S/ 700 check in foreign currency; the production switch gate (P3). | Done: every document type emits and is accepted against the fake; voiding accepted and rejected; GRE sent with their own credentials |
| **P5** Delivery and catalogs | Reach buyers | Done: Qute PDFs rendered with OpenHTMLtoPDF (A4, 80/58 mm tickets, SUNAT QR, company logo, Spanish, "pendiente" banner), email (platform sender or customer SMTP, templates, attachments, on request or on acceptance, suppression list, sender-domain verification), the delivery log, domain notifications (documents in exception or at risk, rejected after delivery, expiring certificates, SUNAT outages), buyer portal APIs (capability links, PDF, lookup by data; its CAPTCHA and per-RUC limits later moved to the gateway, §14), catalogs, RUC/DNI lookup with cache. SPF/DKIM/DMARC records belong to the platform's mail provider setup (infrastructure). | Done: a buyer fetches XML/CDR/PDF through the link; emails carry PDF, XML and CDR and are logged; notifications arrive in-app and by email |
| **M1** | **Software-mode beta** | Pilot domains | |
| **P6** Billing, partners and developers | Monetization and DX | Done: plans and cached entitlements with quotas at emit (fail closed to the free plan after 24 h without Lago); usage outbox delivered to Lago; entitlement sync; partner API (domains, usage, branding) with partner members acting on their domains; self-invoicing from Lago's webhook; free-tier limits (no customer SMTP; webhooks need a verified RUC); public API reference; SDK generation (TypeScript, Java); quickstarts; the sandbox (P3) and webhook tools (P3); `/xhandler/api/v1/status` as the status page source. The Lago deployment itself belongs to the infrastructure track. Later removed from the service (§14): plans, entitlements, quotas, the usage outbox, the Lago sync, self-invoicing, the free-tier limits and the partners' usage report; partners themselves were removed later too (§1.2: the hierarchy is Domain → Company). | Done: a partner onboards a domain through the API |
| **P7** PSE mode | Sign for domains | Done: the platform's PSE certificate imported into the vault (`platform_key`, separate from domain keys); a pool of platform SOL users (`platform_credential`, sealed, reads logged) that PSE documents are spread over, each a credential slot; PSE authorization tracking per company (registered by the domain with evidence — a PDF or image of the SOL screen, RUC verified — and counted only once a platform admin approves it; PSE mode needs an approved authorization; revocation waits until no PSE document is pending, is notified, and goes back to software mode); GRE are never signed as PSE; signatures log the platform key used; key rotation re-wraps platform keys and credentials; platform certificates expiring within 30 days alert; the emission mode recorded on each document; the engine's validation gate before signing (as for every document, P3); the rejected-CDR rate per half-year (Lima calendar; per comprobante by creation, summaries and GRE excluded) against the 10%/5% limits — 5% when the PSE registration date is not configured — (report job, metric read from the database, admin API, logged breach); attempts counted per pool member. Platform documents in PSE mode in test environments sign with the PSE key when there is one, else the demo key. | Done: PSE-signed documents accepted against the fake with the platform's certificate and SOL user; rejected rate reported; per-credential attempt counts measured |
| **M2** | **PSE ready** | Feeds C2 | |
| **P8** Adapters and reception | More inputs | Done: UBL XML upload (validated, signed if unsigned, client numbering), SFS TXT (.CAB/.NOT + .DET), the Nubefact-compatible API with per-company tokens, supplier reception with validity checks (now and by a job) and file downloads. | Done: golden-file tests per adapter; uploads, SFS and Nubefact documents accepted against the fake; receptions validated and stored |
| **P9** Tax compliance | SIRE, negociable, reports | Done: SIRE automation (proposal, reconciliation, replacement with SHA-256, tickets, deadline calendar and alerts), conformity tracking (8-day window, polling, webhooks, reminders, guided credit note 13, factoring export), CSV/Excel/SIRE/legacy PLE reports from one row generator, amounts by tax stored per document and reception. Engine: SIRE and conformity clients (R2) and the fake's SIRE and conformity APIs. | SIRE round trip against the fake (SIRE has no beta; production round trip pending C-track credentials); conformity tracked end to end against the stub |
| **P10** OSE | Become an operator | Built, then removed until the PSE system is complete (§1.4); kept in branch `archive/ose`. | — |
| **M3** | ~~OSE ready~~ | Deferred with the OSE role (§1.4) | |
| **P11** GA hardening | Enterprise operations (with the infrastructure track) | Done in this repository: api and worker deployments (zone spread that ignores a lost zone's nodes, PDBs, rolling with no unavailability), NetworkPolicies (private dependencies such as the HSM are explicit overlay patches, `deploy/examples/networkpolicy-private-deps.yaml`) and the egress proxy, the migration Job (Quarkus init-and-exit: Flyway as the owner, then exit), a CloudNativePG example (synchronous standby, PITR, weekly backups), SLO alerts and dashboard (`deploy/monitoring/`; the document and job gauges read a snapshot the `ops.snapshot` job computes every 30 seconds for the cluster), runbooks for every alert plus DR, breach and data protection (`docs/runbooks/`), k6 load tests including outage + drain (`hack/load/`), and the data protection workflows (export, exit and deletion with evidence, retention purge, audit hold, archive plan; later removed for permanent domain deletion as pulpcore, retention being a later enhancement, §13). With the infrastructure track: running the DR drills and restore tests, the OWASP pen test, the load tests at §25 figures and the soak. | Pending (infrastructure track): SLOs met over a soak period; pen-test findings closed; ISO 27001 evidence complete |

### 21.2 xhandler-rust

| Phase | Deliverable | Needed by |
|---|---|---|
| R1 | External-signer mode in xsigner (prepare/finalize) | P1/P3 |
| R5 | Runtime XSD validation in Rust (libxml2, compiled once, thread-local contexts), benchmarked | P3 |
| R2 | Validity, conformity and SIRE clients | P8, P9 |
| R3 | xvalidator, incremental | Partly by P7, complete by P10 |

### 21.3 xhandler-ui (starts after P3)

| Phase | Deliverable |
|---|---|
| U0 | Bootstrap on the pulp-ui-2 blueprint: structure, tooling, rules, skills, ADR process; first ADRs (navigation domain → company, app shell, job reporting); OIDC + generated client + CI running against the service |
| U1 | Domain admin console |
| U2 | Buyer portal, Libro de Reclamaciones link, manual issuing |
| U3 | Partner console (dropped with partners, §1.2) |
| U4 | SIRE and conformity screens |

U0–U4 are done in `ui/`, one UI for xhandler-service and searchpe.

### 21.4 Infrastructure (separate project)

Kubernetes and the cloud are designed in their own project, but on the same timeline:

| Phase | Deliverable | Needed by |
|---|---|---|
| I1 | dev and staging clusters, GitOps, observability stack, SoftHSM/MinIO in dev | P0 |
| I2 | Production: multi-zone Kubernetes, Postgres with synchronous replication and PITR, cross-region replicas, clustered HSM, gateway, egress proxy with static IPs | M1 |
| I3 | DR drills and the region-failover runbook; evidence for ISO 27001 | P11 |

### 21.5 Why this order

- Software mode comes first because PSE is built on its jobs, documents, storage and delivery.
- The job system comes before real sends, because the retry and racing rules must be proven first.
- OSE waits until PSE is complete (§1.4): it needs a complete xvalidator, and its certification needs a working system.

---

## 22. Certification and legal track

This work takes calendar time, so it starts at P0.

| Phase | Work |
|---|---|
| C1 | Incorporate the Peruvian operating company (general regime).<br>Start the ISO 27001 management system (6–12 months; evidence comes from development).<br>Register the personal-data banks with the ANPD and communicate offshore hosting.<br>Draft the data processing agreement and the signing-authorization clause.<br>Libro de Reclamaciones. |
| C2 (after M2) | PSE registration: ISO 27001, 150 UIT of capital, at least 5 employees, platform certificate registered in SOL. |
| C3 | OSE registration: deferred with the OSE role (§1.4). |

---

## 23. Open items

- Which documents SUNAT's consult service (`getStatusCdr`) covers (boletas?) and how GRE queries by document. This affects §9.2.2; verify against SUNAT's web-service manuals.
- SUNAT-side throttling or WAF limits per source IP at hundreds of concurrent calls; static egress IPs (§25).

- The infrastructure/DR project (§25.1): cloud choice (AWS or other), synchronous-replication topology, HSM clustering, region-failover runbook.

- Whether SUNAT requires IOFE-accredited certificates for CPE. The source norms are image-only scans; OCR them or ask counsel.
- The exact article of the Reglamento de Comprobantes de Pago that sets the S/ 700 boleta threshold.
- Whether DU 013-2020 art. 8.2 (tax credit on credit facturas tied to conformity) is still in force.
- HSM vendor and deployment (network HSM vs cloud-agnostic options), and its FIPS level per role.
- Whether being a PSE counts as a "critical activity" under DS 126-2025-PCM (cybersecurity incident duties). Ask counsel.
- Whether to extract a shared engine/mobile facade crate.
- Re-check the §9.2 classification against the newest published workbook (the online copy at cpe.sunat.gob.pe returned 403 to automated fetches; the local copy is v2026-02-12).
- Real per-SOL-user concurrency limits on SUNAT production (§10.2), measured in pilots.
- When a pure-Rust XSD validator can replace libxml2 (R5): run the conformance and benchmark spike once those crates mature.

---

## 24. Resilience to SUNAT failures

SUNAT will fail: outages, slowness, timeouts after accepting a document, garbage responses, authentication-service failures. The architecture assumes this, so **any document can always be retried until SUNAT gives a definitive answer**.

### 24.1 Principles

1. **Intake never depends on SUNAT.** Emit builds, signs and stores locally and replies `201 pending_send`, whatever SUNAT's state.
2. **The document carries its own retry state.**
   - Every non-definitive document has `next_attempt_at` and `attempts`.
   - Jobs are only disposable attempts.
   - The reconciler (§24.2) is the **only** component that creates attempts.
   - Retries therefore survive anything that loses a job: a worker crash, a job that fails because of a bug, a purge, a lost `NOTIFY`, a bad deploy, restoring the job table from backup.
3. **Never give up automatically.**
   - Retries continue until a definitive answer, a permanent error (§9.2), or an explicit hold by an operator or domain.
   - Repeated identical failures are flagged `needs_attention` but still retried every 6 hours (§9.2.4).
   - A document past its legal deadline is still sent, flagged as late; the domain is alerted well before.
4. **Same bytes, always**, except the documented lost-ticket summary case (§9.2.2).
5. **Ambiguity is resolved by asking, not by resending blindly**, using the per-document-type table in §9.2.2.
6. **Retries cost SUNAT nothing while it is down.**
   - Each endpoint has a circuit breaker.
   - While it is open, the reconciler simply leaves that endpoint's documents out of its query. No rows are rewritten, only half-open probes are sent, and recovery isn't a thundering herd.
7. **Ordered drain.** When SUNAT recovers, documents go out **earliest legal deadline first**, within each endpoint's concurrency cap and the credential slots, with jittered backoff.
8. **Manual control.**
   - `POST /documents/{id}/retry` clears the hold and sets `next_attempt_at = now()`.
   - Bulk retry by filter (company, status, date range).
   - Hold or release per document, company, domain or endpoint.
   - The same actions exist as superuser endpoints (§15).
9. **Visibility.**
   - Metrics: backlog size and oldest pending age per endpoint, deadlines at risk, breaker state, drain rate, documents in `needs_attention`.
   - A `document.delayed` webhook and domain notifications (§26.6).
   - A SUNAT health panel in xhandler-ui; on-call paging (§26.4).

### 24.2 Reconciler

- A singleton under `pg_try_advisory_xact_lock(RECONCILE)` runs every second and on `NOTIFY xhandler_reconcile`.
- **Endpoint state.** It alone owns the `sunat_endpoint` rows: breaker state (closed / open / half-open with cap 1) and a fixed, configured concurrency cap (the superuser endpoints only pause and cap). It computes the breaker from the outcomes of the last 30 seconds of attempts. Workers only append to `sunat_call`, so there's no hot row. The half-open probe is a call *started* after the endpoint went half-open, so a late answer to a call started before the outage can't close or reopen the breaker.
- **Lease and create**, in one transaction:

  ```sql
  WITH due AS (
    SELECT id FROM document
    WHERE status IN ('pending_send','in_progress','unknown')
      AND next_attempt_at <= now()
      AND hold_reason IS DISTINCT FROM 'operator'
      AND endpoint NOT IN (:open_or_paused_endpoints)
    ORDER BY deadline_at
    LIMIT :free_capacity            -- per endpoint, from caps and credential slots
    FOR UPDATE SKIP LOCKED)
  UPDATE document d SET next_attempt_at = now() + :lease   -- e.g. 5 minutes
  FROM due WHERE d.id = due.id
  RETURNING d.id;
  -- then insert one attempt job per returned document, in the same transaction
  ```

  - A document never gets a second attempt while one is active: it doesn't look due until the lease expires, the attempt renews the lease when it starts (it may have waited in the queue), and the reconciler skips documents that hold a waiting or running attempt (`reserved_resources @> {document:id}`, served by the partial GIN index). The last check matters when attempts queue behind a credential slot for longer than the lease.
  - The attempt's outcome overwrites `next_attempt_at` (or clears it on a definitive answer), and clears `attempt_job_id`, so recovery never turns a recorded outcome into `unknown`.
  - If the worker dies, recovery fails its job, the lease expires and the next pass retries the document. Documents that follow a summary carry no retry state and are skipped.
- **Index.** A partial index on `(deadline_at) WHERE status IN ('pending_send','in_progress','unknown')`, filtered on `next_attempt_at`. It stays tiny in steady state and holds only the backlog during outages.
- Voiding originals (`voiding`) are not reconciled; their RA/RC/RR document carries the retry state. Boletas moved into an RC have `next_attempt_at` cleared (§9.2.4).
- **Deferred to post-v1, if metrics ask for them:** adaptive concurrency (AIMD) and domain fairness. Facturas have a 3-day deadline, so minutes of unfairness during a drain are harmless.

### 24.3 Testing

The SUNAT fake (§15.2) simulates:

- a full outage;
- partial outages (5xx, timeouts);
- accept-then-timeout;
- 1033 after a lost response, including a 1033 with a different digest;
- lost tickets;
- slow responses;
- recovery.

Tests assert that no document is lost or double-attempted, nothing is sent after a definitive answer, the drain is ordered by deadline, stale workers can't overwrite outcomes, and the backlog drains within the expected time.

---

## 25. Capacity

Target: **thousands of documents per minute**. Design figures: 5,000/minute sustained (about 83/second), 50,000/minute burst at intake.

| Area | Implication |
|---|---|
| Intake | Stateless api pods scale horizontally; emit is local (engine + HSM + database + S3), bounded by an emit semaphore and HSM sessions |
| Engine | 5 ms p99 per document on one core (§15) for one build + validate + sign-prepare/finalize, excluding the HSM signature and localhost HTTP round trips. Scales with pods. |
| HSM | About 85 signatures/second sustained, about 850/second in bursts. Size the HSM cluster for bursts. Keep each domain key unwrapped as a session object, cached per HSM session (LRU). |
| Postgres rows | About 7.2M `document` rows/day, about 2.6B/year, kept 10 years. **`document` is partitioned by issue year** (`LIST (issue_year)`; the uniqueness rule includes that key; series counters are monotonic, so a number can't repeat across years). `document_event` is partitioned by month. `ensure_partitions()` creates the coming partitions daily, and default partitions catch anything outside them. Partitions are reached only through their parent, whose row-level security applies; the app role has no rights on them. `job` is not partitioned: it is purged and stays small. `delivery` becomes monthly partitions through an expand/contract migration when their volume asks for it (§15.1). Large JSON (`input_json`, `enriched_json`) lives in S3, not in rows. |
| Postgres writes | About 15–20 rows per document: roughly 1.5k writes/second sustained, over 7k/second during intake bursts. Size and benchmark the primary for that. `NOTIFY`s are coalesced to one per transaction. |
| SUNAT drain | Roughly 85 documents/second at ~1–2 s latency needs about 100–200 calls in flight across credentials. PSE needs a large enough pool of platform SOL users. |
| Outage backlog | 4 hours at 5,000/minute is about 1.2M pending documents. Draining at about 200/second while intake continues at about 83/second clears it in about **3 hours**, earliest deadline first. |
| SUNAT-side limits | SUNAT may throttle or block per source IP at hundreds of concurrent calls. Egress uses static IPs. The real limits are measured in pilots (§23). |
| S3 | Several objects per document (XML, CDR, JSON, PDF on demand). Content-addressed, so duplicates are free. |

P11 load tests run at these figures, including an outage followed by a drain.


### 25.1 Disaster recovery

**Targets: lose nothing (RPO = 0) and no downtime (RTO ≈ 0).**

- **Who provides them.** The infrastructure layer delivers these targets: Kubernetes plus the cloud provider (e.g. AWS), designed and operated separately from the application.
- **What "no downtime" means in practice.** Literal zero downtime isn't physically achievable. The target is automatic failover in seconds that no domain notices: in-flight requests may be retried, but none are lost.
- **What the application guarantees.** It is built so that any infrastructure failover is safe.

**Infrastructure layer (separate project):**

| Component | Requirement |
|---|---|
| Postgres | **Synchronous replication** to at least one standby in another zone (CloudNativePG synchronous standbys, or Aurora/RDS Multi-AZ with synchronous commit). A commit is acknowledged only once it is on two zones, which gives RPO = 0. Automatic failover; point-in-time recovery to object storage; a cross-region replica for regional disasters. |
| Object storage | Multi-zone by default (S3); cross-region replication for files (XML, CDR, JSON). Content-addressed, so replication is idempotent. |
| HSM | A clustered HSM across zones, with key material replicated within the cluster. Domain keys are wrapped and stored in Postgres (§6), so they are covered by its replication. |
| Kubernetes | api, worker and engine pods spread across at least three zones (topology spread constraints, PodDisruptionBudgets); rolling deploys; no single-replica components. |
| Keycloak, gateway, egress proxy | Each with several replicas across zones, and its own database replicated the same way. |
| Region failover | Documented and drilled (P11). Promoting the cross-region replica is a deliberate operator decision, because the remote region is asynchronous. |

**Application guarantees (this design):**

- **Stateless pods.** All state is in Postgres, object storage or the HSM, so losing any pod or zone loses no data.
- **A commit means durable.** A `201` on emit is returned only after the transaction commits, and with synchronous replication that means it's on two zones. A document that was answered can't be lost by a failover.
- **Failover-tolerant connections.**
  - Database connections retry on failover with backoff.
  - The lock connection's loss is handled as in §10.4: finish in-flight calls, write fenced outcomes, exit, restart.
  - Recovery and the reconciler's lease (§24.2) resume every interrupted attempt, so no SUNAT send is lost and none is duplicated.
- **Idempotent clients.** `Idempotency-Key` (§11.1) lets clients safely retry requests that failed during a failover.
- **Fencing and document state** (§9.2, §10.4) make work interrupted at any point safe to resume.
- **Tests.** Chaos tests in staging (§15.2) include failing over Postgres, losing a zone and restarting the HSM during load, and assert no lost or duplicated documents.


---

## 26. Operations, support and developer experience

### 26.1 Support access

- Platform operators are pulpcore's superuser: the `platform-admin` realm role bypasses RBAC (§6, ADR 0018), so it can read domain data; there are no support sessions or support role, every action on domain data is audited, and the domain still shares what a support case needs (a document's serie and number, its SUNAT answer).
- There are no support sessions (operators browsing a domain read-only after its approval): they were removed to keep the service to SUNAT SEE-Del Contribuyente and PSE work.

### 26.2 Developer experience

- A public API reference generated from the OpenAPI spec (`/q/openapi`, `/q/swagger-ui`, public). The superuser endpoints are part of it (and of the SDKs); anyone else gets 403 from them.
- SDKs generated for **TypeScript and Java** in v1 (`sdk/generate.sh`, CI workflow `sdk.yml`); other languages later, from the same OpenAPI spec. Publishing them to npm and Maven Central is part of the release process.
- Quickstarts in Spanish: `docs/quickstarts/`.
- **Sandbox**: every new domain starts on the **SUNAT fake**, with deterministic answers (accepted, rejected, 1033, outage). SUNAT beta is opt-in and uses the domain's own SOL user. The shared demo credential would give every domain a single slot (N = 1), about one document per second for the whole platform.
- Quickstarts per integration style: ERP, POS, the Nubefact adapter.
- Webhook tools: a test-event sender, delivery logs and redelivery.
- A public status page for platform and SUNAT health.

### 26.3 Release and deployment

- Environments: `dev` (Dev Services: a PostgreSQL per app, one Keycloak on :8180 shared by xhandler-service and searchpe, Mailpit, Grafana LGTM on request), `staging` (SUNAT beta, production-like), `production`.
- GitOps (Argo CD) with container images signed and scanned in CI.
- Rolling deploys under the expand/contract migration rule (§15.1).
- **The Kubernetes operator is the supported install path** (`operator/` in the monorepo, OLM bundle). Its `XHandler` kind (`xhandler.openubl.io/v1alpha1`) deploys the api and worker Deployments with the engine sidecar, the migration Job (run before the Deployments roll on an image or database change), the optional egress proxy and NetworkPolicies, and the UI with its Ingress. The `Searchpe` kind (`searchpe.openubl.io/v1alpha1`) deploys searchpe as its own pod. `deploy/base` and `deploy/monitoring` stay as the Kustomize reference for installs without OLM.
- Images, all from one release tag: `searchpe`, `searchpe-operator`, `xhandler-service`, `xhandler-engine`, `xhandler-ui`, plus the operator bundle and catalog; `nightly` from `main`.
- The engine's xhandler-rust dependency is pinned by revision. Bumping it is its own PR, gated on the golden files and the engine benchmarks.
- Feature flags only for staged rollouts, not for regulation dates (§3.1).

### 26.4 Tool choices

| Need | Choice |
|---|---|
| Metrics, logs, traces | Prometheus + Grafana, Loki, Tempo (through the OpenTelemetry Collector) |
| Alerting and on-call | Alertmanager → an on-call pager (PagerDuty or Opsgenie); runbooks linked from every alert, including "documents stuck in needs_attention" |
| API gateway (rate limits, bot protection, CAPTCHA on public endpoints) | Envoy Gateway (Kubernetes Gateway API) |
| Platform secrets and the HSM PIN | External Secrets Operator from the platform vault; the HSM PIN is never in images or Git |
| Egress proxy (§16) | A dedicated proxy deployment plus Kubernetes NetworkPolicies. The base ships Squid (`deploy/base/egress-proxy.yaml`: CONNECT to public port 443 only) for SUNAT through `HTTPS_PROXY`; the pods' NetworkPolicy allows public addresses only on 443 and the SMTP ports, on top of the app's and the engine's own checks. Static egress IPs come from the cluster's NAT. |
| Database HA | A Postgres operator (CloudNativePG) with point-in-time recovery to S3 |

### 26.5 Email deliverability

- The platform sender domain has SPF, DKIM and DMARC.
- Domains with their own domain verify it through DNS records (DKIM/SPF) before sending as that domain.
- Bounces and complaints are processed: the provider's reports reach a superuser endpoint, the address is suppressed per domain (`email_suppression`), and the domain sees and can remove suppressions.
- A domain proves its own domain with a DNS TXT record (`_xhandler.<domain>`, `xhandler-verification=<token>`).

### 26.6 Domain notifications

Email (to the domain's notification address) and in-app (`…/notifications`), separate from webhooks, configurable per domain and kind (`…/notification-preferences`). Written in the event's transaction; emails go out as jobs:

- documents in `exception`;
- documents delayed or at risk of missing a deadline;
- rejected documents that had already been delivered;
- certificate expiring in 30, 7 or 1 days;
- PSE authorization revoked;
- conformity objected;
- SIRE deadlines;
- SUNAT outage started or ended (debounced: "down" after 5 minutes with the breaker not closed, "up" only after a "down").

### 26.7 Exchange rates

A daily job imports the SBS/SUNAT exchange rate (purchase and sale) from SUNAT's public file (`xhandler.exchange-rates.url`, `dd/MM/yyyy|compra|venta|`) into `exchange_rate`; a day without a published rate uses the latest earlier one. It's used for the S/ 700 boleta check (foreign-currency boletas are checked at emit at their own `tipo_cambio`, or the day's selling rate, since the engine's rule only knows PEN), the PEN equivalents in reports, and as a default `tipo_cambio` on manual issuing (`GET /xhandler/{domain}/api/v1/exchange-rates?date=`).

### 26.8 Signup and abuse controls

- Signup needs a verified email. Until a company's RUC is verified (§6), it can't send to SUNAT production nor email test documents.
- The service guards SUNAT, not usage: at most 5 failed SOL verifications per RUC per hour across domains (§6), so the platform is no password-guessing oracle. Nothing outside the service can see that count.
- Everything else is outside the service (§14): signup and API rate limits per IP, account and domain at the gateway, bot protection on the public endpoints, how many domains a person may have, and abuse signals (many domains from one source) flagged for review.

### 26.9 Repo conventions

- The monorepo (searchpe, xhandler, operator, ui; one top-level directory per service) has one `AGENTS.md` at its root, mirroring xhandler-rust's conventions:
  - SUNAT and domain concepts in Spanish (`Detalle`, `tipoComprobante`), infrastructure in English (`Job`, `Worker`, `…Service`, `…Repository`, `…Error`);
  - acronyms as words (`Igv`, `Sunat`, `Ruc`);
  - Java naming per Google Java Style.
- **User-facing text (UI, API error messages, emails, PDFs) is Spanish.** Logs and code are English.
- xhandler-ui follows pulp-ui-2's rules and skills (§18).

---

## Appendix A. Patterns taken from pulpcore

| pulpcore | Here |
|---|---|
| `BaseModel` (UUIDv7 `pulp_id`, created/updated) | UUIDv7 ids and timestamps on every table |
| `Domain`: multi-tenancy in every uniqueness rule, encrypted settings, protected deletion; named by a slug in the path | `domain` (plus company), the same rules, the same name rule and path |
| Tasking: Postgres as the only source of truth, no-loop state machine, exclusive/shared resources, FIFO, heartbeats, abandoned-task cleanup, LISTEN/NOTIFY, `TaskSchedule`, purge | §10 |
| `pulpcore-api` / `pulpcore-worker` from one codebase | `api` / `worker` roles of one image |
| Correlation id in logs and on tasks; OTel metrics, including unblocked-waiting tasks | §15 |
| Status endpoint (versions, workers, database, storage) | `/xhandler/api/v1/status` |
| CloudEvents for task status on Kafka | CloudEvents webhooks |
| `EncryptedJSONField` + MultiFernet + `rotate-db-key` | Envelope encryption with several master keys + `rotate-keys` |
| Content-addressed artifacts (sha256) | Content-addressed files; a deleted domain's files go with it |
| 202 + task href, labels, PRN identifiers, generated bindings | §12 |
| Management commands (data repair, reset admin password) | Superuser endpoints (§15); passwords in Keycloak |

**Not taken:** the plugin system, the Redis worker, the content-serving app, and chunked uploads. Access policies are taken: stored as data (`access_policy`), synced from each viewset's default at startup unless customized, and managed through pulpcore's AccessPolicy API (`access_policies/`, list, update, `reset`; superuser-only).
