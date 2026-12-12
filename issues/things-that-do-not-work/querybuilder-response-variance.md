# `tags` and `users` depend on QueryBuilder response quirks

**Status:** partially works
**Affects:** `tags` (search), `users`, `groups` — all AEM versions
**Why:** both rely on `/bin/querybuilder.json`, which exists on all AEM 6.x
and Cloud Service instances, but response formats can vary slightly between
major versions.
**Symptoms:** list output may be missing or inconsistently shaped when
pointed at a different AEM major version than the one the response parser was
tested against.
**Workaround:** validate against your target version; run the command in
`--dry-run` or `--mock` first and compare the live response shape.

**Also (verified 2026-11-28, local AEM SDK author):** `orderby=path` combined with `p.guessTotal=true`
answers HTTP 500. `aem-api query` adds `p.guessTotal` whenever the limit is unbounded, so
`query ... --param orderby=path` with no limit fails. Workaround: set a limit, or order by a property
(`orderby=@jcr:created` works).
