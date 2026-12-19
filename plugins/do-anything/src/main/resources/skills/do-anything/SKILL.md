---
name: do-anything
description: Cross-layer E2E verification and hybrid 0-token/AI-heal automation across Web, Desktop, Android, HTTP, CLI, SQL, and Redis using do-anything (da).
---

# do-anything Automation & Verification Skill

Use this plugin to combine **AI4J** (planning, data batching, control flow, Excel/PDF/API logic) with **do-anything (`da`)** (deterministic cross-layer execution, 0-token YAML replay, bounded local AI heal, failure bundles, and offline HTML reports).

## Tools

- `plugin__do-anything__da_report`: Check `da` readiness (`action: "doctor"`), generate offline HTML reports (`action: "build"`), or diff runs (`action: "compare"`). `build` supports `outPath`, `shareable`, `summaryMd`, and `reportLink`; the JSON trailer returns `report`, `reportPath`, and Desktop `hints` (`open_in_preview` for report HTML, `open_file` for the Markdown summary).
- `plugin__do-anything__da_run`: Run (`mode: "run"`), validate (`mode: "lint"`), or inspect drivers (`mode: "schema"`) for deterministic YAML cases. Supports `config` (`--config da.yaml`), repeated `project` / `suite` / `layer` / `tag` / `skipTag`, `jobs`, `bail`, `recordDir`, `summaryMd`, `reportLink`. **`allowAi` is false by default** — `--allow-ai` (and `model`) is only forwarded when `allowAi: true` is passed explicitly.
- `plugin__do-anything__da_lint`: Validate YAML cases via `da lint` with `config`, selectors, and the Goodhart assertion-strength guard (`against` → `--against`). `allowWeaken` is **never forwarded** by tools or slash commands (a model- or caller-supplied boolean cannot prove human approval): it is refused locally with `human_approval_required` and never spawns `da`. After a human explicitly approves, they must run `da --output json lint <paths> --against <baseline> --allow-weaken "<reason>"` directly in a terminal.
- `plugin__do-anything__da_session`: Drive stateful sessions (`start`, `step`, `snapshot`, `replay`, `act`, `judge`, `extract`, `export`, `pause`, `resume`, `stop`, `list`). `pause`/`resume` support human takeover (login, 2FA, CAPTCHA); started, active and paused sessions emit `sessionId`, `active: true`, `pausedForHuman` (plus `pausedReason` when paused with a reason), and an `open_da_session` hint.

### Structured result contract

Every tool appends a single-line `JSON:` trailer. `da_run` and `da_lint` carry `exitCode`, `allowAi`, and `coverageScope` (`full` when no selector is used, `partial` with selectors or the run-level `manifest.json` `coverage_scope`); `da_report` carries `exitCode`, `action`, and report fields; `da_session` carries `action`, `allowAi`, `sessionId`, `active`, `pausedForHuman`, and `pausedReason` (pause). Across tools the trailer also carries `report`/`reportPath`, `recordDir`, `manifestPath` (when `recordDir/manifest.json` exists), `bundles`, parsed failing `assertions` rows for **all** cases (the visual card shows at most 8), and `hints` (`open_in_preview` for report HTML, `open_da_session` for a started/active/paused session, `open_file` for YAML/JSON/bundles/summary). Desktop/Studio actions should consume these fields instead of scraping human-readable text. Secret values passed through credential-like arguments (`password`, `token`, `secret`, `pin`, etc.) in map-form `vars`, list-form `vars: ["password=..."]`, or `/da run --var`, or `${env:NAME}` references, are redacted as `***` in both the visual card and the `JSON:` trailer; only JSON string values are rewritten so keys and boolean/number/null literals stay valid.

## Stratified Testing Discipline

1. **L0 first**: run unit tests, typecheck, and `da lint` / `da_lint` before any browser or desktop run.
2. **API & contract before UI**: `da_run` with `config: "da.yaml"` and `layer: ["api", "contract"]`, then `layer: "ui"` only after those pass. Slash equivalent: `/da run --config da.yaml --project <name> --layer api --contract` is **not** supported; repeat the flag instead: `/da run --config da.yaml --layer api --layer contract`, then `/da run --config da.yaml --layer ui`. (The comma form `--layer api,contract` is also not parsed by `da`; use the array/repeated flags.)
3. **Parallel jobs isolation**: pass `jobs: N` for independent cases. Cases must isolate shared accounts, SQLite files, tenant prefixes, or ports per worker using `${worker_id}` (and `worker_total` where available); never share mutable state across concurrent workers.
4. **Jobs mode requires independent witnesses**: `--jobs N` runs cases concurrently, so every verification stage must use an independent `WitnessRunner` rather than reusing another job's recorded output.

