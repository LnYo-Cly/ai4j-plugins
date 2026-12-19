package io.github.lnyocly.ai4j.plugin.doanything;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Pure-JDK 8 process bridge to the {@code da} CLI binary (zero shell invocation,
 * bounded timeouts, bounded pipe draining, and injectable {@link CommandRunner}
 * for 100% offline unit tests).
 */
final class DoAnythingClient {

    static final String BIN_ENV = "DA_BIN";
    static final String BIN_PROP = "ai4j.extensions.do-anything.bin";
    static final String DEFAULT_BIN = "da";
    private static final int DEFAULT_TIMEOUT_SEC = 120;
    private static final int MIN_TIMEOUT_SEC = 1;
    private static final int MAX_TIMEOUT_SEC = 600;
    private static final int MAX_STREAM_BYTES = 256 * 1024;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    interface CommandRunner {
        ExecResult run(List<String> command, File workDir, int timeoutSec);
    }

    static final class ExecResult {
        final int exitCode;
        final String stdout;
        final String stderr;
        final boolean notFound;
        final boolean timedOut;
        final String ioError;

        ExecResult(int exitCode, String stdout, String stderr, boolean notFound, boolean timedOut, String ioError) {
            this.exitCode = exitCode;
            this.stdout = stdout == null ? "" : stdout;
            this.stderr = stderr == null ? "" : stderr;
            this.notFound = notFound;
            this.timedOut = timedOut;
            this.ioError = ioError;
        }

        static ExecResult ok(int exitCode, String stdout, String stderr) {
            return new ExecResult(exitCode, stdout, stderr, false, false, null);
        }

        static ExecResult notFound(String detail) {
            return new ExecResult(127, "", "", true, false, detail);
        }

        static ExecResult timedOut(int timeoutSec, String stdout, String stderr) {
            return new ExecResult(5, stdout, stderr, false, true, "Timed out after " + timeoutSec + "s");
        }
    }

    private static volatile CommandRunner commandRunner = new ProcessCommandRunner();

    private DoAnythingClient() {
    }

    static void setCommandRunnerForTest(CommandRunner runner) {
        commandRunner = runner == null ? new ProcessCommandRunner() : runner;
    }

    static void resetCommandRunnerForTest() {
        commandRunner = new ProcessCommandRunner();
    }

    static String resolveBinary() {
        String prop = System.getProperty(BIN_PROP);
        if (prop != null && !prop.trim().isEmpty()) {
            return prop.trim();
        }
        String env = System.getenv(BIN_ENV);
        if (env != null && !env.trim().isEmpty()) {
            return env.trim();
        }
        return DEFAULT_BIN;
    }

