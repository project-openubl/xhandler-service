# PSE rejected-CDR rate high

RS 199-2015 art. 7: rejected CDRs of documents the platform signs as PSE must stay at or under
10% the first year and 5% afterwards, per half-year. The alert warns at 4%.

```bash
curl -s -H "Authorization: Bearer $TOKEN" "$URL/xhandler/default/api/v1/pse-platform/rejected-rate" | jq
```

- Find which domains and codes drive it (the superuser endpoints' identifiers and codes; the domain shares
  the documents) and help them fix their data; repeated rejections from one domain may justify
  pausing its PSE mode (`PUT …/pse/mode` back to software, with notice).
- Validation gaps on our side (a rule the engine doesn't check yet) are bugs: add the rule (R3).
