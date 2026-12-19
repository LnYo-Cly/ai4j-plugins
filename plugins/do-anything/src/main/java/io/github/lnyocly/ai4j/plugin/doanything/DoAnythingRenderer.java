package io.github.lnyocly.ai4j.plugin.doanything;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Formats {@code da} CLI outputs into compact, ANSI-free visual cards tailored
 * for both AI4J Studio GUI tool cards ({@code max-h-56} monospace panes) and
 * narrow 80-column CLI/TUI terminals, paired with a single-line structured JSON
 * trailer for reliable LLM tool consumption.
 */
final class DoAnythingRenderer {

    private static final String RULE = "────────────────────────────────────────────────────────────";
    private static final int MAX_VISIBLE_CASES = 8;
    private static final int MAX_VISIBLE_ERRORS = 6;
    private static final int MAX_VISIBLE_STEPS = 8;
    private static final int MAX_RAW_CHARS = 2400;

    private DoAnythingRenderer() {
    }

    static String renderHelp() {
        StringBuilder sb = new StringBuilder();
        sb.append("[do-anything] Cross-layer testing & hybrid 0-token/AI-heal automation\n");
        sb.append(RULE).append('\n');
        sb.append("Commands:\n");
        sb.append("  /da doctor                             Check `da` binary & drivers\n");
        sb.append("  /da template list|show|init <id> <out> Scaffold bundled 0-token RPA YAML templates\n");
        sb.append("  /da record --url <URL> -o out.yaml     Record browser/desktop flow to YAML\n");
        sb.append("  /da run <path> [--var k=v] [--record d] Run YAML cases deterministically\n");
        sb.append("  /da lint <path>                        Validate cases without executing\n");
        sb.append("  /da session list|start|stop <id>       Manage live interactive sessions\n");
        sb.append("  /da session replay <id> <case.yaml>    Replay YAML (add --on-failure ai-heal)\n");
        sb.append("  /da session export <id> [-o out.yaml]  Export session to 0-token YAML\n");
        sb.append("  /da report <recordDir> [-o out.html]   Build offline HTML evidence report\n");
        sb.append("  /da compare <baseDir> <currentDir>     Compare two recorded runs\n");
        sb.append('\n');
        sb.append("Tools: plugin__do-anything__da_run | da_session | da_report\n");
        return sb.toString();
    }

    static String renderDoctor(boolean installed,
                               String binaryPath,
                               String versionText,
                               List<String> drivers,
                               String detail) {
        StringBuilder sb = new StringBuilder();
        Map<String, Object> meta = new LinkedHashMap<String, Object>();
        meta.put("ok", Boolean.valueOf(installed));
        meta.put("action", "doctor");
        meta.put("installed", Boolean.valueOf(installed));
        if (binaryPath != null) {
            meta.put("binary", binaryPath);
        }

        if (installed) {
            String ver = versionText == null || versionText.trim().isEmpty() ? "da" : versionText.trim();
            meta.put("version", ver);
            meta.put("drivers", drivers);
            sb.append("[do-anything doctor] READY · ").append(ver).append('\n');
            sb.append(RULE).append('\n');
            sb.append("✓ Binary:  ").append(binaryPath).append('\n');
            if (drivers != null && !drivers.isEmpty()) {
                sb.append("✓ Drivers: ").append(join(drivers, ", ")).append('\n');
            }
            sb.append("  Next:    /da run <case.yaml>  |  /da session start\n");
        } else {
            meta.put("error", "da_not_found");
            if (detail != null && !detail.trim().isEmpty()) {
                meta.put("detail", detail.trim());
            }
            sb.append("[do-anything doctor] NOT INSTALLED · `da` binary not found\n");
            sb.append(RULE).append('\n');
            sb.append("✗ Binary:  ").append(binaryPath).append('\n');
            sb.append("  Linux/macOS: curl -fsSL https://raw.githubusercontent.com/LnYo-Cly/do-anything/main/install.sh | sh\n");
            sb.append("  Windows:     irm https://raw.githubusercontent.com/LnYo-Cly/do-anything/main/install.ps1 | iex\n");
            sb.append("  Cargo:       cargo install do-anything --locked\n");
            sb.append("  Override:    set DA_BIN=/path/to/da\n");
        }

        sb.append("JSON: ").append(DoAnythingJson.stringify(meta));
        return sb.toString();
    }

    static String renderRun(String mode,
                            int exitCode,
                            String stdout,
                            String stderr,
                            String recordDir) {
        return renderRun(mode, exitCode, stdout, stderr, recordDir, false, false, null, null);
    }

