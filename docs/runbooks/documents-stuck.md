# Documents stuck (past deadline, exception, unknown)

Each document has a SUNAT deadline (DESIGN.md §3.1). `xhandler_documents_past_deadline` counts
documents without a final answer past it; `exception` documents need the domain (credentials,
data) or the platform; `unknown` ones wait for SUNAT's status.

## Look

```bash
api GET /api/v1/status               # workers, queue depth, health
api GET /xhandler/default/api/v1/sunat-endpoints      # breakers, caps, holds per SUNAT endpoint
```

## Actions

- **An endpoint's breaker is open or held** (`/endpoints`): SUNAT is failing there; see
  [sunat-outage.md](sunat-outage.md). `api POST /xhandler/default/api/v1/sunat-endpoints/<id>/release` after a manual hold.
- **Exceptions from one domain's credentials** (codes 0101–0106, 0111, 0154): the domain was
  notified; nothing to do unless it asks for support. Never resend with other credentials.
- **Documents unknown for long**: the reconciler asks SUNAT (status/CDR) with backoff. If the
  consult service itself is down, they wait; `api POST /xhandler/<domain>/api/v1/documents/<id>/retry` forces an
  attempt after it's back (an ambiguous document is checked, never blindly resent).
- **Stuck in progress after a crash**: `api POST /xhandler/default/api/v1/repair/requeue-stuck` (idempotent;
  fencing prevents duplicates).
- **Deadline passed anyway**: the domain was alerted (deadline alerts). Boletas past D+5 go to a
  resumen diario automatically.
