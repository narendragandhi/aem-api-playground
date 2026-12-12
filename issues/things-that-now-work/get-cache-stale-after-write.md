# Cached GETs went stale after writes

**Status:** fixed (2026-11-28)
**Affects:** MCP server, interactive shell, GUI and `replicate queue --watch` — any long-lived client
**Why:** `AemApiClient` cached every GET for 5 minutes, never invalidated the cache on writes, and ignored the configured TTL.
**Symptoms:** an MCP agent that created a tag or published a page saw the old state for up to 5 minutes; `--watch` froze.
**Fix:** every write clears the cache, the configured TTL is honoured, and `--watch` polls uncached.