    static String renderRun(String mode,
                            int exitCode,
                            String stdout,
                            String stderr,
                            String recordDir,
                            boolean allowAi,
                            boolean hasFilters,
                            java.io.File recordDirFile,
                            String summaryMd) {
        Map<String, Object> json = DoAnythingJson.tryParseObject(stdout);
        if (json == null) {
            return renderFallback("do-anything " + mode, exitCode, stdout, stderr);
        }

        if ("lint".equals(mode)) {
            return renderLint(exitCode, json, hasFilters);
        }
        if ("schema".equals(mode)) {
            return renderSchema(exitCode, json);
        }

        boolean ok = Boolean.TRUE.equals(DoAnythingJson.asBoolean(json.get("ok")));
        Map<String, Object> summary = DoAnythingJson.asMap(json.get("summary"));
        long casesTotal = longOrZero(summary.get("cases"));
        long passed = longOrZero(summary.get("cases_passed"));
        long failed = longOrZero(summary.get("cases_failed"));
        long errored = longOrZero(summary.get("cases_errored"));
        long filtered = longOrZero(summary.get("filtered"));
        long steps = longOrZero(summary.get("steps"));
        long stepsPassed = longOrZero(summary.get("steps_passed"));
        long durationMs = longOrZero(summary.get("duration_ms"));

        boolean manifestAllowAi = allowAi;
        String coverageScope = hasFilters ? "partial" : "full";
        String recordDirPath = recordDir == null ? null : recordDir.trim();
        String manifestPath = null;
        Map<String, Object> manifest = recordDirFile == null ? null : DoAnythingClient.readJsonFile(new java.io.File(recordDirFile, "manifest.json"));
        if (manifest != null) {
            manifestPath = recordDirPath == null ? new java.io.File(recordDirFile, "manifest.json").getPath()
                    : recordDirPath + "/manifest.json";
            Boolean mAllowAi = DoAnythingJson.asBoolean(manifest.get("allow_ai"));
            if (mAllowAi != null) {
                manifestAllowAi = mAllowAi.booleanValue();
            }
            String mScope = DoAnythingJson.asString(manifest.get("coverage_scope"));
            if (mScope != null && !mScope.trim().isEmpty()) {
                coverageScope = mScope.trim();
            }
        }

        String verdict = ok ? "PASS" : (exitCode == 3 ? "INVALID" : (exitCode == 4 ? "ENV ERROR" : (exitCode == 5 ? "TIMEOUT" : "FAIL")));

        StringBuilder sb = new StringBuilder();
        sb.append("[do-anything] ").append(verdict);
        if (casesTotal > 0) {
            sb.append(" · ").append(passed).append('/').append(casesTotal).append(" cases");
            if (failed > 0) {
                sb.append(" · ").append(failed).append(" failed");
            }
            if (errored > 0) {
                sb.append(" · ").append(errored).append(" errored");
            }
            if (filtered > 0) {
                sb.append(" · ").append(filtered).append(" filtered");
            }
            sb.append(" · ").append(stepsPassed).append('/').append(steps).append(" steps");
            sb.append(" · ").append(durationMs).append(" ms");
        }
        sb.append(" (exit ").append(exitCode).append(")\n");
        sb.append(RULE).append('\n');

        String filterError = DoAnythingJson.asString(json.get("filter_error"));
        if (filterError != null && !filterError.trim().isEmpty()) {
            sb.append("! ").append(truncate(filterError.trim(), 240)).append('\n');
        }

        List<Object> errors = DoAnythingJson.asList(json.get("errors"));
        if (!errors.isEmpty()) {
            int shown = Math.min(errors.size(), MAX_VISIBLE_ERRORS);
            for (int i = 0; i < shown; i++) {
                Map<String, Object> err = DoAnythingJson.asMap(errors.get(i));
                String file = orEmpty(DoAnythingJson.asString(err.get("file")));
                String msg = firstLine(DoAnythingJson.asString(err.get("message")));
                sb.append("✗ ").append(file).append(": ").append(truncate(msg, 140)).append('\n');
            }
            if (errors.size() > shown) {
                sb.append("  ... +").append(errors.size() - shown).append(" more errors\n");
            }
        }

        List<String> bundles = new ArrayList<String>();
        List<Object> assertionRows = new ArrayList<Object>();
        List<Object> cases = DoAnythingJson.asList(json.get("cases"));
        int shownCases = Math.min(cases.size(), MAX_VISIBLE_CASES);
        for (int i = 0; i < cases.size(); i++) {
            Map<String, Object> c = DoAnythingJson.asMap(cases.get(i));
            String status = orEmpty(DoAnythingJson.asString(c.get("status"))).toUpperCase(Locale.ROOT);
            String icon = "PASSED".equals(status) ? "✓" : ("FAILED".equals(status) ? "✗" : "!");
            String label = "PASSED".equals(status) ? "PASS " : ("FAILED".equals(status) ? "FAIL " : "ERROR");
            String file = orEmpty(DoAnythingJson.asString(c.get("file")));
            String name = orEmpty(DoAnythingJson.asString(c.get("name")));
            long ms = longOrZero(c.get("duration_ms"));
            List<Object> caseSteps = DoAnythingJson.asList(c.get("steps"));

            collectAssertionRows(assertionRows, name, caseSteps);
            String bundle = DoAnythingJson.asString(c.get("bundle"));
            if (bundle != null && !bundle.trim().isEmpty()) {
                bundles.add(bundle.trim());
            }
            if (i >= shownCases) {
                continue;
            }
            sb.append(icon).append(' ').append(label).append(' ')
                    .append(file).append(" [").append(truncate(name, 48)).append("] ")
                    .append(ms).append(" ms (").append(caseSteps.size()).append(" steps)\n");

            if (!"PASSED".equals(status)) {
                appendCaseFailureDetail(sb, c, caseSteps);
            }
            if (bundle != null && !bundle.trim().isEmpty()) {
                sb.append("  └─ bundle: ").append(bundle.trim()).append('\n');
            }
        }
        if (cases.size() > shownCases) {
            sb.append("  ... +").append(cases.size() - shownCases).append(" more cases\n");
        }

        if (recordDir != null && !recordDir.trim().isEmpty()) {
            sb.append("Record: ").append(recordDir.trim()).append('\n');
        }
        if (summaryMd != null && !summaryMd.trim().isEmpty()) {
            sb.append("Summary: ").append(summaryMd.trim()).append('\n');
        }

        Map<String, Object> compact = new LinkedHashMap<String, Object>();
        compact.put("ok", Boolean.valueOf(ok));
        compact.put("exitCode", Integer.valueOf(exitCode));
        compact.put("mode", mode);
        compact.put("cases", Long.valueOf(casesTotal));
        compact.put("passed", Long.valueOf(passed));
        compact.put("failed", Long.valueOf(failed));
        compact.put("errored", Long.valueOf(errored));
        compact.put("steps", Long.valueOf(steps));
        compact.put("durationMs", Long.valueOf(durationMs));
        compact.put("allowAi", Boolean.valueOf(manifestAllowAi));
        compact.put("coverageScope", coverageScope);
        if (!bundles.isEmpty()) {
            compact.put("bundles", bundles);
        }
        if (recordDir != null && !recordDir.trim().isEmpty()) {
            compact.put("recordDir", recordDir.trim());
        }
        if (manifestPath != null) {
            compact.put("manifestPath", manifestPath);
        }
        if (summaryMd != null && !summaryMd.trim().isEmpty()) {
            compact.put("summaryMd", summaryMd.trim());
        }
        if (!assertionRows.isEmpty()) {
            compact.put("assertions", assertionRows);
        }
        List<Object> hints = new ArrayList<Object>();
        if (recordDirFile != null) {
            hints.add(hint("open_file", recordDirPath, "Record directory"));
        }
        for (String bundle : bundles) {
            hints.add(hint("open_file", bundle, "Failure bundle"));
        }
        if (!hints.isEmpty()) {
            compact.put("hints", hints);
        }
        if (filterError != null && !filterError.trim().isEmpty()) {
            compact.put("filterError", filterError.trim());
        }
        if (!errors.isEmpty()) {
            compact.put("errorCount", Integer.valueOf(errors.size()));
        }
        sb.append("JSON: ").append(DoAnythingJson.stringify(compact));
        return sb.toString();
    }

