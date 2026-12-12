# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added
- Screens Siren inventory, Guides preset discovery and translation/output
  commands, and a Sites language-copy readiness check.
- A multilingual release preflight recipe and emulator demo. CI exercises a
  missing language copy, fixture repair, and clean rerun.
- A standalone `emulator` command with loopback HTTP, health and capability
  endpoints, memory or persistent storage, JSON seed fixtures, Sling-style
  content mutations and rendering, Sites reads, and a Query Builder subset.
- A `recipe content-review` workflow and sample fixture. The recipe discovers
  pages, checks titles, previews review decisions, and optionally writes and
  verifies changed review statuses.
- A one-command emulator and content review demo using an isolated local
  profile. The Maven workflow smoke-tests the packaged CLI with the same runner.

- `openapi` command — OpenAPI-driven exploration and mock generation. Loads
  OpenAPI 3 specs (YAML/JSON, URL or local file) and synthesizes example
  responses from their schemas (explicit `example`/`examples`/`default`
  first, type-based synthesis otherwise, local `$ref` resolution with a
  cycle guard, depth cap, and 2XX fallback). Adobe hosts the AEMaaCS API
  specs on a Redocly registry, so previously uncovered surfaces (Launches,
  MSM, Assets Author, …) can be discovered with `openapi list` and mocked
  with `openapi mock` before any dedicated command exists. Verified live
  against Adobe's Launches spec. 8 new tests (296 total); the Launches
  issue file now points to this as a discovery workaround.
- Generic content-search and JCR commands (closing the top coverage gaps from
  the Adobe developer portal audit): `query run` runs arbitrary Query Builder
  searches via `/bin/querybuilder.json` (repeatable `--param k=v`, node-type
  filter, unbounded limit with `guessTotal`), and `jcr get/save/delete/copy/
  move` performs generic node operations via the Sling POST servlet and node
  JSON renderer with `--dry-run`/`--mock` short-circuiting so no network is
  touched. Four new MCP tools (`aem_query`, `aem_jcr_get`, `aem_jcr_save`,
  `aem_jcr_delete`). 11 new tests (288 total); the generic-query issue was
  moved to `issues/things-that-now-work/`.
- Gap tracking from the Adobe developer portal audit
  (developer.adobe.com/experience-cloud/experience-manager-apis): four new
  issue files documenting that the generic `query` command, Launches, MSM,
  Adobe's next-gen Pages/Sites OpenAPIs, Content AI, AEM Events, Forms
  document APIs, and the newer Assets Author OpenAPI are not covered by the
  CLI; linked from the README "Current limitations" section.
- README/AGENTS reframe: the repo is now explicitly presented as **two tools
  with separate contracts** — the remote AEM REST surface (everything except
  `oak`/`oak-upgrade`) and the offline repository-maintenance tool
  (`oak`/`oak-upgrade` only). The `oak` rows were removed from the remote
  command table, and the operating model of each tool (live REST + mock vs
  stopped AEM + host access + version-locked jar) is stated up front.
- Oak maintenance commands wrapping the Apache oak-run and oak-upgrade jars:
  `oak detect` (reads the Oak core bundle version from
  `/system/console/bundles.json` of the connected instance and suggests the
  matching `org.apache.jackrabbit:oak-run` artifact), offline `oak check`,
  `oak compact`, `oak checkpoints`, `oak index` (`--info`, `--definitions`,
  `--reindex`), `oak backup`, `oak export`, and `oak-upgrade` for offline
  content migration with path filters. Safety rails: these commands refuse to
  run while a local AEM instance appears reachable unless `--force`, honor
  `--dry-run`, and resolve the jar via `--jar` > `AEM_API_OAK_RUN` /
  `AEM_API_OAK_UPGRADE` env vars > `config defaults --oak-run-jar /
  --oak-upgrade-jar`. Six new MCP tools (`aem_oak_detect`, `aem_oak_check`,
  `aem_oak_compact`, `aem_oak_reindex`, `aem_oak_backup`, `aem_oak_upgrade`)
  execute the same flows and return captured output. Covered by 17 new tests
  (argument assembly, jar resolution precedence, offline guard, Oak version
  detection); not yet executed against a live segment store — tracked in
  `issues/things-that-do-not-work/oak-tools-unverified-on-live-stores.md`.
