# Local emulator API coverage

**Status:** partially works

**Affects:** `emulator` and clients pointed at its loopback URL.

**Why:** The emulator models content beneath `/content` in a lightweight JSON store.
It implements selected HTTP contracts for local development and testing.

**Symptoms:** Assets, Content Fragments, workflows, replication, package
management, and rendering HTML return unsupported-route errors. The server
does not model AEM authentication, ACLs, templates, or JCR node type constraints.
Query Builder implements exact node-type and property comparisons, substring
search on node and `jcr:content` properties, and pagination with exact counts.
Unsupported predicates return HTTP 400. Content writes require an existing
parent. Subtree copies and moves require an unused destination. Property writes
accept scalar values and arrays of scalars, and support `@Delete`.

Screens inventory and Guides output preset discovery read fixture-backed data.
The emulator does not run device actions, Guides translation jobs, or output
generation. The CLI calls Adobe's documented Guides endpoints for live work.

**Workaround:** Point integration tests that need those behaviors at an AEM SDK
author or an AEM environment with the relevant services enabled.