    private static Map<String, Object> hint(String action, String path, String label) {
        Map<String, Object> h = new LinkedHashMap<String, Object>();
        h.put("action", action);
        if (path != null) {
            h.put("path", path);
        }
        if (label != null) {
            h.put("label", label);
        }
        return h;
    }

    private static void collectAssertionRows(List<Object> out, String caseName, List<Object> steps) {
        for (int i = 0; i < steps.size(); i++) {
            Map<String, Object> step = DoAnythingJson.asMap(steps.get(i));
            String name = orEmpty(DoAnythingJson.asString(step.get("name")));
            List<Object> assertions = DoAnythingJson.asList(step.get("assertions"));
            for (int j = 0; j < assertions.size(); j++) {
                Map<String, Object> a = DoAnythingJson.asMap(assertions.get(j));
                if (Boolean.FALSE.equals(DoAnythingJson.asBoolean(a.get("passed")))) {
                    Map<String, Object> row = new LinkedHashMap<String, Object>();
                    row.put("case", caseName);
                    row.put("step", (i + 1) + " " + name);
                    row.put("path", orEmpty(DoAnythingJson.asString(a.get("path"))));
                    row.put("comparison", orEmpty(DoAnythingJson.asString(a.get("comparison"))));
                    row.put("expected", DoAnythingJson.stringify(a.get("expected")));
                    row.put("actual", DoAnythingJson.stringify(a.get("actual")));
                    if (a.get("message") != null) {
                        row.put("message", String.valueOf(a.get("message")));
                    }
                    out.add(row);
                }
            }
        }
    }

    private static String renderLint(int exitCode, Map<String, Object> json) {
        return renderLint(exitCode, json, false);
    }