- `AEM_API_*` environment variable overrides for CI/automation, so commands
  run without a saved `connect` profile (precedence: CLI flags > env vars >
  saved profile): `AEM_API_URL` (target URL), `AEM_API_ACCESS_TOKEN`
  (Bearer auth), `AEM_API_USER` + `AEM_API_PASSWORD` (basic auth),
  `AEM_API_ENV` (active environment name). `config show` lists any active
  overrides. Covered by `ConfigManagerEnvOverrideTest`.
- README "Fidelity scores" table in the style of AWS Emulator's per-release
  scores: per command group, endpoint generation, mock coverage, and the
  target each group was verified against.
- `AGENTS.md` for AI coding agents: build/test commands, singleton and
  mock-test conventions, credential handling, and the docs/issues sync rules.
- `issues/` directory tracking per-command fidelity gaps in the style of
  [aws/aws-emulator](https://github.com/aws/aws-emulator):
  `issues/things-that-do-not-work/` for known gaps (pages CRUD pre-SP13,
  classic-only workflow commands, QueryBuilder response variance, untested
  surfaces, package-migrate permissions) and `issues/things-that-now-work/`
  for verified behavior (workflow start fallback, PackMgr on the Cloud
  author). README "Caveats" now links each caveat to its tracked issue file.
- `AemCloudMockE2ETest`: end-to-end test against a mock AEM as a Cloud Service
  author that enforces an IMS `Bearer` token on every request and implements
  the PackMgr endpoints (`list.jsp`, `service.jsp` upload/build/get). Covers
  package list/get, definition upload + build + download, and the full
  `content-backup` recipe over the Bearer auth path.
- `RecipeEngine` now accepts an injected `AemApiClient` (constructor),
  defaulting to the active environment when absent, so recipes can be pointed
  at a specific author (e.g. a Cloud Service) and tested in-process.
- README: "AEM as a Cloud Service" section documenting IMS Bearer auth, HTTPS
  enforcement, and PackMgr availability/restrictions on Cloud Service author.

### Fixed
- Translate `query run --limit 0` to Adobe's documented `p.limit=-1` for
  unbounded Query Builder searches. The content review recipe uses URL-encoded
  Sling POST properties for writes.
- `aem_recipe_content_backup` (and the `content-backup` recipe) failed live
  with a 404: `PackagesApi.recreate` posted a JSON `cmd=recreate` request to
  `/crx/packmgr/service.jsp/{group}/{name}`, but the AEM 6.5 PackMgr servlet
  exposes no `create`/`recreate` command. Replaced it with
  `PackagesApi.uploadDefinition`, which registers a package definition by
  uploading an empty Vault skeleton (a `META-INF/vault/filter.xml` plus an
  empty `jcr_root`) via the supported `cmd=upload` endpoint, then builds and
  downloads it. Verified live end-to-end against the AEM SDK (backup of
  `/content` downloads a 2 MB package containing real content).
- Compile blocker: `RecipeCommand` referenced `PagesApi` and `PackagesApi`
  without importing them; `mvn package` now builds cleanly.
- Global flags (`--mock`, `--json`, `--output`, `--max`, `--timeout`,
  `--cache`, `--verbose`, `--dry-run`) are now declared once in a picocli
  mixin and funnel into `CliFlags`, removing the duplicated option fields on
  the root command.
- Removed dead Spring-style `application.properties` from a non-Spring CLI.
- `CliFlagsTest` / `AemApiCliTest` now exercise the real picocli parser.
- `PackagesApi.parsePackage` derived package `name`/`group` from the ZIP
  path (e.g. `vanityurls-components-1.0.6`), so `get`/`build`/`install`/
  `delete`/`download` failed against PackMgr. It now prefers the
  authoritative `name`/`group` fields returned by `list.jsp`.
- User/group mutation methods in `UsersApi` sent JSON bodies to the Granite
  Security authorizables servlets, which expect URL-encoded form data
  (resulting in 404s). Added `AemApiClient.postForm` and switched all
  `createUser`/`createGroup`/membership/impersonation writes to it.

### Added
- `RecipeEngine` — a single source of truth for the five recipes (site
  launch, content backup, asset batch, user onboarding, package migrate)
  shared by the CLI, GUI, and MCP server.
- MCP tools to complete the PackMgr surface: `aem_packages_get`,
  `aem_packages_uninstall`, `aem_packages_delete`, `aem_packages_upload`,
  `aem_packages_download`.
- MCP recipe tools exposing the automation runbooks to AI agents:
  `aem_recipe_site_launch`, `aem_recipe_content_backup`,
  `aem_recipe_asset_batch`, `aem_recipe_user_onboard`,
  `aem_recipe_package_migrate`.
- `AemMcpServerTest` covering the JSON-RPC handshake, `tools/list`
  content, error responses, and recipe validation without network.
- `.mcp.json.example` template and README registration snippets for
  Claude Desktop, Claude Code CLI, and Cursor, including running this
  server side by side with Adobe's hosted AEM MCP server.
- `AemStudioGuiInteractionTest` driving the real window: every sidebar
  entry must switch the CardLayout to the matching panel. `GuiInitializationTest`
  now also covers `SitesPanel` and `PackageManagerPanel`.

### Changed
- Dependencies updated to current stable releases: Jackson 2.22.1, HttpClient5
  5.6.3, picocli 4.7.7, JLine 3.30.16, JUnit 5.14.4, Mockito 5.23.0,
  sqlite-jdbc 3.53.2.1, Logback 1.6.1, FlatLaf 3.7.2, and current Maven
  plugin versions (checkstyle 3.6.0, jacoco 0.8.15, surefire 3.5.6, shade
  3.6.2, compiler 3.15.0, exec 3.6.3).
- `RecipeCommand` delegates execution to the shared `RecipeEngine`; the
  picocli option surface and mock/dry-run behavior are unchanged, so the
  CLI and GUI behave identically to before.
- GUI navigation is now driven by a `StudioView` registry: the sidebar and
  the CardLayout derive from the same ordered list, so sidebar index maps to
  card index 1:1 and the label-to-card if/else chain is gone. New views are
  registered in one line via `AemStudioGui.addView(label, panel)`; the sidebar
  model is derived from the registry, and duplicate labels or card ids are
  rejected.

### Added
- Open-source hygiene: Apache-2.0 `LICENSE`, `CODE_OF_CONDUCT.md`,
  `SECURITY.md`, `CONTRIBUTING.md`, `CHANGELOG.md`, issue and pull request
  templates, Dependabot configuration, and a CodeQL workflow.
- `.env` files are now ignored (with an `.env.example` template).
- README command table expanded to cover all 22 subcommands.

## 2026-03-25 — Recipe hardening

- Fully implemented site launch and migration recipes; added `.gitignore`.
- Real `ContentBackupRecipe` implementation and GitHub Actions CI/CD.

## 2026-03-10 — Improvements

- Package structure refactor; functional recipes and AI actions.

## 2026-02-25 — AEM API Studio (GUI)

- Native Java Swing GUI (AEM API Studio) with dashboard, content browser,
  GraphQL editor, workflow monitor, recipe runner, and integrated console.

## 2026-02-23 — Security & quality

- Enabled checkstyle in the validate phase; added SpotBugs/JaCoCo config.
- `.env` and credentials added to `.gitignore`.
- Added log-level, log-file, proxy, and `.env` support.

## 2026-02-22 — Core CLI

- Real AEM API commands (assets, pages, tags, users, workflows, replication,
  packages, models, content fragments, GraphQL).
- OAuth, bulk operations, async handling, and unit tests.
- Mock mode, recipes, CLI flags, and test coverage.
- Unix-style piping, interactive shell, and documentation.
