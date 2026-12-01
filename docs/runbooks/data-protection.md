# Data protection workflows

## Data-subject requests (access, rectification, cancellation, opposition)

The service holds no request records: data-subject requests are out of its scope (DESIGN.md §16).
The domain is the controller. A request that reaches the platform (email, support) is forwarded
to the domain's notification email within 3 days (our duty as processor), with the person's
identity document and what they ask. The domain answers with its own tools (document list,
exports). Electronic documents can't be erased while tax law requires keeping them; cancellation
is answered on that basis by the domain.

## Domain deletion

1. Before deleting, the domain exports what it must keep: `POST /xhandler/{domain}/api/v1/exports`
   → parts (ZIPs with XML, CDR, PDF and JSON, plus an index). The service enforces no retention
   (DESIGN.md §13): keeping the copies is the domain's duty.
2. Its owners delete its companies, then the domain: `DELETE /xhandler/default/api/v1/domains/{pk}` (`delete_domain`)
   answers `202`; the domain shows as deleting until the `domains.delete` job has deleted its
   files and every row, the domain's own included. Nothing is kept.
3. A failed `domains.delete` job leaves the domain `deleting`: read the job's error and enqueue
   it again once the cause is fixed.
