---
name: api-error-display
description: A failed request shows what failed in the UI's words ("No se pudo …") and the server's own message and detail as returned; xhandler's errors are pulpcore's (DRF) bodies; field errors go to their fields. the UI never branches on a message; form submissions fail inside the form, other actions as toasts.
status: Accepted (superseded in part by 0018)
---

# 0006. How API errors are shown

## Context

xhandler-service answers errors as pulpcore does (Django REST framework's shape): `{ detail }`
for most, and for a validation error a 400 with the messages under each invalid field and the
rest under `non_field_errors` (the first one the reason, the next ones its precision, e.g. a
SUNAT code). Messages are Spanish; there is no error code on the wire. searchpe answers `{ message }` or a framework
body. A request can also fail without an answer (network, proxy), and a toast alone loses the
server's explanation.

## Rules

- [ ] A failure names what failed, in the UI's words: "No se pudo …" (and says nothing changed
      when that is the case).
- [ ] Under it, the server's reason as returned (`detail`, or the first validation message),
      then the other messages in smaller text when present. The UI never rewrites a server
      message.
- [ ] A form shows a field's validation messages on that field (a taken name on the name); a
      screen that must tell two refusals apart reads the resource again (a draft's status), never
      the message text.
- [ ] With no answer from the server the UI says it couldn't reach it; a 403 without a message
      says the user lacks permission; an HTML error page is never shown as text.
- [ ] A form's submission error shows inside the form, which stays open with its values; a
      success closes it. Other actions report failure in a danger toast, and success in a toast
      when the result isn't visible on screen.
- [ ] A list or page that fails to load shows an error state in place of its content; a 404
      shows "no existe", whatever the reason.

## Consequences

- Support can match what the user saw with the server's logs through the server's own words.
- The backend owns its Spanish error texts; the UI only adds the "what failed" line.
