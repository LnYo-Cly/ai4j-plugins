# ai4j-plugins

[![Validate](https://github.com/LnYo-Cly/ai4j-plugins/actions/workflows/validate.yml/badge.svg)](https://github.com/LnYo-Cly/ai4j-plugins/actions/workflows/validate.yml)
[![License](https://img.shields.io/badge/License-Apache%202.0-1F6FEB)](https://www.apache.org/licenses/LICENSE-2.0.txt)
![JDK 8+](https://img.shields.io/badge/JDK-8%2B-2EA043)
[![Maven Central](https://img.shields.io/badge/Maven%20Central-io.github.lnyo--cly.community-2E86C1)](https://central.sonatype.com/search?q=io.github.lnyo-cly.community)

The official community plugin index for the [AI4J SDK](https://github.com/LnYo-Cly/ai4j) — curated submissions, unified Maven Central releases.

[中文 README](README.md)

AI4J plugins are ordinary Maven jars discovered through `ServiceLoader` and gated by the
`ExtensionRegistry` enable / allow / expose contract — **adding a dependency never enables
a plugin**. The primary audience is **developers' own agent systems built on the AI4J SDKs**
(`ai4j`, `ai4j-agent`, …) — the official CLI / TUI / Spring Boot starter are just a few of
the possible host shapes, and a plugin must work in any custom host. This repository is
maintained by the AI4J project: submissions are reviewed and CI-verified, then released
under `io.github.lnyo-cly.community` on Maven Central — one discoverable, auditable entry
point for users, and no self-managed release pipeline for authors.

## Plugin index

> AI4J Studio Desktop and the `ai4j` CLI consume [`registry.json`](registry.json) out of the box for one-click browsing and installation, while Java SDK users can add the Maven / Gradle coordinates directly.

| Plugin | Extension id | Tier | Capabilities | Description | Min ai4j | Latest | Maintainer | Status |
|---|---|---|---|---|---|---|---|---|
| [jina-reader](plugins/jina-reader) | `jina-reader` | official | tool + command + skill + prompt | Convert web pages to clean Markdown (works keyless) | 2.6.0 | 1.0.0 | [@LnYo-Cly](https://github.com/LnYo-Cly) | active |
| [bocha-search](plugins/bocha-search) | `bocha-search` | official | tool + command + skill + prompt | Bocha AI Web Search (Chinese & global web retrieval) | 2.6.0 | 1.0.0 | [@LnYo-Cly](https://github.com/LnYo-Cly) | active |
| [tavily-search](plugins/tavily-search) | `tavily-search` | official | tool + command + skill + prompt | Tavily AI web & news search | 2.6.0 | 1.0.0 | [@LnYo-Cly](https://github.com/LnYo-Cly) | active |
| [github-ops](plugins/github-ops) | `github-ops` | official | tool + command + skill + prompt | Inspect GitHub repos, issues, PRs & releases (keyless for public repos) | 2.6.0 | 1.0.0 | [@LnYo-Cly](https://github.com/LnYo-Cly) | active |
| [do-anything](plugins/do-anything) | `do-anything` | official | tool + command + skill + prompt | Cross-layer E2E verification & hybrid 0-token/AI-heal RPA (Web, Desktop, Android, HTTP, CLI, SQL, Redis) | 2.6.0 | 1.0.0 | [@LnYo-Cly](https://github.com/LnYo-Cly) | active |
| [dynamic-workflow](plugins/dynamic-workflow) | `dynamic-workflow` | official | tool + command + skill + prompt | Host-mediated dynamic workflow orchestration | 2.6.0 | 1.0.0 | [@LnYo-Cly](https://github.com/LnYo-Cly) | active |
| [you-search](plugins/you-search) | `you-search` | community | tool + command + skill + prompt | You.com web search | 2.6.0 | 1.0.0 | [@mouse-value-add](https://github.com/mouse-value-add) | active |

> "Min ai4j" is the `ai4j-extension-api` baseline the plugin compiles against — see
> [Compatibility](#compatibility).

## Using a plugin

### 1. Add the dependency

Maven:

```xml
<dependency>
  <groupId>io.github.lnyo-cly.community</groupId>
  <artifactId>ai4j-plugin-you-search</artifactId>
  <version>0.1.1</version>
</dependency>
```

Gradle:

```groovy
implementation 'io.github.lnyo-cly.community:ai4j-plugin-you-search:0.1.1'
```

### 2. Enable and expose

```java
ExtensionRegistry registry = ExtensionRegistry.discover()
        .enable("you-search")
        .exposeTool("plugin__you-search__you_web_search");

Agent agent = Agents.react()
        .modelClient(modelClient)
        .model("glm-4.5-flash")
        .extensions(registry)
        .build();
```

### Using multiple plugins together

Multiple plugins share one registry — `enable` is per-plugin, `exposeTool` is per-tool,
and they compose independently:

```java
ExtensionRegistry registry = ExtensionRegistry.discover()
        .enable("you-search")
        .exposeTool("plugin__you-search__you_web_search")
        .enable("weather")
        .exposeTool("plugin__weather__weather_query")
        .enable("db-tools")
        .exposeTool("plugin__db-tools__db_lookup");
```

Tools are exposed to the model under `plugin__<extensionId>__<tool>` namespaced ids;
`exposeTool` still accepts the bare name when it resolves to a unique suffix match, but
the full id is preferred. A plugin on the classpath that is not `enable`d is never
loaded; a tool that is not `expose`d stays invisible to the model even when its plugin
is enabled.

### Spring Boot

The same gates are declared via configuration (`ai4j-spring-boot-starter`):

```yaml
ai:
  extensions:
    enabled:
      - you-search
      - weather
    tools:
      expose:
        - plugin__you-search__you_web_search
        - plugin__weather__weather_query
```

### CLI inspection

Audit a plugin before trusting it:

```bash
ai4j-cli extension list
ai4j-cli extension inspect you-search --runtime
ai4j-cli extension validate you-search
ai4j-cli extension check you-search --enable --expose-tool plugin__you-search__you_web_search --strict
ai4j-cli extension run --enable you-search --allow-command you-search you-search "latest Java LTS"
```

See the
[plugin packages doc](https://github.com/LnYo-Cly/ai4j/tree/main/docs-site/docs/extending/plugins/plugin-packages.md)
for the full gate semantics, including `requireExplicitResourceActivation()` and the
Spring Boot / CLI configuration paths.

## Compatibility

Three versions move independently: the **SDK version**, the **extension-api contract
version**, and each **plugin's version**. A plugin pom pins a released
`ai4j-extension-api` baseline — that baseline is the "Min ai4j" column in the index.

- **Host version wins.** Your application's own `ai4j` / `ai4j-extension-api` version
  overrides the plugin's compile-time baseline at resolution time. Running ai4j 2.4.3+
  needs **no plugin rebuild** — the extension SPI is the stable contract.
- **Older hosts are the risk.** If your app runs ai4j older than the plugin's baseline,
  the plugin may reference SPI surface the host doesn't have. Check the "Min ai4j"
  column before adding a plugin.
- **API evolution promise.** `ai4j-extension-api` minor releases are additive only —
  plugins don't need to re-release for every SDK minor. If a breaking change ever
  ships, affected plugins are called out in the index and release notes.
- **Plugins may move forward.** When a plugin starts using newer API capabilities (say,
  SPI added in a future 2.6), only its own "Min ai4j" cell rises; older hosts can keep
  using that plugin's earlier releases still published on Central.
- **Baseline bumps are deliberate.** When the shared parent raises
  `ai4j-extension-api.version`, every plugin's minimum moves — announced in the index
  table, never silently inherited.
- Plugins only depend on `ai4j-extension-api` (the SPI contract), not the full `ai4j`
  runtime — they stay usable from `ai4j`, `ai4j-agent`, `ai4j-coding`, and the Spring
  Boot starter alike.

## Where plugins live

| Home | What | Role |
|---|---|---|
| This repo, `io.github.lnyo-cly.community` | Every distributable plugin | `io.github.lnyo-cly` is reserved for the SDK release train; everything this repo publishes uses the `.community` groupId. Maintenance tier lives in the index's Tier column and each pom's `<developers>` |
| [ai4j](https://github.com/LnYo-Cly/ai4j) reactor | `ai4j-plugin-ask-user` | Official sample, and the conformance regression for `ai4j-extension-api` (compiling in the same reactor validates the contract) |

## Layout

```text
pom.xml                  # ai4j-plugins-parent: shared depMgmt, Java 8, release profile
plugins/
  <extension-id>/        # one directory per plugin; directory name == extension id
    pom.xml              # artifactId ai4j-plugin-<extension-id>, independent version
    README.md            # coordinates, extension id, tools, env vars, maintainer
    src/...
```

Every plugin has an **independent version** and an **independent release** — releasing one
plugin never bumps the others. Community plugins are intentionally **not** part of the
`ai4j-bom`; users pin versions explicitly.

## Submitting a plugin

Open a PR that adds `plugins/<extension-id>/`. The directory name must equal the extension
`manifest().getId()`, and the PR must add a row to the index table.

Acceptance bar (enforced in review + CI):

- `mvn -f plugins/<id>/pom.xml test` passes offline — no live API keys or endpoints required
- `ExtensionValidator` report is `pass` (the generated scaffold test already covers this;
  scaffold with `ai4j-cli extension init <artifact> --id <extension-id>` inside `plugins/`)
- `apply(...)` performs no network, IO, key reading, or blocking work — registration only
- Host-agnostic: plugins must not assume the host has a terminal, UI, or interaction surface
  (no `System.console`, GUI, or blocking user prompts). When user input is needed, go through
  the tool/approval mechanism and let the host decide how to render it — a plugin must work
  in any custom host built on the SDK, not just the official CLI / TUI / Spring Boot /
  headless-worker shapes
- Secrets come from env vars or host config, never hardcoded; manifest declares `permissions`
- Tool / command / skill / prompt names follow the
  [naming rules](https://github.com/LnYo-Cly/ai4j/tree/main/docs-site/docs/extending/plugins/plugin-packages.md)
- Runtime dependencies: `ai4j-extension-api` + JDK only by default. Third-party libraries
  (HTTP clients, JSON parsers, etc.) need explicit justification in the PR
- A named maintainer who commits to tracking upstream API changes — named in the index, the
  plugin README, and the pom `<developers>`; plugins whose maintainer goes unresponsive may be
  marked `deprecated` in the index
- Naming: extension-id / directory / artifactId suffix must be unique repo-wide and carry a
  provider, product, or implementation qualifier — bare capability domains (`search`,
  `workflow`, …) are rejected; vendor brand names require vendor affiliation, otherwise use a
  disambiguated name; plugins in an existing domain coexist via qualified names, and small
  deltas belong in PRs against the existing plugin
- The plugin README documents: coordinates, extension id, tool/resource list, required
  env vars, and minimum ai4j version

Java 8 compatibility is required. The shared parent pins `ai4j-extension-api` via
`ai4j-extension-api.version` — plugins must not override it.

## Releases

Releases are tag-driven and per-plugin:

```text
plugins/<extension-id>/v<version>
```

The tag version must equal the plugin pom's `<version>` (CI fails otherwise). The release
workflow publishes that single plugin to Maven Central and also publishes the shared parent
if its version is not on Central yet. Plugin authors never touch release credentials — a
maintainer tags after merge.

## License

Apache-2.0, same as the AI4J SDK.
