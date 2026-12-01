# HSM restart, signing failures, key rotation

Domain keys are wrapped in Postgres and unwrapped only inside the HSM; the platform's PSE
key is an HSM object (DESIGN.md §6).

- **HSM restart / cluster member lost**: signing calls fail fast and emits answer 503 `busy`;
  documents already accepted keep flowing (sends don't sign). Sessions are re-opened on the next
  call. Confirm with a test emit in the staging domain.
- **PIN or module misconfigured** after a deploy: the pods log PKCS#11 errors at start; fix the
  `xhandler-hsm` secret / module volume in the overlay.
- **Master key rotation**: `api POST /xhandler/default/api/v1/keys/rotate` re-wraps every secret, domain key,
  platform credential and platform key with the current master key. Run it after adding the new
  master key, before retiring the old one.
- **Platform certificate expiring** (alert 30 days before): import the new PSE certificate
  (`POST /xhandler/default/api/v1/pse-platform/certificate`) and register it in SOL first.
