# ai4j-plugin-do-anything

- **Coordinates**: `io.github.lnyo-cly.community:ai4j-plugin-do-anything:1.0.0`
- **Extension ID**: `do-anything`
- **Capabilities**: `tool` (`da_run`, `da_session`, `da_report`) · `command` (`/da <doctor|run|lint|schema|session|report|compare> [args...]`) · `skill` (`do-anything`) · `prompt` (`do-anything-automation`)
- **Env vars**: Optional `DA_BIN` (path to `da` executable, defaults to `da` on `PATH`), optional `DA_MODEL` (built-in model spec for `da session act` / `ai-heal`)
- **Min AI4J**: `2.6.0` (JDK 8+)

Pure-JDK 8 AI4J extension plugin bridging [do-anything (`da`)](https://github.com/LnYo-Cly/do-anything) into AI4J Studio (GUI), `ai4j` CLI/TUI, and custom Java SDK agents for cross-layer E2E verification and hybrid 0-token/AI-heal RPA automation.

## GUI & TUI Display Design

Every tool and `/da` slash command formats results as compact, ANSI-free visual status cards designed for both AI4J Studio's `max-h-56` tool cards and 80-column TUI panes, paired with a single-line `JSON:` summary trailer for downstream agent logic:

- Flat, scannable top-level tool arguments so AI4J Studio renders crisp 2-column argument chips.
- Clear `✓ PASS` / `✗ FAIL` / `! ERROR` case lines, first failing step + assertion diff, failure bundle paths, and HTML report output paths.
- Actionable `/da doctor` card reporting binary path, version, and enabled drivers (or cross-platform install one-liners when `da` is missing).

## Tools

| Tool ID | Purpose |
| --- | --- |
| `plugin__do-anything__da_run` | Run (`run`), validate (`lint`), or inspect registered drivers (`schema`) for deterministic YAML cases. |
| `plugin__do-anything__da_session` | Drive persistent interactive sessions (`start`, `step`, `snapshot`, `replay` with `stop`/`ai-heal`, `act`, `judge`, `extract`, `export`, `pause`, `resume`, `stop`, `list`). |
| `plugin__do-anything__da_report` | Check readiness (`doctor`), build self-contained offline HTML reports (`build`), or compare recorded runs (`compare`). |