    static String executeRun(String argumentsJson) {
        Map<String, Object> args = DoAnythingJson.parseObjectOrEmpty(argumentsJson);
        String mode = DoAnythingJson.asNonBlankString(args, "mode");
        mode = mode == null ? "run" : mode.toLowerCase(Locale.ROOT);
        if (!"run".equals(mode) && !"lint".equals(mode) && !"schema".equals(mode)) {
            return DoAnythingRenderer.renderError(
                    "do-anything", "invalid_mode", "Unsupported mode '" + mode + "'; expected run, lint, or schema.");
        }

        String target = DoAnythingJson.asNonBlankString(args, "target");
        String config = DoAnythingJson.asNonBlankString(args, "config");
        boolean hasProject = hasRepeatedValue(args.get("project"));
        if (!"schema".equals(mode) && target == null && config == null && !hasProject) {
            return DoAnythingRenderer.renderError(
                    "do-anything", "missing_target", "Provide `target` (a YAML case file or directory), `config`, or `project` for mode '" + mode + "'.");
        }

        String allowWeaken = DoAnythingJson.asNonBlankString(args, "allowWeaken");
        boolean humanApproved = Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("humanApproved")));
        if (allowWeaken != null) {
            if (!"lint".equals(mode)) {
                return DoAnythingRenderer.renderError(
                        "do-anything", "invalid_option", "`allowWeaken` is only supported for da lint (`mode: lint` or da_lint).");
            }
            if (!humanApproved) {
                return DoAnythingRenderer.renderError(
                        "do-anything", "human_approval_required", "`allowWeaken` is forwarded only when `humanApproved` is true (explicit human approval required).");
            }
        }
        String against = DoAnythingJson.asNonBlankString(args, "against");
        if (against != null && !"lint".equals(mode)) {
            return DoAnythingRenderer.renderError(
                    "do-anything", "invalid_option", "`against` is only supported for da lint (`mode: lint` or da_lint).");
        }
        boolean allowAi = Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("allowAi")));
        if (allowAi && !"run".equals(mode)) {
            return DoAnythingRenderer.renderError(
                    "do-anything", "invalid_option", "`allowAi` is only supported for da run (`mode: run` or da_run).");
        }

        String bin = resolveBinary();
        List<String> cmd = new ArrayList<String>();
        cmd.add(bin);
        cmd.add("--output");
        cmd.add("json");
        cmd.add(mode);

        if (!"schema".equals(mode)) {
            if (target != null) {
                cmd.add(target);
            }
            appendOptionalFlag(cmd, "--config", config);
            appendVarsFlags(cmd, args.get("vars"));
            appendOptionalFlag(cmd, "--vars-file", DoAnythingJson.asNonBlankString(args, "varsFile"));
            appendRepeatedStringFlag(cmd, "--project", args.get("project"));
            appendRepeatedStringFlag(cmd, "--suite", args.get("suite"));
            appendRepeatedStringFlag(cmd, "--layer", args.get("layer"));
            appendRepeatedStringFlag(cmd, "--tag", args.get("tag"));
            appendRepeatedStringFlag(cmd, "--skip-tag", args.get("skipTag"));
            if ("lint".equals(mode)) {
                appendOptionalFlag(cmd, "--against", against);
                if (allowWeaken != null) {
                    cmd.add("--allow-weaken");
                    cmd.add(allowWeaken);
                }
            }
        }

        String recordDir = null;
        if ("run".equals(mode)) {
            Integer jobs = DoAnythingJson.asInt(args.get("jobs"));
            if (jobs != null && jobs.intValue() >= 1) {
                cmd.add("--jobs");
                cmd.add(String.valueOf(jobs.intValue()));
            }
            if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("bail")))) {
                cmd.add("--bail");
            }
            recordDir = DoAnythingJson.asNonBlankString(args, "recordDir");
            if (recordDir != null) {
                cmd.add("--record");
                cmd.add(recordDir);
            }
            if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("traceSteps")))) {
                cmd.add("--trace-steps");
            }
            if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("noBundle")))) {
                cmd.add("--no-bundle");
            }
            appendOptionalFlag(cmd, "--bundle-dir", DoAnythingJson.asNonBlankString(args, "bundleDir"));
            appendOptionalFlag(cmd, "--summary-md", DoAnythingJson.asNonBlankString(args, "summaryMd"));
            appendOptionalFlag(cmd, "--report-link", DoAnythingJson.asNonBlankString(args, "reportLink"));
            if (allowAi) {
                cmd.add("--allow-ai");
                appendOptionalFlag(cmd, "--model", DoAnythingJson.asNonBlankString(args, "model"));
            }
        }

        File workDir = resolveWorkDir(DoAnythingJson.asNonBlankString(args, "workDir"));
        int timeoutSec = clampTimeout(DoAnythingJson.asInt(args.get("timeoutSec")));
        ExecResult res = commandRunner.run(cmd, workDir, timeoutSec);
        if (res.notFound) {
            return DoAnythingRenderer.renderDoctor(false, bin, null, Collections.<String>emptyList(), res.ioError);
        }
        if (res.timedOut) {
            return DoAnythingRenderer.renderError("do-anything " + mode, "timeout", res.ioError);
        }
        if (res.ioError != null) {
            return DoAnythingRenderer.renderError("do-anything " + mode, "io_error", res.ioError);
        }
        return DoAnythingRenderer.renderRun(mode, res.exitCode, res.stdout, res.stderr, recordDir);
    }

    static String executeLint(String argumentsJson) {
        Map<String, Object> args = DoAnythingJson.parseObjectOrEmpty(argumentsJson);
        if (!args.containsKey("mode")) {
            args.put("mode", "lint");
        } else if (!"lint".equalsIgnoreCase(String.valueOf(args.get("mode")))) {
            return DoAnythingRenderer.renderError(
                    "do-anything", "invalid_mode", "da_lint only supports mode 'lint'.");
        }
        return executeRun(DoAnythingJson.stringify(args));
    }

    static String executeSession(String argumentsJson) {
        Map<String, Object> args = DoAnythingJson.parseObjectOrEmpty(argumentsJson);
        String action = DoAnythingJson.asNonBlankString(args, "action");
        if (action == null) {
            return DoAnythingRenderer.renderError(
                    "do-anything session",
                    "missing_action",
                    "Provide `action`: start, step, snapshot, replay, act, judge, extract, export, pause, resume, stop, or list.");
        }
        action = action.toLowerCase(Locale.ROOT);
        String sessionId = DoAnythingJson.asNonBlankString(args, "sessionId");

        String bin = resolveBinary();
        List<String> cmd = new ArrayList<String>();
        cmd.add(bin);
        cmd.add("--output");
        cmd.add("json");
        cmd.add("session");
        appendOptionalFlag(cmd, "--sessions-dir", DoAnythingJson.asNonBlankString(args, "sessionsDir"));

        if ("start".equals(action)) {
            cmd.add("start");
            appendOptionalFlag(cmd, "--model", DoAnythingJson.asNonBlankString(args, "model"));
            if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("previewFrames")))) {
                cmd.add("--preview-frames");
            }
        } else if ("list".equals(action)) {
            cmd.add("list");
        } else {
            if (sessionId == null) {
                return DoAnythingRenderer.renderError(
                        "do-anything session",
                        "missing_session_id",
                        "Action '" + action + "' requires `sessionId`.");
            }
            if ("step".equals(action)) {
                String step = DoAnythingJson.asNonBlankString(args, "step");
                if (step == null) {
                    return DoAnythingRenderer.renderError(
                            "do-anything session", "missing_step", "Action 'step' requires `step` (YAML or JSON step definition).");
                }
                cmd.add("step");
                cmd.add(sessionId);
                cmd.add("--step");
                cmd.add(step);
            } else if ("snapshot".equals(action)) {
                cmd.add("snapshot");
                cmd.add(sessionId);
            } else if ("replay".equals(action)) {
                String casePath = DoAnythingJson.asNonBlankString(args, "casePath");
                if (casePath == null) {
                    return DoAnythingRenderer.renderError(
                            "do-anything session", "missing_case_path", "Action 'replay' requires `casePath`.");
                }
                cmd.add("replay");
                cmd.add(sessionId);
                cmd.add(casePath);
                appendVarsFlags(cmd, args.get("vars"));
                appendOptionalFlag(cmd, "--vars-file", DoAnythingJson.asNonBlankString(args, "varsFile"));
                Integer fromStep = DoAnythingJson.asInt(args.get("fromStep"));
                if (fromStep != null && fromStep.intValue() >= 1) {
                    cmd.add("--from-step");
                    cmd.add(String.valueOf(fromStep.intValue()));
                }
                Integer untilStep = DoAnythingJson.asInt(args.get("untilStep"));
                if (untilStep != null && untilStep.intValue() >= 1) {
                    cmd.add("--until-step");
                    cmd.add(String.valueOf(untilStep.intValue()));
                }
                String onFailure = DoAnythingJson.asNonBlankString(args, "onFailure");
                if (onFailure != null) {
                    String normalized = onFailure.toLowerCase(Locale.ROOT);
                    if (!"stop".equals(normalized) && !"ai-heal".equals(normalized)) {
                        return DoAnythingRenderer.renderError(
                                "do-anything session", "invalid_on_failure", "`onFailure` must be 'stop' or 'ai-heal'.");
                    }
                    cmd.add("--on-failure");
                    cmd.add(normalized);
                }
                Integer healMax = DoAnythingJson.asInt(args.get("healMaxSteps"));
                if (healMax != null && healMax.intValue() >= 1) {
                    cmd.add("--heal-max-steps");
                    cmd.add(String.valueOf(healMax.intValue()));
                }
                if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("screenshot")))) {
                    cmd.add("--screenshot");
                }
                if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("som")))) {
                    cmd.add("--som");
                }
                appendOptionalFlag(cmd, "--model", DoAnythingJson.asNonBlankString(args, "model"));
            } else if ("act".equals(action)) {
                String goal = DoAnythingJson.asNonBlankString(args, "goal");
                if (goal == null) {
                    return DoAnythingRenderer.renderError(
                            "do-anything session", "missing_goal", "Action 'act' requires `goal`.");
                }
                cmd.add("act");
                cmd.add(sessionId);
                cmd.add("--goal");
                cmd.add(goal);
                Integer maxSteps = DoAnythingJson.asInt(args.get("maxSteps"));
                if (maxSteps != null && maxSteps.intValue() >= 1) {
                    cmd.add("--max-steps");
                    cmd.add(String.valueOf(maxSteps.intValue()));
                }
                if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("screenshot")))) {
                    cmd.add("--screenshot");
                }
                if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("som")))) {
                    cmd.add("--som");
                }
                appendOptionalFlag(cmd, "--model", DoAnythingJson.asNonBlankString(args, "model"));
            } else if ("judge".equals(action)) {
                String rubric = DoAnythingJson.asNonBlankString(args, "rubric");
                if (rubric == null) {
                    return DoAnythingRenderer.renderError(
                            "do-anything session", "missing_rubric", "Action 'judge' requires `rubric`.");
                }
                cmd.add("judge");
                cmd.add(sessionId);
                cmd.add("--rubric");
                cmd.add(rubric);
                if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("screenshot")))) {
                    cmd.add("--screenshot");
                }
                appendOptionalFlag(cmd, "--model", DoAnythingJson.asNonBlankString(args, "model"));
            } else if ("extract".equals(action)) {
                String query = DoAnythingJson.asNonBlankString(args, "query");
                if (query == null) {
                    return DoAnythingRenderer.renderError(
                            "do-anything session", "missing_query", "Action 'extract' requires `query`.");
                }
                cmd.add("extract");
                cmd.add(sessionId);
                cmd.add("--query");
                cmd.add(query);
                appendOptionalFlag(cmd, "--schema", DoAnythingJson.asNonBlankString(args, "schema"));
                appendOptionalFlag(cmd, "--save", DoAnythingJson.asNonBlankString(args, "save"));
                if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("screenshot")))) {
                    cmd.add("--screenshot");
                }
                appendOptionalFlag(cmd, "--model", DoAnythingJson.asNonBlankString(args, "model"));
            } else if ("export".equals(action)) {
                cmd.add("export");
                cmd.add(sessionId);
                appendOptionalFlag(cmd, "--name", DoAnythingJson.asNonBlankString(args, "caseName"));
                appendOptionalFlag(cmd, "--out", DoAnythingJson.asNonBlankString(args, "outPath"));
                if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("includeReads")))) {
                    cmd.add("--include-reads");
                }
            } else if ("pause".equals(action)) {
                cmd.add("pause");
                cmd.add(sessionId);
                appendOptionalFlag(cmd, "--reason", DoAnythingJson.asNonBlankString(args, "reason"));
            } else if ("resume".equals(action)) {
                cmd.add("resume");
                cmd.add(sessionId);
            } else if ("stop".equals(action)) {
                cmd.add("stop");
                cmd.add(sessionId);
            } else {
                return DoAnythingRenderer.renderError(
                        "do-anything session", "invalid_action", "Unsupported session action '" + action + "'.");
            }
        }

        File workDir = resolveWorkDir(DoAnythingJson.asNonBlankString(args, "workDir"));
        int timeoutSec = clampTimeout(DoAnythingJson.asInt(args.get("timeoutSec")));
        ExecResult res = commandRunner.run(cmd, workDir, timeoutSec);
        if (res.notFound) {
            return DoAnythingRenderer.renderDoctor(false, bin, null, Collections.<String>emptyList(), res.ioError);
        }
        if (res.timedOut) {
            return DoAnythingRenderer.renderError("do-anything session", "timeout", res.ioError);
        }
        if (res.ioError != null) {
            return DoAnythingRenderer.renderError("do-anything session", "io_error", res.ioError);
        }
        return DoAnythingRenderer.renderSession(action, res.exitCode, res.stdout, res.stderr);
    }

    static String executeReport(String argumentsJson) {
        Map<String, Object> args = DoAnythingJson.parseObjectOrEmpty(argumentsJson);
        String action = DoAnythingJson.asNonBlankString(args, "action");
        action = action == null ? "doctor" : action.toLowerCase(Locale.ROOT);
        File workDir = resolveWorkDir(DoAnythingJson.asNonBlankString(args, "workDir"));
        int timeoutSec = clampTimeout(DoAnythingJson.asInt(args.get("timeoutSec")));
        String bin = resolveBinary();

        if ("doctor".equals(action)) {
            ExecResult ver = commandRunner.run(Arrays.asList(bin, "--version"), workDir, Math.min(timeoutSec, 15));
            if (ver.notFound || ver.ioError != null || ver.exitCode != 0) {
                return DoAnythingRenderer.renderDoctor(false, bin, null, Collections.<String>emptyList(),
                        ver.ioError != null ? ver.ioError : ver.stderr);
            }
            List<String> drivers = detectDrivers(bin, workDir);
            return DoAnythingRenderer.renderDoctor(true, bin, ver.stdout, drivers, null);
        }

        if ("build".equals(action)) {
            String recordDir = DoAnythingJson.asNonBlankString(args, "recordDir");
            if (recordDir == null) {
                return DoAnythingRenderer.renderError(
                        "do-anything report", "missing_record_dir", "Action 'build' requires `recordDir`.");
            }
            List<String> cmd = new ArrayList<String>();
            cmd.add(bin);
            cmd.add("--output");
            cmd.add("json");
            cmd.add("report");
            cmd.add(recordDir);
            appendOptionalFlag(cmd, "-o", DoAnythingJson.asNonBlankString(args, "outPath"));
            if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("shareable")))) {
                cmd.add("--shareable");
            }
            ExecResult res = commandRunner.run(cmd, workDir, timeoutSec);
            if (res.notFound) {
                return DoAnythingRenderer.renderDoctor(false, bin, null, Collections.<String>emptyList(), res.ioError);
            }
            if (res.timedOut) {
                return DoAnythingRenderer.renderError("do-anything report", "timeout", res.ioError);
            }
            if (res.ioError != null) {
                return DoAnythingRenderer.renderError("do-anything report", "io_error", res.ioError);
            }
            return DoAnythingRenderer.renderReport(res.exitCode, res.stdout, res.stderr);
        }

        if ("compare".equals(action)) {
            String baselineDir = DoAnythingJson.asNonBlankString(args, "baselineDir");
            String recordDir = DoAnythingJson.asNonBlankString(args, "recordDir");
            if (baselineDir == null || recordDir == null) {
                return DoAnythingRenderer.renderError(
                        "do-anything compare",
                        "missing_directories",
                        "Action 'compare' requires both `baselineDir` and `recordDir`.");
            }
            List<String> cmd = Arrays.asList(bin, "--output", "json", "compare", baselineDir, recordDir);
            ExecResult res = commandRunner.run(cmd, workDir, timeoutSec);
            if (res.notFound) {
                return DoAnythingRenderer.renderDoctor(false, bin, null, Collections.<String>emptyList(), res.ioError);
            }
            if (res.timedOut) {
                return DoAnythingRenderer.renderError("do-anything compare", "timeout", res.ioError);
            }
            if (res.ioError != null) {
                return DoAnythingRenderer.renderError("do-anything compare", "io_error", res.ioError);
            }
            return DoAnythingRenderer.renderCompare(res.exitCode, res.stdout, res.stderr);
        }

        return DoAnythingRenderer.renderError(
                "do-anything report", "invalid_action", "Unsupported action '" + action + "'; expected doctor, build, or compare.");
    }

    static String executeCommand(String rawArgs) {
        List<String> tokens = tokenizeCommand(rawArgs);
        if (tokens.isEmpty()) {
            return DoAnythingRenderer.renderHelp();
        }
        String sub = tokens.get(0).toLowerCase(Locale.ROOT);
        if ("help".equals(sub) || "-h".equals(sub) || "--help".equals(sub)) {
            return DoAnythingRenderer.renderHelp();
        }
        if ("doctor".equals(sub)) {
            return executeReport("{\"action\":\"doctor\"}");
        }
        if ("schema".equals(sub)) {
            return executeRun("{\"mode\":\"schema\"}");
        }
        if ("template".equals(sub) || "templates".equals(sub)) {
            return DoAnythingTemplates.executeTemplateCommand(tokens);
        }
        if ("record".equals(sub)) {
            return executeRecordCommand(tokens);
        }
        if ("run".equals(sub) || "lint".equals(sub)) {
            if (tokens.size() < 2) {
                return DoAnythingRenderer.renderError(
                        "do-anything", "missing_target", "Usage: /da " + sub + " <case.yaml|dir> [--var k=v] [--record dir]");
            }
            Map<String, Object> payload = new java.util.LinkedHashMap<String, Object>();
            payload.put("mode", sub);
            payload.put("target", tokens.get(1));
            List<String> vars = new ArrayList<String>();
            List<String> tags = new ArrayList<String>();
            for (int i = 2; i < tokens.size(); i++) {
                String tok = tokens.get(i);
                if ("--var".equals(tok) && i + 1 < tokens.size()) {
                    vars.add(tokens.get(++i));
                } else if ("--vars-file".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("varsFile", tokens.get(++i));
                } else if ("--record".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("recordDir", tokens.get(++i));
                } else if ("--tag".equals(tok) && i + 1 < tokens.size()) {
                    tags.add(tokens.get(++i));
                } else if ("--jobs".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("jobs", tokens.get(++i));
                } else if ("--no-bundle".equals(tok)) {
                    payload.put("noBundle", Boolean.TRUE);
                } else if ("--trace-steps".equals(tok)) {
                    payload.put("traceSteps", Boolean.TRUE);
                }
            }
            if (!vars.isEmpty()) {
                payload.put("vars", vars);
            }
            if (!tags.isEmpty()) {
                payload.put("tag", tags);
            }
            return executeRun(DoAnythingJson.stringify(payload));
        }
        if ("report".equals(sub)) {
            if (tokens.size() < 2) {
                return DoAnythingRenderer.renderError(
                        "do-anything report", "missing_record_dir", "Usage: /da report <recordDir> [-o out.html] [--shareable]");
            }
            Map<String, Object> payload = new java.util.LinkedHashMap<String, Object>();
            payload.put("action", "build");
            payload.put("recordDir", tokens.get(1));
            for (int i = 2; i < tokens.size(); i++) {
                String tok = tokens.get(i);
                if (("-o".equals(tok) || "--out".equals(tok)) && i + 1 < tokens.size()) {
                    payload.put("outPath", tokens.get(++i));
                } else if ("--shareable".equals(tok)) {
                    payload.put("shareable", Boolean.TRUE);
                }
            }
            return executeReport(DoAnythingJson.stringify(payload));
        }
        if ("compare".equals(sub)) {
            if (tokens.size() < 3) {
                return DoAnythingRenderer.renderError(
                        "do-anything compare", "missing_directories", "Usage: /da compare <baselineDir> <currentDir>");
            }
            Map<String, Object> payload = new java.util.LinkedHashMap<String, Object>();
            payload.put("action", "compare");
            payload.put("baselineDir", tokens.get(1));
            payload.put("recordDir", tokens.get(2));
            return executeReport(DoAnythingJson.stringify(payload));
        }
        if ("session".equals(sub)) {
            if (tokens.size() < 2) {
                return DoAnythingRenderer.renderError(
                        "do-anything session", "missing_action", "Usage: /da session <list|start|stop|replay|export> ...");
            }
            String action = tokens.get(1).toLowerCase(Locale.ROOT);
            Map<String, Object> payload = new java.util.LinkedHashMap<String, Object>();
            payload.put("action", action);
            if ("start".equals(action) || "list".equals(action)) {
                for (int i = 2; i < tokens.size(); i++) {
                    if ("--model".equals(tokens.get(i)) && i + 1 < tokens.size()) {
                        payload.put("model", tokens.get(++i));
                    } else if ("--sessions-dir".equals(tokens.get(i)) && i + 1 < tokens.size()) {
                        payload.put("sessionsDir", tokens.get(++i));
                    }
                }
                return executeSession(DoAnythingJson.stringify(payload));
            }
            if (tokens.size() >= 3) {
                payload.put("sessionId", tokens.get(2));
            }
            if ("replay".equals(action) && tokens.size() >= 4) {
                payload.put("casePath", tokens.get(3));
                List<String> vars = new ArrayList<String>();
                for (int i = 4; i < tokens.size(); i++) {
                    String tok = tokens.get(i);
                    if ("--var".equals(tok) && i + 1 < tokens.size()) {
                        vars.add(tokens.get(++i));
                    } else if ("--on-failure".equals(tok) && i + 1 < tokens.size()) {
                        payload.put("onFailure", tokens.get(++i));
                    } else if ("--from-step".equals(tok) && i + 1 < tokens.size()) {
                        payload.put("fromStep", tokens.get(++i));
                    } else if ("--until-step".equals(tok) && i + 1 < tokens.size()) {
                        payload.put("untilStep", tokens.get(++i));
                    } else if ("--model".equals(tok) && i + 1 < tokens.size()) {
                        payload.put("model", tokens.get(++i));
                    }
                }
                if (!vars.isEmpty()) {
                    payload.put("vars", vars);
                }
            } else if ("export".equals(action)) {
                for (int i = 3; i < tokens.size(); i++) {
                    String tok = tokens.get(i);
                    if (("-o".equals(tok) || "--out".equals(tok)) && i + 1 < tokens.size()) {
                        payload.put("outPath", tokens.get(++i));
                    } else if ("--name".equals(tok) && i + 1 < tokens.size()) {
                        payload.put("caseName", tokens.get(++i));
                    }
                }
            }
            return executeSession(DoAnythingJson.stringify(payload));
        }
        return DoAnythingRenderer.renderError(
                "do-anything", "unknown_subcommand", "Unknown subcommand '" + sub + "'. Run `/da help` for usage.");
    }

    private static String executeRecordCommand(List<String> tokens) {
        if (tokens.size() < 2) {
            return DoAnythingRenderer.renderError(
                    "do-anything record",
                    "missing_source",
                    "Usage: /da record --url <URL> | --from-events <file.jsonl> | --desktop-title <text> [-o out.yaml] [--name \"...\"]");
        }
        String bin = resolveBinary();
        List<String> cmd = new ArrayList<String>();
        cmd.add(bin);
        cmd.add("--output");
        cmd.add("json");
        cmd.add("record");
        for (int i = 1; i < tokens.size(); i++) {
            cmd.add(tokens.get(i));
        }
        ExecResult res = commandRunner.run(cmd, null, DEFAULT_TIMEOUT_SEC);
        if (res.notFound) {
            return DoAnythingRenderer.renderDoctor(false, bin, null, Collections.<String>emptyList(), res.ioError);
        }
        if (res.timedOut) {
            return DoAnythingRenderer.renderError("do-anything record", "timeout", res.ioError);
        }
        if (res.ioError != null) {
            return DoAnythingRenderer.renderError("do-anything record", "io_error", res.ioError);
        }
        return DoAnythingRenderer.renderRecord(res.exitCode, res.stdout, res.stderr);
    }

    private static List<String> detectDrivers(String bin, File workDir) {
        ExecResult schema = commandRunner.run(Arrays.asList(bin, "--output", "json", "schema"), workDir, 15);
        if (schema.exitCode != 0 || schema.notFound || schema.ioError != null) {
            return Collections.emptyList();
        }
        Map<String, Object> parsed = DoAnythingJson.tryParseObject(schema.stdout);
        if (parsed == null) {
            return Collections.emptyList();
        }
        Map<String, Object> defs = DoAnythingJson.asMap(parsed.get("$defs"));
        Set<String> drivers = new LinkedHashSet<String>();
        for (String key : defs.keySet()) {
            int dot = key.indexOf('.');
            if (dot > 0) {
                drivers.add(key.substring(0, dot));
            }
        }
        return new ArrayList<String>(drivers);
    }

    private static void appendVarsFlags(List<String> cmd, Object rawVars) {
        if (rawVars instanceof Map) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) rawVars).entrySet()) {
                String key = entry.getKey() == null ? "" : String.valueOf(entry.getKey()).trim();
                if (!key.isEmpty()) {
                    String value = entry.getValue() == null ? "" : String.valueOf(entry.getValue());
                    cmd.add("--var");
                    cmd.add(key + "=" + value);
                }
            }
        } else if (rawVars instanceof List) {
            for (Object item : (List<?>) rawVars) {
                String pair = DoAnythingJson.asString(item);
                if (pair != null && pair.contains("=")) {
                    cmd.add("--var");
                    cmd.add(pair);
                }
            }
        }
    }

    private static void appendRepeatedStringFlag(List<String> cmd, String flag, Object raw) {
        if (raw instanceof String) {
            String value = ((String) raw).trim();
            if (!value.isEmpty()) {
                cmd.add(flag);
                cmd.add(value);
            }
        } else if (raw instanceof List) {
            for (Object item : (List<?>) raw) {
                String value = DoAnythingJson.asString(item);
                if (value != null && !value.trim().isEmpty()) {
                    cmd.add(flag);
                    cmd.add(value.trim());
                }
            }
        }
    }

    private static boolean hasRepeatedValue(Object raw) {
        if (raw instanceof String) {
            return !((String) raw).trim().isEmpty();
        }
        if (raw instanceof List) {
            for (Object item : (List<?>) raw) {
                String value = DoAnythingJson.asString(item);
                if (value != null && !value.trim().isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void appendOptionalFlag(List<String> cmd, String flag, String value) {
        if (value != null && !value.trim().isEmpty()) {
            cmd.add(flag);
            cmd.add(value.trim());
        }
    }

    private static File resolveWorkDir(String rawWorkDir) {
        if (rawWorkDir == null || rawWorkDir.trim().isEmpty()) {
            return null;
        }
        return new File(rawWorkDir.trim());
    }

    private static int clampTimeout(Integer raw) {
        if (raw == null) {
            return DEFAULT_TIMEOUT_SEC;
        }
        return Math.max(MIN_TIMEOUT_SEC, Math.min(MAX_TIMEOUT_SEC, raw.intValue()));
    }

    static List<String> tokenizeCommand(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<String> tokens = new ArrayList<String>();
        StringBuilder current = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else if (c == '\\' && quote == '"' && i + 1 < raw.length()) {
                    char next = raw.charAt(i + 1);
                    if (next == '"' || next == '\\') {
                        current.append(next);
                        i++;
                    } else {
                        current.append(c);
                    }
                } else {
                    current.append(c);
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (Character.isWhitespace(c)) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (current.length() > 0) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    private static final class ProcessCommandRunner implements CommandRunner {
        @Override
        public ExecResult run(List<String> command, File workDir, int timeoutSec) {
            ProcessBuilder pb = new ProcessBuilder(command);
            if (workDir != null) {
                pb.directory(workDir);
            }
            Process process;
            try {
                process = pb.start();
            } catch (IOException ex) {
                String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                String lower = msg.toLowerCase(Locale.ROOT);
                if (lower.contains("no such file") || lower.contains("cannot find the file")
                        || lower.contains("error=2") || lower.contains("not found")) {
                    return ExecResult.notFound(msg);
                }
                return new ExecResult(4, "", "", false, false, "Failed to start `da`: " + msg);
            }

            StreamCollector stdout = new StreamCollector(process.getInputStream());
            StreamCollector stderr = new StreamCollector(process.getErrorStream());
            Thread outThread = new Thread(stdout, "da-stdout-drain");
            Thread errThread = new Thread(stderr, "da-stderr-drain");
            outThread.setDaemon(true);
            errThread.setDaemon(true);
            outThread.start();
            errThread.start();

            boolean finished;
            try {
                finished = process.waitFor(timeoutSec, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
                return new ExecResult(5, stdout.text(), stderr.text(), false, true, "Interrupted while waiting for `da`");
            }

            if (!finished) {
                process.destroyForcibly();
                joinQuietly(outThread, 1000L);
                joinQuietly(errThread, 1000L);
                return ExecResult.timedOut(timeoutSec, stdout.text(), stderr.text());
            }

            joinQuietly(outThread, 2000L);
            joinQuietly(errThread, 2000L);
            return ExecResult.ok(process.exitValue(), stdout.text(), stderr.text());
        }

        private static void joinQuietly(Thread thread, long millis) {
            try {
                thread.join(millis);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static final class StreamCollector implements Runnable {
        private final InputStream in;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        StreamCollector(InputStream in) {
            this.in = in;
        }

        @Override
        public void run() {
            byte[] chunk = new byte[4096];
            int total = 0;
            try {
                int n;
                while ((n = in.read(chunk)) != -1) {
                    if (total < MAX_STREAM_BYTES) {
                        int keep = Math.min(n, MAX_STREAM_BYTES - total);
                        buffer.write(chunk, 0, keep);
                        total += keep;
                    }
                }
            } catch (IOException ignored) {
                // Process closed pipe.
            } finally {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // Ignore close error.
                }
            }
        }

        String text() {
            return new String(buffer.toByteArray(), UTF8);
        }
    }
}
