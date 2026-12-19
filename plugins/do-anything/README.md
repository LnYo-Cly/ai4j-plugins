# ai4j-plugin-do-anything

- **Coordinates**: `io.github.lnyo-cly.community:ai4j-plugin-do-anything:1.0.0`
- **Extension ID**: `do-anything`
- **Capabilities**: `tool` (`da_run`, `da_lint`, `da_session`, `da_report`) · `command` (`/da <doctor|template|record|run|lint|schema|session|report|compare> [args...]`) · `skill` (`do-anything`) · `prompt` (`do-anything-automation`)
- **Env vars**: Optional `DA_BIN` (path to `da` executable, defaults to `da` on `PATH`), optional `DA_MODEL` (built-in model spec for `da session act` / `ai-heal`)
- **Min AI4J**: `2.6.0` (JDK 8+)
- **Dependencies**: `ai4j-extension-api` only. The plugin never depends on `ai4j-harness`; host-side independent `WitnessRunner` attestation remains outside this plugin.

Pure-JDK 8 AI4J extension plugin bridging [do-anything (`da`)](https://github.com/LnYo-Cly/do-anything) into AI4J Studio (GUI), `ai4j` CLI/TUI, and custom Java SDK agents for cross-layer E2E verification and hybrid 0-token/AI-heal RPA automation.

## GUI & TUI Display Design

Every tool and `/da` slash command formats results as compact, ANSI-free visual status cards designed for both AI4J Studio's `max-h-56` tool cards and 80-column TUI panes, paired with a single-line `JSON:` summary trailer for downstream agent logic:

- Flat, scannable top-level tool arguments so AI4J Studio renders crisp 2-column argument chips.
- Clear `✓ PASS` / `✗ FAIL` / `! ERROR` case lines, first failing step + assertion diff, failure bundle paths, and HTML report output paths.
- Actionable `/da doctor` card reporting binary path, version, and enabled drivers (or cross-platform install one-liners when `da` is missing).
- **Structured contract**: every `JSON:` trailer carries `exitCode`, `allowAi`, `coverageScope` (`full` without selectors, `partial` with selectors or the run-level `manifest.json` `coverage_scope`), `report`/`reportPath`, `recordDir`, `manifestPath`, `sessionId`, `bundles`, parsed failing `assertions` rows, and Desktop action `hints`:
  - `open_in_preview` for report HTML (`report.html`);
  - `open_da_session` for an active/paused `sessionId`;
  - `open_file` for YAML/JSON/bundles/record directories/Markdown summaries.
- **Redaction**: credential-like argument values (`password`, `token`, `secret`, `pin`, etc.) and resolved `${env:NAME}` values are redacted to `***` in plugin output as defense-in-depth over `da`'s own secret redaction.

## Selectors & `da 0.3.14` Flags

`da_run` and `da_lint` accept `config` (`--config da.yaml`), repeated `project`, `suite`, `layer`, `tag`, `skipTag`, plus run-only `jobs`, `bail`, `summaryMd`, `reportLink`; `da_lint` adds the Goodhart assertion-strength guard `against` (`--against <baseline>`) and `allowWeaken`.

- **0-token default**: `allowAi` is `false` by default; `--allow-ai` (and `model` → `--model`) is forwarded only when `allowAi: true` is explicitly passed. `da report --summary-md` / `--report-link` are exposed as `summaryMd` / `reportLink` on `da_report` (`action: "build"`).
- **Human-approved weakening only**: `allowWeaken` (`--allow-weaken <reason>`) is forwarded only when `humanApproved: true` is also set; otherwise the tool returns `human_approval_required` locally without spawning `da`.
- **Stratified workflow**: L0 unit/typecheck + `da_lint` first, then `da_run` with `layer: ["api", "contract"]`, then `layer: "ui"`. With `jobs: N`, isolate concurrent workers via `${worker_id}`; each verification stage uses an independent `WitnessRunner`.
- **Human takeover**: `da_session` `pause` (optional `reason`) / `resume` for login, 2FA, or CAPTCHA; active sessions emit `open_da_session` hints.

`da list` is intentionally not exposed: the installed `da` CLI rejects `list` as an unknown subcommand. `manifestPath` / `coverage_scope` / `allow_ai` parsing also tolerates older `da` builds that do not yet write `manifest.json`.

## Tools

| Tool ID | Purpose |
| --- | --- |
| `plugin__do-anything__da_run` | Run (`run`), validate (`lint`), or inspect registered drivers (`schema`) for deterministic YAML cases. |
| `plugin__do-anything__da_lint` | Validate YAML cases with workspace selectors and optional `--against` / human-approved `--allow-weaken`. |
| `plugin__do-anything__da_session` | Drive persistent interactive sessions (`start`, `step`, `snapshot`, `replay` with `stop`/`ai-heal`, `act`, `judge`, `extract`, `export`, `pause`, `resume`, `stop`, `list`). |
| `plugin__do-anything__da_report` | Check readiness (`doctor`), build self-contained offline HTML reports (`build`), or compare recorded runs (`compare`). |

## Bundled 0-Token RPA Templates

Scaffold ready-to-run YAML cases directly from AI4J Studio chat or TUI with zero LLM tokens:

```text
/da template list
/da template show daily-cross-layer-inspection
/da template init daily-cross-layer-inspection cases/daily.yaml
```

| Template ID | Scenario | Required Env / Studio Credential Bindings |
| --- | --- | --- |
| `web-data-extract` | Browser portal login & structured report table extraction | `PORTAL_USER`, `PORTAL_PASSWORD` |
| `web-form-batch-fill` | Parameterized batch form submission reusing persistent browser profile | None |
| `daily-cross-layer-inspection` | Unattended Studio RPA schedule checking HTTP health + Web dashboard + read-only SQL | `INSPECTION_DB_URL` |
| `desktop-visual-client` | Native desktop client automation combining UIA, local `ocr:`, and PNG `image:` anchors | `CLIENT_PIN` |

You can also record live browser or desktop flows directly into secret-masked YAML with `/da record --url <URL> -o cases/flow.yaml`.
