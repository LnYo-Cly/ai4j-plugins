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

## Recommended Hybrid RPA & Verification Workflow

1. **Preflight once**: Call `da_report` with `{"action":"doctor"}`. If `da` is not installed, present the install one-liner to the user before proceeding.
2. **Explore once, freeze to 0-token YAML**:
   - Start a session (`da_session` with `action: "start"`).
   - Execute steps or inspect snapshots (`action: "step"` / `"snapshot"` / `"act"`).
   - Export a deterministic, model-free YAML case (`action: "export"`, `outPath: "cases/<flow>.yaml"`), then stop the session (`action: "stop"`).
3. **Batch & regression at 0 tokens**:
   - For loops over many rows/records, keep iteration and branching in AI4J and invoke `da_run` (or `da_session` `action: "replay"` with `vars` overrides) at 0 tokens per step.
   - When UI drift or unexpected modals occur during replay, set `onFailure: "ai-heal"` to recover only the broken step and re-export updated YAML.
4. **Verify backend truth**:
   - Pair UI actions (`browser.*`, `desktop.*`, `android.*`) with read-only backend checks (`db.query`, `redis.command`, `http.request`, `log.file`, `fs.watch`) and structured matchers (`matches`, `any_matches`, `all_match`, `gt`/`gte`/`lt`/`lte`, `length`).
5. **Deliver human-readable evidence**:
   - Pass `recordDir` on `da_run`, then call `da_report` (`action: "build"`, `recordDir`, `outPath`) to build a single-file offline `report.html`.
   - Summarize the verdict clearly and surface the generated HTML report or exported YAML path (using the host's deliverable/file presentation tool when available).
