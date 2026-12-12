# AEM API CLI

**The command line for Adobe Experience Manager.** One jar, nothing to
install on AEM, every generation of AEM (6.x, AMS, AEMaaCS) — plus an MCP
server that lets Claude operate AEM *and know what it doesn't know*, instead
of hallucinating Adobe APIs.

**The scenario this solves:** a content team just pointed their next project
at AEM as a Cloud Service while their 6.5 content lives on-prem.

```bash
aem-api connect --env prod                 # once; AES-256-GCM encrypted creds
aem-api sites pages -p /content/we-retail  # works on 6.5 (classic surface)
aem-api recipe package-migrate             # pull content from 6.5, land on Cloud author
aem-api --mock cf list                     # learn the whole surface with zero AEM
```

…or hand the same job to Claude via the [MCP server](#mcp-server-for-claude-code) —
same capability, plus guardrails: the agent tracks per-command version
compatibility in [`issues/`](issues/) and refuses what it can't prove.

## Two tools, two operating models

This repo contains two distinct tools with different contracts. Keep them
apart in your head — and in your runbooks:

1. **AEM HTTP tools** — CLI commands, Studio GUI, interactive shell, MCP server,
   and recipes connect to AEM over HTTP. The local emulator serves selected
   content APIs for integration tests. Use `--mock` to explore individual
   commands with sample responses.

2. **Offline repository maintenance** — `oak` and `oak-upgrade` only. Wraps
   the Apache oak-run / oak-upgrade jars against the **segment store on the
   AEM host's disk**. Different contract: AEM must be **stopped** on the
   target host, you need **shell access to that host**, and the tool jar must
   **match the repository's Oak version** (see `oak detect`). Details in
   "Oak maintenance" below.

The only bridge between them is `oak detect`, which reads the running
instance's Oak version so you can pick the right offline jar.

## Why This Tool?

| Pain Point | Solution |
|------------|----------|
| Writing curl scripts for every API call | Pre-built commands for 20+ AEM APIs |
| Managing multiple AEM environments | `aem-api connect --env dev/prod/local` |
| Plain text credentials in scripts | AES-256-GCM encrypted credentials |
| No scripting for API results | Unix-style piping: `cf list \| grep foo` |
| Slow API exploration | Interactive shell with completion |

## Comparison

| Feature | This Tool | cURL | Postman | ACS Commons |
|---------|-----------|------|---------|-------------|
| AEM-specific commands | ✅ | ❌ | ❌ | ✅ |
| Piping/Chaining | ✅ | ✅ | ❌ | ❌ |
| Encrypted credentials | ✅ | ❌ | ⚠️ | ❌ |
| Shell completion | ✅ | ❌ | ❌ | N/A |
| AI assistance | ✅ | ❌ | ❌ | ❌ |
| No AEM dependency | ✅ | ✅ | ✅ | ❌ |

## Quick Start

### Try the local demo

From the `aem-api` directory, run the workflow with Java 21, Bash, and curl.
The runner builds the jar with Maven and uses the Maven wrapper if `mvn` is
unavailable.

```bash
bash examples/run-content-review.sh
```

The runner starts an emulator on a free loopback port with a temporary profile
and sample content. It previews the review, updates two pages, and verifies
that a rerun updates zero pages. It shuts down the emulator and removes the
temporary profile on exit. Pass `--no-build` to reuse an existing jar.

### Connect to an AEM instance

```bash
# Build (use ./mvnw if you don't have Maven installed)
mvn package

# Run
java -jar target/aem-api-1.0.0.jar --help

# Connect to a running local AEM SDK author
java -jar target/aem-api-1.0.0.jar connect --env local --url http://localhost:4502 --user admin --password admin --save

# List content fragments
java -jar target/aem-api-1.0.0.jar cf list --path /content/dam/my-project

# Interactive mode
java -jar target/aem-api-1.0.0.jar shell
```

## AEM API Studio (GUI)

A full-featured visual interface is included for users who prefer a graphical dashboard over the terminal.

### Features
- **Dashboard**: Quick view of environment health and active tasks.
- **Content Browser**: Explore Assets and Content Fragments with a visual tree and property inspector.
- **Sites & Pages**: Browse site structure and pages.
- **Package Manager**: View and refresh CRX packages.
- **GraphQL Editor**: Test and execute GraphQL queries with variables.
- **Workflow Monitor**: Track and manage running workflow instances.
- **Recipe Runner**: Execute multi-step automation sequences visually.
- **AI Agent**: Agent-assisted operations.
- **Audit & Cache**: Audit and cache controls.
- **Integrated Console**: See the raw CLI logs and HTTP traffic in real-time.

### Launching the Studio
```bash
# Standard Launch
java -jar target/aem-api-1.0.0.jar gui

# Mock Mode (Explore without a server)
java -jar target/aem-api-1.0.0.jar --mock gui
```

### Extending the Studio
The Studio is built around a small view registry. Every sidebar entry is a
`JPanel` registered through [`AemStudioGui.addView(label, panel)`](src/main/java/com/aemtools/aem/gui/AemStudioGui.java);
the sidebar order and the `CardLayout` derive from the same registry, so
adding a new view is one call:

```java
AemStudioGui gui = new AemStudioGui();
gui.addView("Assets", new MyAssetsPanel());
```

The card id is derived from the label (`"Assets"` → `ASSETS`). Views must be
registered before `show()`. The GUI interaction test
([`AemStudioGuiInteractionTest`](src/test/java/com/aemtools/aem/gui/AemStudioGuiInteractionTest.java))
iterates the registry, so any added view is covered automatically.

## Piping & Chaining

```bash
# Filter results
aem-api cf list | grep my-fragment

# Chain on success
aem-api assets list --path /content/dam && aem-api replicate publish

# Format output
aem-api cf list | json
aem-api cf list | table

# Export results
aem-api cf list | export results.txt
```

## Oak maintenance (oak-run / oak-upgrade)

This is the **offline repository-maintenance tool** from "Two tools" above —
a separate operating model from the REST surface. Everything in this section
runs the Apache [oak-run](https://github.com/apache/jackrabbit-oak/tree/trunk/oak-run)
and [oak-upgrade](https://github.com/apache/jackrabbit-oak/tree/trunk/oak-upgrade)
jars locally on the AEM host — **AEM must be stopped on the target host**, and
the jar must match the repository's Oak version.

```bash
# 1. Find the Oak version of a running instance (reads /system/console/bundles.json)
aem-api oak detect --env local

# 2. Persist the matching jar (or set AEM_API_OAK_RUN, or pass --jar each time)
aem-api config defaults --oak-run-jar /path/to/oak-run-<version>.jar

# 3. Run offline operations (refuses if a local AEM instance is reachable, unless --force)
aem-api oak check    --store crx-quickstart/repository/segmentstore
aem-api oak compact  --store crx-quickstart/repository/segmentstore --heap 4g
aem-api oak checkpoints --store ... --action rm-unreferenced
aem-api oak index    --store ... --reindex --index-paths /oak:index/cqPageLucene --fds-path ...
aem-api oak backup   --store ... --target ./backup
aem-api oak export   --store ... -p /content/dam/myproject -o ./export --blobs

# 4. Migrate content between offline repositories (oak-upgrade)
aem-api oak-upgrade --jar /path/to/oak-upgrade-<version>.jar \
  --source old/crx-quickstart/repository/segmentstore \
  --target new/crx-quickstart/repository/segmentstore \
  --include /content/we-retail --exclude /var --heap 8g
```

Jar resolution precedence for both tools: `--jar` flag > `AEM_API_OAK_RUN` /
`AEM_API_OAK_UPGRADE` env vars > saved defaults (`config defaults
--oak-run-jar/--oak-upgrade-jar`). See
[`issues/things-that-do-not-work/oak-tools-unverified-on-live-stores.md`](issues/things-that-do-not-work/oak-tools-unverified-on-live-stores.md)
for the current verification status of these wrappers.

## Security

- **Credentials**: Encrypted with AES-256-GCM
- **Master key**: Stored in `~/.config/aem-api/.key`
- **HTTPS enforcement**: `--https-only` flag
- **Input validation**: Path traversal, injection prevention

## Commands

| Command | Description |
|---------|-------------|
| `shell` | Enter interactive shell mode |
| `connect` | Connect to an AEM environment (basic auth / OAuth / IMS) |
| `cf` | Content Fragment CRUD |
| `assets` | DAM asset management |
| `sites` | Browse sites and page trees (`list`, `pages`) |
| `screens` | Inspect Screens projects, locations, or displays as Siren JSON |
| `guides` | List DITA output presets, create translation projects, start output generation, and read status |
| `translation` | Compare the page paths of two Sites language copies |
| `forms` | List adaptive forms, interactive communications, fragments, XDP/PDF |
| `config` | Configuration management (environments, defaults) |
| `graphql` | GraphQL queries (adhoc + persisted) |
| `folders` | DAM folder operations |
| `tags` | Tag management (create, merge, apply, usage) |
| `workflow` | Workflow operations (list, start, terminate, inbox, stats) |
| `users` | User & group management |
| `replicate` | Publish, unpublish, status, queue |
| `packages` | Package management |
| `models` | List Content Fragment Models and show their fields |
| `audit` | Audit log & API cache operations |
| `agent` | AI-powered assistant (OpenAI / Anthropic / Ollama) |
| `completion` | Generate shell completion scripts |
| `gui` | Launch the AEM API Studio (desktop GUI) |
| `recipe` | Predefined multi-step recipes (site-launch, content-backup, …) |
| `query` | Generic Query Builder searches (`/bin/querybuilder.json`) |
| `jcr` | Generic JCR node operations (get/save/delete/copy/move via Sling POST servlet) |
| `openapi` | Explore Adobe's hosted OpenAPI specs and generate mock responses from them |
| `emulator` | Serve stateful AEM content APIs over loopback for local development and CI |

> `oak` and `oak-upgrade` are **not part of this remote surface** — they are
> the offline repository-maintenance tool with its own operating model; see
> "Oak maintenance" below.

### Local emulator

Run a stateful HTTP endpoint for integration tests and recipe demos. Clients
can use the same HTTP paths for the supported operations.

```bash
java -jar target/aem-api-1.0.0.jar emulator --seed examples/content-review-seed.json
```

The server prints its URL and stays in the foreground. In another terminal:

```bash
export AEM_API_URL=http://127.0.0.1:4580
curl -fsS "$AEM_API_URL/_aem/health"
curl -fsS "$AEM_API_URL/_aem/capabilities"
java -jar target/aem-api-1.0.0.jar sites pages --path /content/review-demo
java -jar target/aem-api-1.0.0.jar recipe content-review --path /content/review-demo
java -jar target/aem-api-1.0.0.jar recipe content-review --path /content/review-demo --apply
```

`content-review` queries for descendant pages, reads each `jcr:content` node,
and proposes `ready` or `needs-title` based on the title. With `--apply`, it
writes changed `reviewStatus` values, reads them back, and reports the outcome
for each page. Reruns skip pages whose status already matches. If a step fails,
the recipe stops and reports the completed steps. Earlier writes are retained.

- The default is in-memory storage with a `/content/demo` page. Use
  `--seed <file>` to load an initial JSON fixture. The top-level `nodes` object
  maps absolute paths to properties. Include `/content` and each parent node.
- Use `--state-dir <directory>` to retain content across restarts. On first
  launch it writes `state.json` from the seed or built-in content. On later
  launches it loads that state. Each emulator process needs its own directory.
- Use `--port 0` for an OS-assigned port. CI can read the printed URL and wait
  for `GET /_aem/health` to report `ready`.
- The emulator supports node JSON selectors, property writes in JSON or
  URL-encoded forms, and subtree delete, copy, and move under `/content`.
  Query Builder supports path, exact primary type, a single property filter,
  basic case-insensitive substring search, pagination, and simple or full hits.
  See the [emulator fidelity limits](issues/things-that-do-not-work/emulator-api-coverage.md).

The recipe runs through the existing HTTP recipe engine. For repository-local
transformations on a Sling runtime with the bundle installed, [Apache Sling
Pipes](https://sling.apache.org/documentation/bundles/sling-pipes.html) can
chain resource readers, filters, and writers.

The emulator covers [Sling content operations](https://sling.apache.org/documentation/bundles/manipulating-content-the-slingpostservlet-servlets-post.html)
and a subset of the [Query Builder API](https://experienceleague.adobe.com/en/docs/experience-manager-cloud-service/content/implementing/developing/full-stack/search/query-builder-api).
Use an AEM environment for live compatibility checks and for services such as
the [AEM Cloud Service OpenAPIs](https://developer.adobe.com/experience-cloud/experience-manager-apis/).

### Multilingual release rehearsal

Run the local example from `aem-api`:

```bash
bash examples/run-content-review.sh --release
```

The recipe checks a Sites source and target language tree, a named Guides output
preset, and the direct displays at an optional Screens location. The demo blocks
the release when a French page is missing, adds the page to the local fixture, and
reruns the same checks. A blocked preflight exits 1. Screens inventory counts
configured displays and does not probe players. Language-copy readiness compares
page paths and does not check translation quality or job completion.

To run the same preflight against your author, set `AEM_API_URL` and use paths
from that environment:

```bash
java -jar target/aem-api-1.0.0.jar recipe release-readiness \
  --source /content/my-site/en --target /content/my-site/fr \
  --map /content/dam/help/handbook.ditamap --preset aemsite \
  --screens-location /content/screens/my-project/locations/paris
```

`translation readiness --source … --target …` reports missing language
pages as JSON and exits 1 when pages are missing. Use `screens inventory --path …`
to inspect a single Screens resource and its direct children. Use
`guides presets --map …` to inspect available DITA presets.

On an author that exposes the newer Guides APIs, `guides translate --map …
--title … --language fr --apply` creates a translation project. Pass its returned
path to `guides translation-status --project …` to check project creation.
`guides generate --map … --preset-id … --apply` starts output generation.
Use the returned ID with `guides output-status --map … --generation-id …`.
The two start commands preview by default. Use the actual Guides preset ID
for generation and the preset name for the preflight. The emulator implements
inventory, preset discovery, and the Sites content reads used by the preflight.
Check live endpoint availability and permissions for your Guides version.
[Adobe Guides API examples](https://experienceleague.adobe.com/en/docs/experience-manager-guides/using/knowledge-base/expert-session/guides-apis-nov2026) ·
[Adobe Screens REST API](https://experienceleague.adobe.com/en/docs/experience-manager-cloud-service/content/screens-as-cloud-service/developing-screens-cloud/rest-apis-screens-cloud)

### OpenAPI-driven exploration & mocks

Adobe publishes OpenAPI specs for the AEMaaCS APIs (Launches, MSM, Assets
Author, Content AI, …) on a Redocly registry:
`https://api.redocly.com/registry/bundle/adobe-developers/<SPEC>/stable/openapi.yaml?branch=prod`

```bash
# Discover the full surface of an API the CLI doesn't cover yet
aem-api openapi list -s https://api.redocly.com/registry/bundle/adobe-developers/AEM-launches-author/stable/openapi.yaml?branch=prod

# Generate an example response from the spec's schemas (print or save as fixture)
aem-api openapi mock -s <spec-url> -o "GET /"
aem-api openapi mock -s <spec-url> -o "POST /{launchId}/promote" --status 202 --out promote.json
```

Limitations: schemas without `properties` (e.g. free-form or `allOf`-composed
objects) synthesize as `{}`; refs are resolved locally only (`#/...`); async
202 responses with no JSON body correctly produce no mock.

### Global flags

Global options can be placed before any subcommand:

```bash
aem-api --mock cf list                  # run against mock data (no AEM needed)
aem-api --dry-run replicate publish     # show what would happen
aem-api --json workflow list            # JSON output
aem-api --output raw assets list        # table | json | raw
aem-api --max 100 cf list               # max results
aem-api --timeout 60 graphql query      # request timeout (seconds)
aem-api --cache false cf list           # disable response cache
aem-api --verbose shell                 # verbose output
```

### Environment variables (CI)

For pipelines where a saved profile is inconvenient, point a command at AEM
with environment variables instead. Precedence: explicit CLI flags > env vars
> the saved profile.

```bash
export AEM_API_URL=https://author-pXXXXX-eXXXXXX.adobeaemcloud.com
export AEM_API_ACCESS_TOKEN="<IMS access token>"   # Bearer auth
export AEM_API_ENV=prod                            # optional: active env name

aem-api cf list --path /content/dam/mysite
```

| Variable | Purpose |
|----------|---------|
| `AEM_API_URL` | Target AEM base URL (overrides the active profile) |
| `AEM_API_ACCESS_TOKEN` | Bearer token (overrides the saved access token) |
| `AEM_API_USER` / `AEM_API_PASSWORD` | Basic auth (overrides the saved credentials) |
| `AEM_API_ENV` | Active environment name (overrides the saved selection) |

`config show` reports which overrides are active, so you can tell where each
value came from.

## Supported AEM versions & endpoints

The CLI calls AEM over **two generations of endpoints**. Make sure your AEM
instance supports the endpoints used by the commands you run.

### Fidelity scores

How closely each command group matches real AEM, in the style of the
[fidelity scores published by AWS Emulator](https://github.com/aws/aws-emulator/releases).
"Verified" = exercised against the named target; update this table with each
release. Detailed gaps live in [`issues/`](issues/things-that-do-not-work/).

| Command group | Endpoint generation | Mock coverage | Verified against |
|---------------|--------------------|---------------|------------------|
| `pages list/get/search` | classic (`.1.json`, `/bin/cq/search.json`) | `PagesApiMockTest` | mock only |
| `pages create/update/delete/move` | modern `/api/pages` | `PagesApiMockTest` | mock only; real 6.5 needs SP13+ |
| `cf list/get/create/delete` | modern `/api/content/fragments` | mock data | mock only |
| `assets` | modern `/api/assets` | mock data | mock only |
| `graphql` | AEM GraphQL endpoint | mock data | mock only |
| `workflow start` | modern + classic fallback | `WorkflowApiMockTest` | mock only |
| `workflow list/terminate` | modern `/api/workflow/*` | `WorkflowApiMockTest` | mock only |
| `workflow inbox/history/purge` | classic `/bin/*`, `/etc/*` | mock data | mock only; classic-only |
| `packages` + `content-backup` | `/crx/packmgr` | `AemCloudMockE2ETest`, `PackagesApiMockTest` | mock + live AEM SDK author |
| `tags`, `users` | `/bin/querybuilder.json` | `TagsApiMockTest`, `UsersApiMockTest` | mock only; response shape varies by AEM version |
| `query` | `/bin/querybuilder.json` (generic params) | `QueryApiMockTest` | arg assembly + parsing tested; not verified against live AEM |
| `jcr` | Sling POST servlet + node JSON renderer | `JcrApiMockTest` | arg assembly tested; not verified against live AEM |
| `emulator` | Loopback HTTP for Sling node JSON, content mutations, Sites reads, and Query Builder | `EmulatorServerTest` | real HTTP clients against the emulator |
| `recipe content-review` | Query Builder + Sling node reads and writes | `EmulatorServerTest` | preview, apply, verification, and rerun against the emulator |
| `screens inventory` | Siren REST at `/api/screens` | `EmulatorServerTest` | fixture-based inventory against the emulator |
| `guides presets` | Guides `/bin/publishlistener` | `EmulatorServerTest` | preset discovery against the emulator |
| `guides translate / translation-status / generate / output-status` | Guides `/bin/guides` REST APIs | `GuidesApiContractTest` | HTTP requests exercised against a local fixture based on Adobe's examples |
| `translation readiness` | Query Builder and Sling reads | `EmulatorServerTest` | emulator and local AEM SDK author, comparing WKND US English and French (2026-12-08) |
| `recipe release-readiness` | Sites language trees, Guides presets, optional Screens inventory | `EmulatorServerTest` | missing language page and successful rerun against the emulator |
| `openapi` | Adobe Redocly registry specs | `OpenApiSupportTest` | spec parsing + synthesis tested against bundled fixture; live-tested against the Launches spec |
| `replicate publish/unpublish/status/queue` | `/bin/replicate.json` (form POST), `cq:lastReplicated*`, `/etc/replication/agents.author` | `ReplicationApiMockTest` | live AEM SDK author (2026-11-28, agent pointed at a local receiver) |
| `sites list/pages` | Sling JSON renderer (`.N.json`) | `SitesApiMockTest` | live AEM SDK author (2026-11-27) |
| `models list/get` | `/bin/querybuilder.json` + model dialog JSON | `ModelsAndFormsApiMockTest` | live AEM SDK author (2026-11-28) |
| `forms list` | `/bin/querybuilder.json` under `/content/dam/formsanddocuments` | `ModelsAndFormsApiMockTest` | live AEM SDK author + Forms add-on (2026-11-28) |
| `oak` check/compact/checkpoints/index/backup/export | offline segment store | arg-assembly tests | not verified on a live segment store; jar must match Oak version |
| `oak-upgrade` | offline segment store | arg-assembly tests | not verified on a live migration |

### Modern `/api/*` endpoints (AEM as a Cloud Service, AEM 6.5 SP13+)

| Command | Endpoint |
|---------|----------|
| `pages create / update / delete / move` | `/api/pages` |
| `cf list / get / create / delete` | `/api/content/fragments` |
| `assets list / get / delete / move` | `/api/assets` |
| `workflow start / list` | `/api/workflow/instances` |

These are the only officially supported APIs going forward and are required for
`pages` CRUD and modern fragment/asset operations.

### Legacy `/bin/*`, `/etc/*` and `/crx/*` endpoints (classic AEM 6.x)

| Command | Endpoint |
|---------|----------|
| `replicate publish / unpublish` | `/bin/replicate.json` (also accepted on Cloud Service) |
| `workflow inbox / history / purge` | `/bin/workflow/inbox`, `/bin/workflow/history.json`, `/etc/workflow/instances.purge.json` |
| `users`, `groups`, `tags` (search) | `/bin/querybuilder.json` |
| `pages search` | `/bin/cq/search.json` |
| `packages` (all operations) | `/crx/packmgr/*` |

### Caveats

Per-command gaps and caveats are tracked as files under
[`issues/`](issues/) — [`issues/things-that-do-not-work/`](issues/things-that-do-not-work/)
for known gaps and [`issues/things-that-now-work/`](issues/things-that-now-work/)
for behavior that has since been verified or fixed. Highlights:

- **`pages create/update/delete/move` fail on AEM 6.5 before SP13** and on any
  AEM 6.4 or earlier — the modern `/api/pages` endpoint does not exist there.
  `pages list/get` and `pages search` still work because they use `.1.json` /
  `/bin/cq/search.json`. ([issue](issues/things-that-do-not-work/pages-crud-pre-sp13.md))
- **`workflow start` tries `/api/workflow/instances` first, then falls back to
  `/etc/workflow/instances`** when the modern endpoint returns 404, so it works
  on both generations. The `workflow inbox`/`history`/`purge` commands are
  classic-only and have no `/api/*` equivalent.
  ([issue](issues/things-that-do-not-work/workflow-classic-only-commands.md))
- **`tags` and `users` rely on `/bin/querybuilder.json`**, which exists on all
  AEM 6.x and Cloud Service instances, but response formats can vary slightly
  between major versions.
  ([issue](issues/things-that-do-not-work/querybuilder-response-variance.md))
- **Not supported yet:** `models create`, `forms submit`, Sites `translation projects/jobs/submit`, and `cloudmgr` are hidden from
  `--help` and exit 1 with a pointer to the AEM UI or `aio cloudmanager`.
  ([issue](issues/things-that-do-not-work/unsupported-commands.md))
- Always validate against your target version. When in doubt, run a command in
  `--dry-run` or `--mock` first and inspect the exact HTTP path it would call.

### Current limitations

- Test coverage is focused on the API layer and data parsing (~25% instruction,
  ~24% line). The GUI (`gui`), interactive shell, MCP server, and AI agent
  (`agent`) are not yet covered by automated tests.
  ([issue](issues/things-that-do-not-work/untested-surfaces.md))
- `recipe package-migrate` downloads the package from the active environment and
  uploads/installs it to `--target-url` with the supplied auth. Verify that your
  user has package-manager rights on both environments before running it.
  ([issue](issues/things-that-do-not-work/package-migrate-permissions.md))
- Launches, MSM, Adobe's next-gen Pages/Sites OpenAPIs, Content AI, AEM
  Events, and Forms document generation are not covered; the `assets` command
  uses the legacy API rather than the newer Assets Author OpenAPI.
  ([issue](issues/things-that-do-not-work/launches-not-covered.md),
  [issue](issues/things-that-do-not-work/assets-author-openapi-not-covered.md),
  [issue](issues/things-that-do-not-work/msm-nextgen-pages-contentai-events-not-covered.md))

## Architecture

```
┌─────────────────────────────────────────────┐
│                 AEM API CLI                  │
├─────────────────────────────────────────────┤
│  Shell (JLine3)  │  PipeProcessor          │
│  ─────────────   │  ─────────────          │
│  Command Router  │  Unix-style piping      │
├─────────────────────────────────────────────┤
│              API Client Layer                │
│  ─────────────────────────────────────────  │
│  Auth (OAuth/Basic) │  Caching │ Retry    │
├─────────────────────────────────────────────┤
│           AEM REST APIs                      │
│  Content Fragments │ Assets │ GraphQL      │
└─────────────────────────────────────────────┘
```

## MCP Server for Claude Code

An MCP (Model Context Protocol) server is included for direct integration with Claude Code.
This provides Claude with native access to 40+ AEM tools without parsing CLI output.

> **How this complements Adobe's hosted AEM MCP server:** Adobe's MCP runs in the cloud and
> only reaches AEM as a Cloud Service over Adobe ID OAuth. This server is local/self-hosted
> and speaks to any AEM — local SDK, 6.5, AMS, or on-prem — using the credentials you already
> configured via `connect`. It is the extension for the surface Adobe's hosted MCP does not
> cover: Package Manager (`/crx/packmgr`), classic workflows, replication, and the multi-step
> automation **recipes** (site launch, content backup, package migration, etc.). Run both
> side by side in your MCP client.

### Setup

1. Build the MCP server JAR:
```bash
mvn package -DskipTests
```

2. Register the server in your MCP client. The JAR path below is an example — use the absolute
   path to your built `aem-mcp-server-1.0.0.jar`.

**Claude Desktop / Claude Code** (`~/.claude/claude_desktop_config.json`):
```json
{
  "mcpServers": {
    "aem-local": {
      "command": "java",
      "args": ["-jar", "/absolute/path/to/aem-mcp-server-1.0.0.jar"]
    }
  }
}
```

**Cursor** (project `.mcp.json`):
```json
{
  "mcpServers": {
    "aem-local": {
      "command": "java",
      "args": ["-jar", "/absolute/path/to/aem-mcp-server-1.0.0.jar"]
    }
  }
}
```
A ready-to-copy template is included at `.mcp.json.example` in this repository.

**Claude Code CLI**:
```bash
claude mcp add aem-local -- java -jar /absolute/path/to/aem-mcp-server-1.0.0.jar
```

#### Run both side by side with Adobe's hosted MCP

Register this server alongside Adobe's hosted AEM MCP server in the same client, then let the
model pick the right one per task — hosted for Cloud Service pages/content, this one for
PackMgr, classic workflows, and recipes:
```json
{
  "mcpServers": {
    "aem-local": {
      "command": "java",
      "args": ["-jar", "/absolute/path/to/aem-mcp-server-1.0.0.jar"]
    },
    "aem-adobe": {
      "url": "https://mcp.adobeaemcloud.com/adobe/mcp/aem",
      "type": "oauth"
    }
  }
}
```

3. Configure your AEM environment (one-time setup):
```bash
# Using the CLI to save credentials
java -jar aem-api-1.0.0.jar connect --env dev \
  --url http://localhost:4502 --user admin --password admin --save
```

### AEM as a Cloud Service

The client authenticates to AEM Cloud Service authors with an **IMS access token**
(sent as `Authorization: Bearer <token>`), and can enforce HTTPS-only targets.

```bash
# From an Adobe ID / Cloud Manager session (see `aio login`), or an integration
# token exchanged from service credentials:
java -jar aem-api-1.0.0.jar connect --env cloud \
  --url https://author-pXXXXX-eXXXXXX.adobeaemcloud.com \
  --access-token "<IMS access token>" --https-only --save
```

- **Auth precedence**: an explicit `--user/--password` (Basic) wins over an
  access token; otherwise the IMS `Bearer` token is used.
- **HTTPS**: Cloud Service URLs must be HTTPS. `--https-only` rejects plain-HTTP
  targets so credentials are never sent in the clear.
- **PackMgr on Cloud**: the Package Manager surface (`list`, `get`, `upload`,
  `build`, `download`, `rm`) is available on the Cloud author service and works
  unchanged here. `install`/`uninstall` are **restricted** on AEM as a Cloud
  Service (permitted in dev/RDE, blocked in higher tiers), and packages that
  modify OSGi configurations or security ACLs are rejected by the platform —
  prefer Cloud Manager pipelines for deployment. Cloud-safe recipes like
  `content-backup` (build + download only) run on Cloud Service today.
- **Tested shape**: `AemCloudMockE2ETest` spins up a mock Cloud author that
  enforces the IMS Bearer header on every call and implements the PackMgr
  endpoints, proving the auth path and the package/recipe flows against a
  cloud-shaped server without a live environment.

### Available MCP Tools

| Category | Tools |
|----------|-------|
| **Workflows** | `aem_workflow_list`, `aem_workflow_start`, `aem_workflow_terminate`, `aem_workflow_models`, `aem_workflow_stats` |
| **Assets** | `aem_assets_list`, `aem_assets_get`, `aem_assets_delete`, `aem_assets_move`, `aem_assets_search`, `aem_folder_create` |
| **Content Fragments** | `aem_cf_list`, `aem_cf_get`, `aem_cf_create`, `aem_cf_delete`, `aem_cf_export` |
| **Tags** | `aem_tags_list`, `aem_tags_namespaces`, `aem_tags_create`, `aem_tags_delete`, `aem_tags_apply`, `aem_tags_usage` |
| **Users** | `aem_users_list`, `aem_users_get`, `aem_users_create`, `aem_users_delete`, `aem_groups_list`, `aem_groups_members`, `aem_users_add_to_group` |
| **Replication** | `aem_replicate_activate`, `aem_replicate_deactivate`, `aem_replicate_status` |
| **GraphQL** | `aem_graphql_execute`, `aem_graphql_persisted` |
| **Pages** | `aem_pages_list`, `aem_pages_get`, `aem_pages_create`, `aem_pages_delete` |
| **Packages** | `aem_packages_list`, `aem_packages_get`, `aem_packages_build`, `aem_packages_install`, `aem_packages_uninstall`, `aem_packages_delete`, `aem_packages_upload`, `aem_packages_download` |
| **Recipes** | `aem_recipe_site_launch`, `aem_recipe_content_backup`, `aem_recipe_asset_batch`, `aem_recipe_user_onboard`, `aem_recipe_package_migrate` |

### Example Usage in Claude Code

Once configured, ask Claude:
- "List all running workflows in AEM"
- "Create a new content fragment in /content/dam/myproject"
- "Publish the page at /content/mysite/en/home"
- "Show me which users are in the administrators group"
- "Migrate package my_packages:mysite to http://other-aem:4502 using basic auth <base64>"
- "Back up /content/dam/mysite to ./backup"

## For Architects

- **Two tools, stated contracts** — remote REST surface and offline Oak
  maintenance, each with its operating model documented up front (see "Two
  tools, two operating models")
- **No AEM dependency** - Runs standalone, no bundle install required
- **Standard Java 21** - Uses picocli, JLine3, Apache HttpClient
- **Extensible** - Add new commands via API classes
- **Tested** - Unit tests with JUnit 5
- **MCP Ready** - Native Claude Code integration via MCP protocol
- **Per-command compat tracking** - gaps and version caveats are tracked per
  command in [`issues/`](issues/) and summarized in the fidelity table

## License

Apache 2.0
