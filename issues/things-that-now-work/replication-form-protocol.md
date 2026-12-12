# Replication sent the wrong request to `/bin/replicate.json`

**Status:** fixed (2026-11-28)
**Affects:** `replicate publish/unpublish/status/queue`, MCP `aem_replicate_*`, `recipe site-launch` and `recipe asset-batch` publish steps — all AEM versions
**Why:** `ReplicationApi` posted a JSON body with invented commands (`status`, `agents`, `queueStatus`); the servlet reads form fields `cmd`, `path`, `agentId`.
**Symptoms:** every publish got 400 "path parameter is missing"; callers saw only `false`, so recipes skipped publishing silently and the CLI printed "(Use --mock or --dry-run for demo)".
**Fix:** form POST; status from `cq:lastReplicated*`; agents and queue from `/etc/replication/agents.author`; AEM's `status.message` is surfaced on failure. Verified on a local SDK author with the publish agent pointed at a local receiver.
