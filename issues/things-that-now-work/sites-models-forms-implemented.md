# `sites`, `models list/get` and `forms list` were placeholders

**Status:** fixed (2026-11-27/28)
**Affects:** `sites list/pages`, `models list/get`, `forms list` — all AEM versions
**Why:** the commands printed "API client not fully implemented" even against a live AEM.
**Fix:** `sites` walks `cq:Page` via the Sling JSON renderer; `models` reads `cq:Template` models under `/conf`
(Query Builder, no `orderby`: combined with `p.guessTotal` the SDK answers 500); `forms` lists
`/content/dam/formsanddocuments` and classifies adaptive forms, interactive communications, fragments, XDP/PDF.
Verified on a local SDK author with the Forms add-on.