## Independence, Safety & Boundaries

- Agent-invoked `da_run` / `da_lint` runs are exploration and self-check aids only. They **never** substitute for host-side independent `WitnessRunner` attestation of recorded evidence.
- Keep `da run` strictly **0-token by default**; only pass `allowAi: true` when the user explicitly requests bounded AI use (`ai.judge`, `ai.extract`, `--on-failure ai-heal`).
- **Never weaken assertions to hide failures.** Tools and slash commands never forward `--allow-weaken`; a caller- or model-supplied approval flag is not proof of human approval. Ask the human to run `da --output json lint <paths> --against <baseline> --allow-weaken "<reason>"` directly in a terminal, and record any acknowledged `strength_findings` verbatim.
- **Argv values must not begin with `-`.** `target` and every option value (`config`, `against`, selectors, `vars`, `recordDir`, `sessionId`, `casePath`, …) are refused locally with `invalid_option` before any spawn if they start with `-`, and positionals are passed after `--`; `/da record` accepts only an allowlist of `da record` options (sources, `--name`, `-o`/`--out`, capture flags) and refuses everything else, including `--plugin`. This prevents `--allow-weaken=x`, `--plugin=<exe>`, and `--trust-config-plugins` from being injected as flags.
- This plugin is decoupled from SDK internals: it has **zero dependency on `ai4j-harness`** and must stay usable from any AI4J host. Do not import or shell out to `ai4j-harness` from plugin code.

## Bundled 0-Token RPA Templates

Start high-frequency flows directly via `/da template list` and `/da template init <id> cases/<name>.yaml`:

- `web-data-extract`: Browser portal login (`${env:PORTAL_USER}`, `${env:PORTAL_PASSWORD}`) + table wait & extraction.
- `web-form-batch-fill`: Parameterized `${var}` form submission reusing a persistent browser profile (`profile:`).
- `daily-cross-layer-inspection`: Unattended Studio RPA schedule template combining `http.request`, `browser.*`, and read-only `db.query` (`${env:INSPECTION_DB_URL}`).
- `desktop-visual-client`: Native desktop client automation combining UIA (`automation_id`), local zero-token `ocr:`, and PNG `image:` template matching (`${env:CLIENT_PIN}`).

## Recommended Hybrid RPA & Verification Workflow

1. **Preflight once**: Call `da_report` with `{"action":"doctor"}` (or `/da doctor`). If `da` is not installed, present the install one-liner to the user before proceeding.
2. **Scaffold, record, or explore once — then freeze to 0-token YAML**:
   - Scaffold a starter template (`/da template init <id> cases/<flow>.yaml`), record live interactions (`/da record --url <URL> -o cases/<flow>.yaml`), or start an interactive session (`da_session` with `action: "start"` → `step`/`snapshot`/`act` → `export`).
   - Sensitive fields (passwords, OTPs, PINs) are always bound via `${env:NAME}` (or AI4J Studio Schedule `credentialBindings`) — never plaintext.
   - If login, 2FA, or a CAPTCHA needs a human, call `da_session` with `action: "pause"` (optional `reason`) for human takeover, then `action: "resume"` once the user confirms. The active `sessionId` is surfaced with an `open_da_session` hint so desktop hosts can open the live session pane.
3. **Batch & unattended execution at 0 tokens**:
   - For loops over many rows/records, keep iteration and branching in AI4J and invoke `da_run` (or `da_session` `action: "replay"` with `vars` overrides) at 0 tokens per step.
   - For unattended recurring runs, create an `RPA · do-anything` schedule in AI4J Studio with `credentialBindings` (`ENV_NAME=credential:v1:<id>`), automatic offline `report.html` generation, and IM channel push.
   - When UI drift or unexpected modals occur during replay, set `onFailure: "ai-heal"` to recover only the broken step and re-export updated YAML.
4. **Verify backend truth & visual desktop clients**:
   - Pair UI actions (`browser.*`, `desktop.*` with UIA/`ocr:`/`image:`, `android.*`) with read-only backend checks (`db.query`, `redis.command`, `http.request`, `log.file`, `fs.watch`) and structured matchers (`matches`, `any_matches`, `all_match`, `gt`/`gte`/`lt`/`lte`, `length`).
5. **Deliver human-readable evidence**:
   - Pass `recordDir` on `da_run`, then call `da_report` (`action: "build"`, `recordDir`, `outPath`) to build a single-file offline `report.html`.
   - The report result returns `reportPath` and an `open_in_preview` hint for `report.html`; the run result returns `manifestPath`, `bundles`, parsed `assertions` (for all cases) and `open_file` hints for the record directory and failure bundles (bundles are hinted even without `recordDir`). Summarize the verdict clearly and surface these structured paths.
