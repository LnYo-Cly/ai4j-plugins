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
- **Structured contract**: every `JSON:` trailer carries per-tool fields, all emitted as machine-readable JSON:
  - `da_run`: `ok`, `exitCode`, `mode`, `cases`, `passed`, `failed`, `errored`, `steps`, `durationMs`, `allowAi`, `coverageScope` (`full` without selectors, `partial` with selectors or the run-level `manifest.json` `coverage_scope`), `recordDir`, `manifestPath`, `summaryMd`, `bundles`, parsed failing `assertions` rows (all cases, not only the 8 visible in the visual card), `filterError`, `errorCount`, and `hints`.
  - `da_lint`: `ok`, `exitCode`, `mode`, `files`, `cases`, `errors`, `warnings`, `allowAi`, `coverageScope`, `against`, `strengthFindings`, `acknowledged_reason`.
  - `da_session`: `ok`, `exitCode`, `action`, `allowAi`, `sessionsDir`, `sessionId`, `active`, `pausedForHuman`, `pausedReason` (pause with a reason), `replay`/`export`/`list`/`step` fields, and `hints`.
  - `da_report`: `ok`, `exitCode`, `action`, `report`/`reportPath`, `summaryMd`, `cases`, `passed`, `failed`, `errored`, `images_embedded`, `bytes`, and `hints` (`open_in_preview`, `open_file`); `da_report` does not emit `allowAi` or `coverageScope`.
  - Desktop action `hints`: `open_in_preview` for report HTML (`report.html`); `open_da_session` for an active/paused `sessionId` (including `action: "start"`); `open_file` for YAML/JSON/bundles/record directories/Markdown summaries.
- **Redaction**: credential-like argument values (`password`, `token`, `secret`, `pin`, etc., in map-form `vars`, list-form `vars: ["password=..."]`, `/da run --var`) and resolved `${env:NAME}` values are redacted to `***` in plugin output as defense-in-depth over `da`'s own secret redaction. Only JSON string values in the `JSON:` trailer are rewritten, so keys, booleans, numbers and null literals are never corrupted. `/da record` accepts only the documented `da record` options, so the old `record --password`/`--token`/`--secret` pass-through does not exist.

## Selectors & `da 0.3.14`/`0.3.15` Flags

`da_run` and `da_lint` accept `config` (`--config da.yaml`), repeated `project`, `suite`, `layer`, `tag`, `skipTag`, plus run-only `jobs`, `bail`, `summaryMd`, `reportLink`; `da_lint` adds the Goodhart assertion-strength guard `against` (`--against <baseline>`).

- **0-token default**: `allowAi` is `false` by default; `--allow-ai` (and `model` → `--model`) is forwarded only when `allowAi: true` is explicitly passed. `da report --summary-md` / `--report-link` are exposed as `summaryMd` / `reportLink` on `da_report` (`action: "build"`).
- **Weakening stays manual**: `da_lint`, `da_run` `/da lint`, and the slash command never forward `--allow-weaken`; `allowWeaken` (even with a caller-supplied approval boolean) is refused locally with `human_approval_required` and never spawns `da`. Assertion weakening requires a human to run `da --output json lint <paths> --against <baseline> --allow-weaken "<reason>"` directly in a terminal.
- **No argv option injection**: every caller-controlled value (`target`, `config`, `against`, selectors, `vars`, `recordDir`, `summaryMd`, `sessionId`, `casePath`, `reason`, …) is refused locally with `invalid_option` before any spawn when it begins with `-`, and positionals are emitted after the `--` separator (`da 0.3.14`/`0.3.15` support it), so a value such as `--allow-weaken=x`, `--plugin=<exe>`, or `--trust-config-plugins` can never become a `da` flag. The `/da record` slash command accepts only an allowlist of `da record` options (sources, `--name`, `-o`/`--out`, capture flags) and refuses everything else, including `--plugin`.
- **Stratified workflow**: L0 unit/typecheck + `da_lint` first, then `da_run` with `layer: ["api", "contract"]`, then `layer: "ui"`. With `jobs: N`, isolate concurrent workers via `${worker_id}`; each verification stage uses an independent `WitnessRunner`.
- **Human takeover**: `da_session` `pause` (optional `reason`) / `resume` for login, 2FA, or CAPTCHA; active, paused and started sessions emit `active: true` and `open_da_session` hints.

`da list` is intentionally not exposed: both `da 0.3.14` and `da 0.3.15` reject `list` as an unknown subcommand. `manifestPath` / `coverage_scope` / `allow_ai` parsing also tolerates `da` builds that do not yet write `manifest.json`.

## Tools

| Tool ID | Purpose |
| --- | --- |
| `plugin__do-anything__da_run` | Run (`run`), validate (`lint`), or inspect registered drivers (`schema`) for deterministic YAML cases. |
| `plugin__do-anything__da_lint` | Validate YAML cases with workspace selectors and optional `--against`; `--allow-weaken` is refused in tools and must be run manually in a terminal. |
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