    private static String renderLint(int exitCode, Map<String, Object> json, boolean hasFilters) {
        boolean ok = Boolean.TRUE.equals(DoAnythingJson.asBoolean(json.get("ok")));
        long files = longOrZero(json.get("files"));
        List<Object> errors = DoAnythingJson.asList(json.get("errors"));
        List<Object> warnings = DoAnythingJson.asList(json.get("warnings"));
        List<Object> cases = DoAnythingJson.asList(json.get("cases"));
        List<Object> strengthFindings = DoAnythingJson.asList(json.get("strength_findings"));
        String against = DoAnythingJson.asString(json.get("against"));
        String acknowledgedReason = DoAnythingJson.asString(json.get("acknowledged_reason"));

        StringBuilder sb = new StringBuilder();
        sb.append("[do-anything lint] ").append(ok ? "OK" : "INVALID")
                .append(" · ").append(files).append(" files · ")
                .append(cases.size()).append(" cases · ")
                .append(errors.size()).append(" errors");
        if (!warnings.isEmpty()) {
            sb.append(" · ").append(warnings.size()).append(" warnings");
        }
        if (!strengthFindings.isEmpty()) {
            sb.append(" · ").append(strengthFindings.size()).append(" strength findings");
        }
        sb.append(" (exit ").append(exitCode).append(")\n");
        sb.append(RULE).append('\n');

        if (against != null && !against.trim().isEmpty()) {
            sb.append("Against: ").append(against.trim()).append('\n');
        }
        for (int i = 0; i < Math.min(strengthFindings.size(), MAX_VISIBLE_ERRORS); i++) {
            Map<String, Object> f = DoAnythingJson.asMap(strengthFindings.get(i));
            String kind = orEmpty(DoAnythingJson.asString(f.get("kind")));
            String msg = firstLine(DoAnythingJson.asString(f.get("message")));
            boolean acknowledged = Boolean.TRUE.equals(DoAnythingJson.asBoolean(f.get("acknowledged")));
            sb.append(acknowledged ? "! " : "✗ ").append(kind).append(": ").append(truncate(msg, 160)).append('\n');
        }
        if (acknowledgedReason != null && !acknowledgedReason.trim().isEmpty()) {
            sb.append("Acknowledged: ").append(truncate(acknowledgedReason.trim(), 200)).append('\n');
        }

        int shownErr = Math.min(errors.size(), MAX_VISIBLE_ERRORS);
        for (int i = 0; i < shownErr; i++) {
            Map<String, Object> err = DoAnythingJson.asMap(errors.get(i));
            sb.append("✗ ").append(orEmpty(DoAnythingJson.asString(err.get("file"))))
                    .append(": ").append(truncate(firstLine(DoAnythingJson.asString(err.get("message"))), 140))
                    .append('\n');
        }
        int shownWarn = Math.min(warnings.size(), 4);
        for (int i = 0; i < shownWarn; i++) {
            Map<String, Object> warn = DoAnythingJson.asMap(warnings.get(i));
            sb.append("! ").append(orEmpty(DoAnythingJson.asString(warn.get("file"))))
                    .append(": ").append(truncate(firstLine(DoAnythingJson.asString(warn.get("message"))), 140))
                    .append('\n');
        }
        if (ok && warnings.isEmpty()) {
            sb.append("✓ All discovered cases satisfy schema and variable contracts.\n");
        }

        Map<String, Object> compact = new LinkedHashMap<String, Object>();
        compact.put("ok", Boolean.valueOf(ok));
        compact.put("exitCode", Integer.valueOf(exitCode));
        compact.put("mode", "lint");
        compact.put("files", Long.valueOf(files));
        compact.put("cases", Integer.valueOf(cases.size()));
        compact.put("errors", Integer.valueOf(errors.size()));
        compact.put("warnings", Integer.valueOf(warnings.size()));
        compact.put("allowAi", Boolean.FALSE);
        compact.put("coverageScope", hasFilters ? "partial" : "full");
        if (against != null && !against.trim().isEmpty()) {
            compact.put("against", against.trim());
        }
        if (!strengthFindings.isEmpty()) {
            compact.put("strengthFindings", strengthFindings);
        }
        if (acknowledgedReason != null && !acknowledgedReason.trim().isEmpty()) {
            compact.put("acknowledged_reason", acknowledgedReason.trim());
        }
        sb.append("JSON: ").append(DoAnythingJson.stringify(compact));
        return sb.toString();
    }

