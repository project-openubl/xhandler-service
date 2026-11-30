# Data protection workflows

## Data-subject requests (access, rectification, cancellation, opposition)

The service holds no request records: data-subject requests are out of its scope (DESIGN.md §16).
The domain is the controller. A request that reaches the platform (email, support) is forwarded
to the domain's notification email within 3 days (our duty as processor), with the person's
identity document and what they ask. The domain answers with its own tools (document list,
exports). Electronic documents can't be erased while tax law requires keeping them; cancellation
is answered on that basis by the domain.

## Domain exit

1. The domain exports everything: `POST /api/v1/domains/{domain}/exports` → parts (one ZIP per issue
   month with XML, CDR, PDF and JSON, plus an index).
2. It leaves: `POST /api/v1/domains/{domain}/exit {confirm_name}` (OWNER; needs an export from the last
   30 days). The domain is suspended; deletion is scheduled 2 years later.
3. The daily `domains.exit-deletion` job deletes files and rows and records the evidence in
   `domain_deletion` (counts per table, files deleted).
4. Exceptions: `PUT /api/admin/v1/data-protection/domains/{domain}/archive-plan {"archive_plan": true}` keeps it;
   `PUT …/audit-hold {"audit_hold": true}` blocks any deletion during a tax audit;
   `POST …/exit/cancel` brings it back before the deletion.

## Retention

The daily `retention.purge` job deletes documents older than the domain's `retention_years`
(full years after the issue year), never under an audit hold. Archive tiers for old files are an
object-storage lifecycle rule (infrastructure).
