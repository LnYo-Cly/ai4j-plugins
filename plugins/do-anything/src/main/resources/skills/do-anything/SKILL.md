---
name: do-anything
description: Cross-layer E2E verification and hybrid 0-token/AI-heal automation across Web, Desktop, Android, HTTP, CLI, SQL, and Redis using do-anything (da).
---

# do-anything Automation & Verification Skill

Use this plugin to combine **AI4J** (planning, data batching, control flow, Excel/PDF/API logic) with **do-anything (`da`)** (deterministic cross-layer execution, 0-token YAML replay, bounded local AI heal, failure bundles, and offline HTML reports).

## Tools

- `plugin__do-anything__da_report`: Check `da` readiness (`action: "doctor"`), generate offline HTML reports (`action: "build"`), or diff runs (`action: "compare"`).
- `plugin__do-anything__da_run`: Run (`mode: "run"`), validate (`mode: "lint"`), or inspect drivers (`mode: "schema"`) for deterministic YAML cases.
- `plugin__do-anything__da_session`: Drive stateful sessions (`start`, `step`, `snapshot`, `replay`, `act`, `judge`, `extract`, `export`, `pause`, `resume`, `stop`, `list`).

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
3. **Batch & unattended execution at 0 tokens**:
   - For loops over many rows/records, keep iteration and branching in AI4J and invoke `da_run` (or `da_session` `action: "replay"` with `vars` overrides) at 0 tokens per step.
   - For unattended recurring runs, create an `RPA · do-anything` schedule in AI4J Studio with `credentialBindings` (`ENV_NAME=credential:v1:<id>`), automatic offline `report.html` generation, and IM channel push.
   - When UI drift or unexpected modals occur during replay, set `onFailure: "ai-heal"` to recover only the broken step and re-export updated YAML.
4. **Verify backend truth & visual desktop clients**:
   - Pair UI actions (`browser.*`, `desktop.*` with UIA/`ocr:`/`image:`, `android.*`) with read-only backend checks (`db.query`, `redis.command`, `http.request`, `log.file`, `fs.watch`) and structured matchers (`matches`, `any_matches`, `all_match`, `gt`/`gte`/`lt`/`lte`, `length`).
5. **Deliver human-readable evidence**:
   - Pass `recordDir` on `da_run`, then call `da_report` (`action: "build"`, `recordDir`, `outPath`) to build a single-file offline `report.html`.
   - Summarize the verdict clearly and surface the generated HTML report or exported YAML path (using the host's deliverable/file presentation tool when available).