    private static String renderSchema(int exitCode, Map<String, Object> json) {
        Map<String, Object> defs = DoAnythingJson.asMap(json.get("$defs"));
        List<String> steps = new ArrayList<String>();
        for (String key : defs.keySet()) {
            if (key.contains(".")) {
                steps.add(key);
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("[do-anything schema] OK · ").append(steps.size()).append(" registered steps/observers (exit ")
                .append(exitCode).append(")\n");
        sb.append(RULE).append('\n');
        if (!steps.isEmpty()) {
            sb.append("Steps: ").append(truncate(join(steps, ", "), 360)).append('\n');
        }
        Map<String, Object> compact = new LinkedHashMap<String, Object>();
        compact.put("ok", Boolean.valueOf(exitCode == 0));
        compact.put("exitCode", Integer.valueOf(exitCode));
        compact.put("mode", "schema");
        compact.put("allowAi", Boolean.FALSE);
        compact.put("coverageScope", "full");
        compact.put("registeredCount", Integer.valueOf(steps.size()));
        compact.put("registered", steps);
        sb.append("JSON: ").append(DoAnythingJson.stringify(compact));
        return sb.toString();
    }

    static String renderSession(String action, int exitCode, String stdout, String stderr) {
        return renderSession(action, exitCode, stdout, stderr, null);
    }

    static String renderSession(String action, int exitCode, String stdout, String stderr, String sessionsDir) {
        Map<String, Object> json = DoAnythingJson.tryParseObject(stdout);
        if (json == null) {
            return renderFallback("do-anything session " + action, exitCode, stdout, stderr);
        }

        boolean ok = Boolean.TRUE.equals(DoAnythingJson.asBoolean(json.get("ok"))) || exitCode == 0;
        String sessionId = DoAnythingJson.asString(json.get("session_id"));
        boolean pausedForHuman = Boolean.TRUE.equals(DoAnythingJson.asBoolean(json.get("paused_for_human")));

        StringBuilder sb = new StringBuilder();
        sb.append("[do-anything session] ").append(ok ? "OK" : "FAIL")
                .append(" · ").append(action);
        if (sessionId != null && !sessionId.isEmpty()) {
            sb.append(" · ").append(sessionId);
        }
        sb.append(" (exit ").append(exitCode).append(")\n");
        sb.append(RULE).append('\n');

        Map<String, Object> compact = new LinkedHashMap<String, Object>();
        compact.put("ok", Boolean.valueOf(ok));
        compact.put("exitCode", Integer.valueOf(exitCode));
        compact.put("action", action);
        compact.put("allowAi", Boolean.FALSE);
        if (sessionsDir != null && !sessionsDir.trim().isEmpty()) {
            compact.put("sessionsDir", sessionsDir.trim());
        }
        if (sessionId != null) {
            compact.put("sessionId", sessionId);
        }
        if (!"list".equals(action) && sessionId != null && !sessionId.isEmpty()) {
            boolean liveAction = "start".equals(action) || "pause".equals(action) || "resume".equals(action)
                    || "replay".equals(action) || "step".equals(action) || "act".equals(action)
                    || "judge".equals(action) || "extract".equals(action) || "snapshot".equals(action);
            compact.put("active", Boolean.valueOf(ok && liveAction));
        }
        if (json.containsKey("paused_for_human")) {
            compact.put("pausedForHuman", Boolean.valueOf(pausedForHuman));
        }

        if ("replay".equals(action)) {
            String caseName = DoAnythingJson.asString(json.get("case_name"));
            long replayed = longOrZero(json.get("replayed_steps"));
            long healed = longOrZero(json.get("healed_steps"));
            boolean alive = Boolean.TRUE.equals(DoAnythingJson.asBoolean(json.get("session_alive")));
            if (caseName != null) {
                sb.append("Case:    ").append(caseName).append('\n');
                compact.put("caseName", caseName);
            }
            sb.append("Steps:   ").append(replayed).append(" replayed (0-token) · ")
                    .append(healed).append(" healed · session ")
                    .append(alive ? "alive" : "closed").append('\n');
            compact.put("replayedSteps", Long.valueOf(replayed));
            compact.put("healedSteps", Long.valueOf(healed));
            compact.put("sessionAlive", Boolean.valueOf(alive));
            Map<String, Object> saved = DoAnythingJson.asMap(json.get("saved_vars"));
            if (!saved.isEmpty()) {
                sb.append("Vars:    ").append(truncate(formatFlatMap(saved), 140)).append('\n');
                compact.put("savedVars", saved);
            }
        } else if ("export".equals(action)) {
            String caseName = DoAnythingJson.asString(json.get("case_name"));
            long exported = longOrZero(json.get("exported_steps"));
            String path = DoAnythingJson.asString(json.get("path"));
            sb.append("Case:    ").append(orEmpty(caseName)).append(" (").append(exported).append(" exported steps)\n");
            if (path != null) {
                sb.append("Output:  ").append(path).append('\n');
                compact.put("outPath", path);
            }
            compact.put("caseName", caseName);
            compact.put("exportedSteps", Long.valueOf(exported));
            if (path != null && !path.trim().isEmpty()) {
                List<Object> exportHints = new ArrayList<Object>();
                exportHints.add(hint("open_file", path.trim(), "Exported YAML"));
                compact.put("hints", exportHints);
            }
        } else if ("list".equals(action)) {
            List<Object> sessions = DoAnythingJson.asList(json.get("sessions"));
            sb.append("Active:  ").append(sessions.size()).append(" session(s)\n");
            int shown = Math.min(sessions.size(), MAX_VISIBLE_STEPS);
            List<Object> sessionList = new ArrayList<Object>();
            List<Object> sessionHints = new ArrayList<Object>();
            for (int i = 0; i < shown; i++) {
                Map<String, Object> item = DoAnythingJson.asMap(sessions.get(i));
                String id = orEmpty(DoAnythingJson.asString(item.get("session_id")));
                if (id.isEmpty()) {
                    id = orEmpty(DoAnythingJson.asString(item.get("id")));
                }
                sb.append("  • ").append(id).append('\n');
                Map<String, Object> entry = new LinkedHashMap<String, Object>();
                entry.put("sessionId", id);
                if (item.get("status") != null) {
                    entry.put("status", item.get("status"));
                }
                sessionList.add(entry);
                if (!id.isEmpty()) {
                    Map<String, Object> h = hint("open_da_session", id, "Open live session");
                    h.put("sessionId", id);
                    sessionHints.add(h);
                }
            }
            compact.put("count", Integer.valueOf(sessions.size()));
            if (!sessionList.isEmpty()) {
                compact.put("sessions", sessionList);
            }
            if (!sessionHints.isEmpty()) {
                compact.put("hints", sessionHints);
            }
        } else if ("step".equals(action)) {
            Map<String, Object> step = DoAnythingJson.asMap(json.get("step"));
            String stepName = orEmpty(DoAnythingJson.asString(step.get("name")));
            String stepStatus = orEmpty(DoAnythingJson.asString(step.get("status")));
            long ms = longOrZero(step.get("duration_ms"));
            sb.append(ok ? "✓ " : "✗ ").append(stepName).append(" [").append(stepStatus).append("] ")
                    .append(ms).append(" ms\n");
            Map<String, Object> saved = DoAnythingJson.asMap(step.get("saved"));
            if (!saved.isEmpty()) {
                sb.append("Saved:   ").append(truncate(formatFlatMap(saved), 140)).append('\n');
                compact.put("saved", saved);
            }
            compact.put("step", stepName);
            compact.put("status", stepStatus);
        } else if ("start".equals(action)) {
            sb.append("✓ Session started and ready for steps or replay.\n");
        } else if ("pause".equals(action)) {
            String pausedReason = DoAnythingJson.asString(json.get("paused_reason"));
            if (pausedReason != null && !pausedReason.trim().isEmpty()) {
                compact.put("pausedReason", pausedReason.trim());
                sb.append("✓ Session paused for human takeover: ").append(truncate(pausedReason.trim(), 160)).append('\n');
            } else {
                sb.append("✓ Session paused for human takeover.\n");
            }
        } else if ("resume".equals(action)) {
            sb.append("✓ Session resumed.\n");
        } else if ("stop".equals(action)) {
            sb.append("✓ Session stopped and resources released.\n");
        } else {
            String summaryText = DoAnythingJson.asString(json.get("summary"));
            if (summaryText != null && !summaryText.trim().isEmpty()) {
                sb.append(truncate(summaryText.trim(), 240)).append('\n');
            }
        }

        Map<String, Object> err = DoAnythingJson.asMap(json.get("error"));
        if (err.isEmpty()) {
            err = DoAnythingJson.asMap(DoAnythingJson.asMap(json.get("step")).get("error"));
        }
        if (!err.isEmpty()) {
            String kind = orEmpty(DoAnythingJson.asString(err.get("kind")));
            String msg = firstLine(DoAnythingJson.asString(err.get("message")));
            sb.append("✗ Error (").append(kind).append("): ").append(truncate(msg, 220)).append('\n');
            compact.put("errorKind", kind);
            compact.put("errorMessage", msg);
        }

        if (sessionId != null && !sessionId.isEmpty() && compact.get("active") == Boolean.TRUE) {
            List<Object> liveHints = new ArrayList<Object>();
            Map<String, Object> live = hint("open_da_session", sessionId, "Open live session");
            live.put("sessionId", sessionId);
            liveHints.add(live);
            compact.put("hints", liveHints);
        }
        sb.append("JSON: ").append(DoAnythingJson.stringify(compact));
        return sb.toString();
    }

    static String renderReport(int exitCode, String stdout, String stderr) {
        return renderReport(exitCode, stdout, stderr, null);
    }

    static String renderReport(int exitCode, String stdout, String stderr, String summaryMd) {
        Map<String, Object> json = DoAnythingJson.tryParseObject(stdout);
        if (json == null) {
            return renderFallback("do-anything report", exitCode, stdout, stderr);
        }
        boolean ok = Boolean.TRUE.equals(DoAnythingJson.asBoolean(json.get("ok"))) || exitCode == 0;
        String reportPath = orEmpty(DoAnythingJson.asString(json.get("report")));
        long cases = longOrZero(json.get("cases"));
        long passed = longOrZero(json.get("passed"));
        long failed = longOrZero(json.get("failed"));
        long errors = longOrZero(json.get("errors"));
        long images = longOrZero(json.get("images_embedded"));
        long bytes = longOrZero(json.get("bytes"));

        StringBuilder sb = new StringBuilder();
        sb.append("[do-anything report] ").append(ok ? "OK" : "FAIL")
                .append(" · ").append(cases).append(" cases (")
                .append(passed).append(" passed, ").append(failed).append(" failed, ")
                .append(errors).append(" errors) (exit ").append(exitCode).append(")\n");
        sb.append(RULE).append('\n');
        if (!reportPath.isEmpty()) {
            sb.append("✓ HTML:   ").append(reportPath)
                    .append(" (").append(formatKilobytes(bytes)).append(" · ")
                    .append(images).append(" screenshots)\n");
        }
        if (!ok && stderr != null && !stderr.trim().isEmpty()) {
            sb.append("✗ Detail: ").append(truncate(firstLine(stderr), 200)).append('\n');
        }
        Map<String, Object> compact = new LinkedHashMap<String, Object>();
        if (json.containsKey("ok")) {
            compact.put("ok", json.get("ok"));
        } else {
            compact.put("ok", Boolean.valueOf(ok));
        }
        compact.put("exitCode", Integer.valueOf(exitCode));
        compact.put("action", "build");
        if (!reportPath.isEmpty()) {
            compact.put("report", reportPath);
            compact.put("reportPath", reportPath);
        }
        if (summaryMd != null && !summaryMd.trim().isEmpty()) {
            compact.put("summaryMd", summaryMd.trim());
        }
        compact.put("cases", Long.valueOf(cases));
        compact.put("passed", Long.valueOf(passed));
        compact.put("failed", Long.valueOf(failed));
        compact.put("errored", Long.valueOf(errors));
        compact.put("images_embedded", Long.valueOf(images));
        compact.put("bytes", Long.valueOf(bytes));
        List<Object> hints = new ArrayList<Object>();
        if (!reportPath.isEmpty() && reportPath.toLowerCase(Locale.ROOT).endsWith(".html")) {
            hints.add(hint("open_in_preview", reportPath, "HTML evidence report"));
        }
        if (summaryMd != null && !summaryMd.trim().isEmpty()) {
            hints.add(hint("open_file", summaryMd.trim(), "Markdown summary"));
        }
        if (!hints.isEmpty()) {
            compact.put("hints", hints);
        }
        sb.append("JSON: ").append(DoAnythingJson.stringify(compact));
        return sb.toString();
    }

    static String renderRecord(int exitCode, String stdout, String stderr) {
        Map<String, Object> json = DoAnythingJson.tryParseObject(stdout);
        if (json == null) {
            return renderFallback("do-anything record", exitCode, stdout, stderr);
        }
        boolean ok = Boolean.TRUE.equals(DoAnythingJson.asBoolean(json.get("ok"))) || exitCode == 0;
        String caseName = orEmpty(DoAnythingJson.asString(json.get("case_name")));
        long rawEvents = longOrZero(json.get("raw_events"));
        long stepCount = longOrZero(json.get("step_count"));
        String outputPath = DoAnythingJson.asString(json.get("output_path"));
        List<Object> envVars = DoAnythingJson.asList(json.get("required_env_vars"));

        StringBuilder sb = new StringBuilder();
        sb.append("[do-anything record] ").append(ok ? "OK" : "FAIL");
        if (ok) {
            sb.append(" · ").append(stepCount).append(" steps (from ").append(rawEvents).append(" events)");
        }
        sb.append(" (exit ").append(exitCode).append(")\n");
        sb.append(RULE).append('\n');

        Map<String, Object> compact = new LinkedHashMap<String, Object>();
        compact.put("ok", Boolean.valueOf(ok));
        compact.put("exitCode", Integer.valueOf(exitCode));
        compact.put("mode", "record");
        if (ok) {
            if (!caseName.isEmpty()) {
                sb.append("Case:    ").append(caseName).append('\n');
                compact.put("caseName", caseName);
            }
            if (outputPath != null && !outputPath.trim().isEmpty()) {
                sb.append("✓ YAML:  ").append(outputPath.trim()).append('\n');
                compact.put("outputPath", outputPath.trim());
            }
            compact.put("rawEvents", Long.valueOf(rawEvents));
            compact.put("stepCount", Long.valueOf(stepCount));
            if (!envVars.isEmpty()) {
                List<String> names = new ArrayList<String>(envVars.size());
                for (Object item : envVars) {
                    String s = DoAnythingJson.asString(item);
                    if (s != null && !s.trim().isEmpty()) {
                        names.add(s.trim());
                    }
                }
                if (!names.isEmpty()) {
                    sb.append("Secrets: ").append(join(names, ", ")).append(" (masked as ${env:...})\n");
                    compact.put("requiredEnvVars", names);
                }
            }
        } else {
            String err = DoAnythingJson.asString(json.get("error"));
            String detail = (err != null && !err.trim().isEmpty()) ? err.trim() : firstLine(stderr);
            if (!detail.isEmpty()) {
                sb.append("✗ Detail: ").append(truncate(detail, 220)).append('\n');
                compact.put("error", detail);
            }
        }
        sb.append("JSON: ").append(DoAnythingJson.stringify(compact));
        return sb.toString();
    }

    static String renderCompare(int exitCode, String stdout, String stderr) {
        Map<String, Object> json = DoAnythingJson.tryParseObject(stdout);
        if (json == null) {
            return renderFallback("do-anything compare", exitCode, stdout, stderr);
        }
        boolean ok = Boolean.TRUE.equals(DoAnythingJson.asBoolean(json.get("ok"))) || exitCode == 0;
        StringBuilder sb = new StringBuilder();
        sb.append("[do-anything compare] ").append(ok ? "NO REGRESSIONS" : "REGRESSIONS FOUND")
                .append(" (exit ").append(exitCode).append(")\n");
        sb.append(RULE).append('\n');
        sb.append("JSON: ").append(truncate(DoAnythingJson.stringify(json), MAX_RAW_CHARS));
        return sb.toString();
    }

    static String renderError(String scope, String code, String message) {
        StringBuilder sb = new StringBuilder();
        sb.append('[').append(scope).append("] ERROR · ").append(code).append('\n');
        sb.append(RULE).append('\n');
        sb.append("✗ ").append(message).append('\n');
        Map<String, Object> err = new LinkedHashMap<String, Object>();
        err.put("ok", Boolean.FALSE);
        err.put("error", code);
        err.put("message", message);
        sb.append("JSON: ").append(DoAnythingJson.stringify(err));
        return sb.toString();
    }

    private static String renderFallback(String scope, int exitCode, String stdout, String stderr) {
        StringBuilder sb = new StringBuilder();
        sb.append('[').append(scope).append("] ").append(exitCode == 0 ? "OK" : "FAIL")
                .append(" (exit ").append(exitCode).append(")\n");
        sb.append(RULE).append('\n');
        String combined = (stderr != null && !stderr.trim().isEmpty()) ? stderr.trim() : orEmpty(stdout).trim();
        if (!combined.isEmpty()) {
            sb.append(truncate(combined, MAX_RAW_CHARS)).append('\n');
        }
        Map<String, Object> meta = new LinkedHashMap<String, Object>();
        meta.put("ok", Boolean.valueOf(exitCode == 0));
        meta.put("exitCode", Integer.valueOf(exitCode));
        if (!combined.isEmpty()) {
            meta.put("output", truncate(combined, 600));
        }
        sb.append("JSON: ").append(DoAnythingJson.stringify(meta));
        return sb.toString();
    }

    private static void appendCaseFailureDetail(StringBuilder sb, Map<String, Object> caseObj, List<Object> steps) {
        for (int i = 0; i < steps.size(); i++) {
            Map<String, Object> step = DoAnythingJson.asMap(steps.get(i));
            String st = orEmpty(DoAnythingJson.asString(step.get("status")));
            if ("passed".equals(st) || "skipped".equals(st)) {
                continue;
            }
            String stepName = orEmpty(DoAnythingJson.asString(step.get("name")));
            List<Object> assertions = DoAnythingJson.asList(step.get("assertions"));
            boolean printedAssertion = false;
            for (int j = 0; j < assertions.size(); j++) {
                Map<String, Object> a = DoAnythingJson.asMap(assertions.get(j));
                if (Boolean.FALSE.equals(DoAnythingJson.asBoolean(a.get("passed")))) {
                    sb.append("  └─ step ").append(i + 1).append(" (").append(stepName).append("): ")
                            .append(orEmpty(DoAnythingJson.asString(a.get("path")))).append(' ')
                            .append(orEmpty(DoAnythingJson.asString(a.get("comparison")))).append(' ')
                            .append(DoAnythingJson.stringify(a.get("expected")))
                            .append(" (actual ").append(DoAnythingJson.stringify(a.get("actual"))).append(")\n");
                    printedAssertion = true;
                    break;
                }
            }
            if (!printedAssertion) {
                Map<String, Object> err = DoAnythingJson.asMap(step.get("error"));
                String msg = firstLine(DoAnythingJson.asString(err.get("message")));
                if (!msg.isEmpty()) {
                    sb.append("  └─ step ").append(i + 1).append(" (").append(stepName).append("): ")
                            .append(truncate(msg, 140)).append('\n');
                }
            }
            return;
        }
        Map<String, Object> caseErr = DoAnythingJson.asMap(caseObj.get("error"));
        String msg = firstLine(DoAnythingJson.asString(caseErr.get("message")));
        if (!msg.isEmpty()) {
            sb.append("  └─ ").append(truncate(msg, 140)).append('\n');
        }
    }

    private static String formatFlatMap(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (!first) {
                sb.append(", ");
            }
            first = false;
            sb.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return sb.toString();
    }

    private static String formatKilobytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        return String.format(Locale.ROOT, "%.1f KB", Double.valueOf(bytes / 1024.0d));
    }

    private static long longOrZero(Object value) {
        Long l = DoAnythingJson.asLong(value);
        return l == null ? 0L : l.longValue();
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String firstLine(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        int idx = trimmed.indexOf('\n');
        return idx < 0 ? trimmed : trimmed.substring(0, idx).trim();
    }

    private static String truncate(String text, int maxChars) {
        if (text == null || text.length() <= maxChars) {
            return text == null ? "" : text;
        }
        return text.substring(0, Math.max(0, maxChars - 3)) + "...";
    }

    private static String join(List<String> items, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(items.get(i));
        }
        return sb.toString();
    }
}
