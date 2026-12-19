package io.github.lnyocly.ai4j.plugin.doanything;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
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

    /**
     * Internal signal that a caller-controlled value could be parsed by {@code da}
     * as a flag (starts with {@code -}). Tool boundaries catch it and render
     * {@code invalid_option} without spawning any process.
     */
    private static final class ArgvInjectionException extends RuntimeException {
        final String field;

        ArgvInjectionException(String field) {
            super(field);
            this.field = field;
        }
    }

    /**
     * Returns the trimmed value, or {@code null} when blank. Rejects any value
     * that starts with {@code -}: {@code da} (clap) would parse it as a flag
     * instead of a value, so e.g. {@code target: "--allow-weaken=x"} or
     * {@code config: "--plugin=x"} could inject options. Every caller-controlled
     * argv value passes through this check before any spawn.
     */
    private static String safeValue(String field, String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.startsWith("-")) {
            throw new ArgvInjectionException(field);
        }
        return trimmed;
    }

    private static String renderArgvRejected(String scope, ArgvInjectionException ex) {
        return DoAnythingRenderer.renderError(scope, "invalid_option",
                "`" + ex.field + "` must not begin with '-': da would parse it as a command-line flag instead of a value. "
                        + "Pass a path or value that starts with a letter, digit, '.', '/', or a drive letter.");
    }

    private static void addOption(List<String> options, String flag, String field, String raw) {
        String safe = safeValue(field, raw);
        if (safe != null) {
            options.add(flag);
            options.add(safe);
        }
    }

    private static void addRepeatedOption(List<String> options, String flag, String field, Object raw) {
        if (raw instanceof String) {
            addOption(options, flag, field, (String) raw);
        } else if (raw instanceof List) {
            for (Object item : (List<?>) raw) {
                addOption(options, flag, field, DoAnythingJson.asString(item));
            }
        }
    }

    static String executeRun(String argumentsJson) {
        Map<String, Object> args = DoAnythingJson.parseObjectOrEmpty(argumentsJson);
        try {
            return redactOutput(executeRunInternal(args), args);
        } catch (ArgvInjectionException ex) {
            return renderArgvRejected("do-anything", ex);
        }
    }

    private static String executeRunInternal(Map<String, Object> args) {
        String mode = DoAnythingJson.asNonBlankString(args, "mode");
        mode = mode == null ? "run" : mode.toLowerCase(Locale.ROOT);
        if (!"run".equals(mode) && !"lint".equals(mode) && !"schema".equals(mode)) {
            return DoAnythingRenderer.renderError(
                    "do-anything", "invalid_mode", "Unsupported mode '" + mode + "'; expected run, lint, or schema.");
        }

        String target = DoAnythingJson.asNonBlankString(args, "target");
        String config = DoAnythingJson.asNonBlankString(args, "config");
        String allowWeaken = DoAnythingJson.asNonBlankString(args, "allowWeaken");
        if (allowWeaken != null) {
            if (!"lint".equals(mode)) {
                return DoAnythingRenderer.renderError(
                        "do-anything", "invalid_option", "`allowWeaken` is only supported for da lint (`mode: lint` or da_lint).");
            }
            return DoAnythingRenderer.renderError(
                    "do-anything lint",
                    "human_approval_required",
                    "`allowWeaken` is refused in AI4J tools: a model- or caller-supplied approval flag cannot prove human approval. "
                            + "After explicit human confirmation, run `da --output json lint <paths> --against <baseline> --allow-weaken \"<reason>\"` directly in a terminal.");
        }
        boolean hasProject = hasRepeatedValue(args.get("project"));
        if (!"schema".equals(mode) && target == null && config == null && !hasProject) {
            return DoAnythingRenderer.renderError(
                    "do-anything", "missing_target", "Provide `target` (a YAML case file or directory), `config`, or `project` for mode '" + mode + "'.");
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
        List<String> positionals = new ArrayList<String>();

        if (!"schema".equals(mode)) {
            // F1 (review): every caller-controlled value is rejected when it begins with '-', and
            // positionals are only ever emitted after the `--` separator (supported by da 0.3.14/0.3.15),
            // so a target such as `--allow-weaken=x` or `--plugin=x` can never become a da flag.
            if (target != null) {
                positionals.add(safeValue("target", target));
            }
            addOption(cmd, "--config", "config", config);
            appendVarsFlags(cmd, args.get("vars"));
            addOption(cmd, "--vars-file", "varsFile", DoAnythingJson.asNonBlankString(args, "varsFile"));
            addRepeatedOption(cmd, "--project", "project", args.get("project"));
            addRepeatedOption(cmd, "--suite", "suite", args.get("suite"));
            addRepeatedOption(cmd, "--layer", "layer", args.get("layer"));
            addRepeatedOption(cmd, "--tag", "tag", args.get("tag"));
            addRepeatedOption(cmd, "--skip-tag", "skipTag", args.get("skipTag"));
            if ("lint".equals(mode)) {
                addOption(cmd, "--against", "against", against);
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
                recordDir = safeValue("recordDir", recordDir);
                cmd.add("--record");
                cmd.add(recordDir);
            }
            if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("traceSteps")))) {
                cmd.add("--trace-steps");
            }
            if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("noBundle")))) {
                cmd.add("--no-bundle");
            }
            addOption(cmd, "--bundle-dir", "bundleDir", DoAnythingJson.asNonBlankString(args, "bundleDir"));
            addOption(cmd, "--summary-md", "summaryMd", DoAnythingJson.asNonBlankString(args, "summaryMd"));
            addOption(cmd, "--report-link", "reportLink", DoAnythingJson.asNonBlankString(args, "reportLink"));
            if (allowAi) {
                cmd.add("--allow-ai");
                addOption(cmd, "--model", "model", DoAnythingJson.asNonBlankString(args, "model"));
            }
        }
        if (!positionals.isEmpty()) {
            cmd.add("--");
            cmd.addAll(positionals);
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
        boolean hasFilters = hasRepeatedValue(args.get("project"))
                || hasRepeatedValue(args.get("suite"))
                || hasRepeatedValue(args.get("layer"))
                || hasRepeatedValue(args.get("tag"))
                || hasRepeatedValue(args.get("skipTag"));
        String summaryMd = DoAnythingJson.asNonBlankString(args, "summaryMd");
        File recordDirFile = recordDir == null ? null : resolvePath(recordDir, workDir);
        return DoAnythingRenderer.renderRun(mode, res.exitCode, res.stdout, res.stderr, recordDir,
                allowAi, hasFilters, recordDirFile, summaryMd);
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
        try {
            return redactOutput(executeSessionInternal(args), args);
        } catch (ArgvInjectionException ex) {
            return renderArgvRejected("do-anything session", ex);
        }
    }

    private static String executeSessionInternal(Map<String, Object> args) {
        String action = DoAnythingJson.asNonBlankString(args, "action");
        if (action == null) {
            return DoAnythingRenderer.renderError(
                    "do-anything session",
                    "missing_action",
                    "Provide `action`: start, step, snapshot, replay, act, judge, extract, export, pause, resume, stop, or list.");
        }
        action = action.toLowerCase(Locale.ROOT);
        String sessionId = DoAnythingJson.asNonBlankString(args, "sessionId");
        if (sessionId != null) {
            sessionId = safeValue("sessionId", sessionId);
        }

        String bin = resolveBinary();
        List<String> cmd = new ArrayList<String>();
        cmd.add(bin);
        cmd.add("--output");
        cmd.add("json");
        cmd.add("session");
        addOption(cmd, "--sessions-dir", "sessionsDir", DoAnythingJson.asNonBlankString(args, "sessionsDir"));
        // Options are emitted before the `--` separator; session ids and case paths are positionals after it.
        List<String> positionals = new ArrayList<String>();

        if ("start".equals(action)) {
            cmd.add("start");
            addOption(cmd, "--model", "model", DoAnythingJson.asNonBlankString(args, "model"));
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
                String step = safeValue("step", DoAnythingJson.asNonBlankString(args, "step"));
                if (step == null) {
                    return DoAnythingRenderer.renderError(
                            "do-anything session", "missing_step", "Action 'step' requires `step` (YAML or JSON step definition).");
                }
                cmd.add("step");
                cmd.add("--step");
                cmd.add(step);
                positionals.add(sessionId);
            } else if ("snapshot".equals(action)) {
                cmd.add("snapshot");
                positionals.add(sessionId);
            } else if ("replay".equals(action)) {
                String casePath = safeValue("casePath", DoAnythingJson.asNonBlankString(args, "casePath"));
                if (casePath == null) {
                    return DoAnythingRenderer.renderError(
                            "do-anything session", "missing_case_path", "Action 'replay' requires `casePath`.");
                }
                cmd.add("replay");
                positionals.add(sessionId);
                positionals.add(casePath);
                appendVarsFlags(cmd, args.get("vars"));
                addOption(cmd, "--vars-file", "varsFile", DoAnythingJson.asNonBlankString(args, "varsFile"));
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
                addOption(cmd, "--model", "model", DoAnythingJson.asNonBlankString(args, "model"));
            } else if ("act".equals(action)) {
                String goal = safeValue("goal", DoAnythingJson.asNonBlankString(args, "goal"));
                if (goal == null) {
                    return DoAnythingRenderer.renderError(
                            "do-anything session", "missing_goal", "Action 'act' requires `goal`.");
                }
                cmd.add("act");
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
                addOption(cmd, "--model", "model", DoAnythingJson.asNonBlankString(args, "model"));
                positionals.add(sessionId);
            } else if ("judge".equals(action)) {
                String rubric = safeValue("rubric", DoAnythingJson.asNonBlankString(args, "rubric"));
                if (rubric == null) {
                    return DoAnythingRenderer.renderError(
                            "do-anything session", "missing_rubric", "Action 'judge' requires `rubric`.");
                }
                cmd.add("judge");
                cmd.add("--rubric");
                cmd.add(rubric);
                if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("screenshot")))) {
                    cmd.add("--screenshot");
                }
                addOption(cmd, "--model", "model", DoAnythingJson.asNonBlankString(args, "model"));
                positionals.add(sessionId);
            } else if ("extract".equals(action)) {
                String query = safeValue("query", DoAnythingJson.asNonBlankString(args, "query"));
                if (query == null) {
                    return DoAnythingRenderer.renderError(
                            "do-anything session", "missing_query", "Action 'extract' requires `query`.");
                }
                cmd.add("extract");
                cmd.add("--query");
                cmd.add(query);
                addOption(cmd, "--schema", "schema", DoAnythingJson.asNonBlankString(args, "schema"));
                addOption(cmd, "--save", "save", DoAnythingJson.asNonBlankString(args, "save"));
                if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("screenshot")))) {
                    cmd.add("--screenshot");
                }
                addOption(cmd, "--model", "model", DoAnythingJson.asNonBlankString(args, "model"));
                positionals.add(sessionId);
            } else if ("export".equals(action)) {
                cmd.add("export");
                addOption(cmd, "--name", "caseName", DoAnythingJson.asNonBlankString(args, "caseName"));
                addOption(cmd, "--out", "outPath", DoAnythingJson.asNonBlankString(args, "outPath"));
                if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("includeReads")))) {
                    cmd.add("--include-reads");
                }
                positionals.add(sessionId);
            } else if ("pause".equals(action)) {
                cmd.add("pause");
                addOption(cmd, "--reason", "reason", DoAnythingJson.asNonBlankString(args, "reason"));
                positionals.add(sessionId);
            } else if ("resume".equals(action)) {
                cmd.add("resume");
                positionals.add(sessionId);
            } else if ("stop".equals(action)) {
                cmd.add("stop");
                positionals.add(sessionId);
            } else {
                return DoAnythingRenderer.renderError(
                        "do-anything session", "invalid_action", "Unsupported session action '" + action + "'.");
            }
        }
        if (!positionals.isEmpty()) {
            cmd.add("--");
            cmd.addAll(positionals);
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
        return DoAnythingRenderer.renderSession(action, res.exitCode, res.stdout, res.stderr,
                DoAnythingJson.asNonBlankString(args, "sessionsDir"));
    }

    static String executeReport(String argumentsJson) {
        Map<String, Object> args = DoAnythingJson.parseObjectOrEmpty(argumentsJson);
        try {
            return redactOutput(executeReportInternal(args), args);
        } catch (ArgvInjectionException ex) {
            return renderArgvRejected("do-anything report", ex);
        }
    }

    private static String executeReportInternal(Map<String, Object> args) {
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
            String recordDir = safeValue("recordDir", DoAnythingJson.asNonBlankString(args, "recordDir"));
            if (recordDir == null) {
                return DoAnythingRenderer.renderError(
                        "do-anything report", "missing_record_dir", "Action 'build' requires `recordDir`.");
            }
            List<String> cmd = new ArrayList<String>();
            cmd.add(bin);
            cmd.add("--output");
            cmd.add("json");
            cmd.add("report");
            addOption(cmd, "-o", "outPath", DoAnythingJson.asNonBlankString(args, "outPath"));
            if (Boolean.TRUE.equals(DoAnythingJson.asBoolean(args.get("shareable")))) {
                cmd.add("--shareable");
            }
            addOption(cmd, "--summary-md", "summaryMd", DoAnythingJson.asNonBlankString(args, "summaryMd"));
            addOption(cmd, "--report-link", "reportLink", DoAnythingJson.asNonBlankString(args, "reportLink"));
            cmd.add("--");
            cmd.add(recordDir);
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
            return DoAnythingRenderer.renderReport(res.exitCode, res.stdout, res.stderr,
                    DoAnythingJson.asNonBlankString(args, "summaryMd"));
        }

        if ("compare".equals(action)) {
            String baselineDir = safeValue("baselineDir", DoAnythingJson.asNonBlankString(args, "baselineDir"));
            String recordDir = safeValue("recordDir", DoAnythingJson.asNonBlankString(args, "recordDir"));
            if (baselineDir == null || recordDir == null) {
                return DoAnythingRenderer.renderError(
                        "do-anything compare",
                        "missing_directories",
                        "Action 'compare' requires both `baselineDir` and `recordDir`.");
            }
            List<String> cmd = Arrays.asList(bin, "--output", "json", "compare", "--", baselineDir, recordDir);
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
                        "do-anything", "missing_target", "Usage: /da " + sub + " <case.yaml|dir|--config da.yaml> [--var k=v] [--record dir]");
            }
            Map<String, Object> payload = new java.util.LinkedHashMap<String, Object>();
            payload.put("mode", sub);
            List<String> vars = new ArrayList<String>();
            List<String> tags = new ArrayList<String>();
            List<String> projects = new ArrayList<String>();
            List<String> suites = new ArrayList<String>();
            List<String> layers = new ArrayList<String>();
            List<String> skipTags = new ArrayList<String>();
            List<String> positional = new ArrayList<String>();
            for (int i = 1; i < tokens.size(); i++) {
                String tok = tokens.get(i);
                if (tok.startsWith("-")) {
                    break;
                }
                positional.add(tok);
            }
            if (!positional.isEmpty()) {
                payload.put("target", positional.get(0));
            }
            String unknownOption = null;
            for (int i = 1 + positional.size(); i < tokens.size(); i++) {
                String tok = tokens.get(i);
                if ("--allow-weaken".equals(tok)) {
                    payload.put("allowWeaken", i + 1 < tokens.size() ? tokens.get(++i) : "requested");
                } else if (tok.startsWith("--allow-weaken=")) {
                    payload.put("allowWeaken", tok.substring("--allow-weaken=".length()));
                } else if ("--var".equals(tok) && i + 1 < tokens.size()) {
                    vars.add(tokens.get(++i));
                } else if ("--vars-file".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("varsFile", tokens.get(++i));
                } else if ("--config".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("config", tokens.get(++i));
                } else if ("--record".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("recordDir", tokens.get(++i));
                } else if ("--project".equals(tok) && i + 1 < tokens.size()) {
                    projects.add(tokens.get(++i));
                } else if ("--suite".equals(tok) && i + 1 < tokens.size()) {
                    suites.add(tokens.get(++i));
                } else if ("--layer".equals(tok) && i + 1 < tokens.size()) {
                    layers.add(tokens.get(++i));
                } else if ("--tag".equals(tok) && i + 1 < tokens.size()) {
                    tags.add(tokens.get(++i));
                } else if ("--skip-tag".equals(tok) && i + 1 < tokens.size()) {
                    skipTags.add(tokens.get(++i));
                } else if ("--jobs".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("jobs", tokens.get(++i));
                } else if ("--bail".equals(tok)) {
                    payload.put("bail", Boolean.TRUE);
                } else if ("--summary-md".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("summaryMd", tokens.get(++i));
                } else if ("--report-link".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("reportLink", tokens.get(++i));
                } else if ("--allow-ai".equals(tok)) {
                    payload.put("allowAi", Boolean.TRUE);
                } else if ("--model".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("model", tokens.get(++i));
                } else if ("--against".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("against", tokens.get(++i));
                } else if ("--no-bundle".equals(tok)) {
                    payload.put("noBundle", Boolean.TRUE);
                } else if ("--trace-steps".equals(tok)) {
                    payload.put("traceSteps", Boolean.TRUE);
                } else if ("--bundle-dir".equals(tok) && i + 1 < tokens.size()) {
                    payload.put("bundleDir", tokens.get(++i));
                } else if (unknownOption == null) {
                    // F1 (review): never drop or forward unrecognized options (e.g. --plugin=..., --trust-config-plugins).
                    unknownOption = tok;
                }
            }
            if (unknownOption != null && !payload.containsKey("allowWeaken")) {
                return DoAnythingRenderer.renderError("do-anything", "invalid_option",
                        "Unsupported option `" + unknownOption + "` in `/da " + sub + "`.");
            }
            if (!vars.isEmpty()) {
                payload.put("vars", vars);
            }
            if (!projects.isEmpty()) {
                payload.put("project", projects.size() == 1 ? projects.get(0) : projects);
            }
            if (!suites.isEmpty()) {
                payload.put("suite", suites.size() == 1 ? suites.get(0) : suites);
            }
            if (!layers.isEmpty()) {
                payload.put("layer", layers.size() == 1 ? layers.get(0) : layers);
            }
            if (!tags.isEmpty()) {
                payload.put("tag", tags);
            }
            if (!skipTags.isEmpty()) {
                payload.put("skipTag", skipTags);
            }
            return "lint".equals(sub) ? executeLint(DoAnythingJson.stringify(payload)) : executeRun(DoAnythingJson.stringify(payload));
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
        // F1 (review): the slash command used to forward every token verbatim, so `--plugin=<exe>`
        // or `--trust-config-plugins` could be injected. Only a fixed allowlist of `da record`
        // options is accepted; `--plugin` and anything else is refused before any spawn.
        boolean hasSource = false;
        for (int i = 1; i < tokens.size(); i++) {
            String tok = tokens.get(i);
            // `--flag=value` inline form is accepted for the same allowlisted value options.
            String inlineValue = null;
            int eq = tok.indexOf('=');
            if (tok.startsWith("--") && eq > 0) {
                inlineValue = tok.substring(eq + 1);
                tok = tok.substring(0, eq);
            }
            boolean valueFlag = "--url".equals(tok) || "--from-events".equals(tok) || "--desktop-title".equals(tok)
                    || "--desktop-process".equals(tok) || "--desktop".equals(tok) || "--context".equals(tok)
                    || "--capture-network".equals(tok) || "--connect".equals(tok) || "--profile".equals(tok)
                    || "-o".equals(tok) || "--out".equals(tok) || "--name".equals(tok)
                    || "--max-events".equals(tok) || "--timeout-ms".equals(tok);
            boolean boolFlag = "--headless".equals(tok) || "--keep-open".equals(tok) || "--desktop-live".equals(tok);
            if (valueFlag && inlineValue != null) {
                String value;
                try {
                    value = safeValue(tok.replaceFirst("^-+", ""), inlineValue);
                } catch (ArgvInjectionException ex) {
                    return renderArgvRejected("do-anything record", ex);
                }
                if (value == null) {
                    return DoAnythingRenderer.renderError("do-anything record", "invalid_option",
                            "Option `" + tok + "` requires a non-empty value.");
                }
                if (isRecordSourceFlag(tok)) {
                    hasSource = true;
                }
                cmd.add(tok);
                cmd.add(value);
            } else if (valueFlag) {
                if (i + 1 >= tokens.size()) {
                    return DoAnythingRenderer.renderError("do-anything record", "invalid_option",
                            "Option `" + tok + "` requires a value.");
                }
                String value;
                try {
                    value = safeValue(tok.replaceFirst("^-+", ""), tokens.get(++i));
                } catch (ArgvInjectionException ex) {
                    return renderArgvRejected("do-anything record", ex);
                }
                if (value == null) {
                    // Blank values must never reach argv (a null element makes ProcessBuilder throw).
                    return DoAnythingRenderer.renderError("do-anything record", "invalid_option",
                            "Option `" + tok + "` requires a non-empty value.");
                }
                if (isRecordSourceFlag(tok)) {
                    hasSource = true;
                }
                cmd.add(tok);
                cmd.add(value);
            } else if (boolFlag && inlineValue == null) {
                if ("--desktop-live".equals(tok)) {
                    // da 0.3.15 accepts `record --desktop-live` as a recording source on its own.
                    hasSource = true;
                }
                cmd.add(tok);
            } else {
                return DoAnythingRenderer.renderError("do-anything record", "invalid_option",
                        "Unsupported option `" + tok + "` in `/da record`.");
            }
        }
        if (!hasSource) {
            return DoAnythingRenderer.renderError("do-anything record", "missing_source",
                    "Usage: /da record --url <URL> | --from-events <file.jsonl> | --desktop-title <text> [-o out.yaml] [--name \"...\"]");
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
        return redactOutput(DoAnythingRenderer.renderRecord(res.exitCode, res.stdout, res.stderr),
                new LinkedHashMap<String, Object>());
    }

    private static boolean isRecordSourceFlag(String tok) {
        return "--url".equals(tok) || "--from-events".equals(tok) || "--desktop-title".equals(tok)
                || "--desktop-process".equals(tok) || "--desktop".equals(tok) || "--context".equals(tok)
                || "--connect".equals(tok) || "--profile".equals(tok);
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
                    if (key.startsWith("-")) {
                        throw new ArgvInjectionException("vars");
                    }
                    String value = entry.getValue() == null ? "" : String.valueOf(entry.getValue());
                    cmd.add("--var");
                    cmd.add(key + "=" + value);
                }
            }
        } else if (rawVars instanceof List) {
            for (Object item : (List<?>) rawVars) {
                String pair = DoAnythingJson.asString(item);
                if (pair != null && pair.contains("=")) {
                    if (pair.trim().startsWith("-")) {
                        throw new ArgvInjectionException("vars");
                    }
                    cmd.add("--var");
                    cmd.add(pair);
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

    static File resolvePath(String rawPath, File workDir) {
        if (rawPath == null || rawPath.trim().isEmpty()) {
            return null;
        }
        String trimmed = rawPath.trim();
        File file = new File(trimmed);
        if (file.isAbsolute() || workDir == null) {
            return file;
        }
        return new File(workDir, trimmed);
    }

    static Map<String, Object> readJsonFile(File file) {
        if (file == null || !file.isFile()) {
            return null;
        }
        InputStream in = null;
        try {
            in = new java.io.FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return DoAnythingJson.tryParseObject(new String(out.toByteArray(), UTF8));
        } catch (IOException ignored) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // Ignore close error.
                }
            }
        }
    }

    /**
     * Redacts credential-like argument values and resolved {@code ${env:NAME}}
     * values from plugin output as a defense-in-depth layer over {@code da}'s
     * own secret redaction. The structured {@code JSON:} trailer is redacted
     * by walking its JSON string literals so object keys, booleans, numbers
     * and null literals are never rewritten; only the human-readable prefix
     * uses plain substring masking.
     */
    static String redactOutput(String output, Map<String, Object> args) {
        if (output == null || output.isEmpty()) {
            return output == null ? "" : output;
        }
        Set<String> secrets = new LinkedHashSet<String>();
        collectSecrets(args, secrets);
        List<String> ordered = orderedSecrets(secrets);
        if (ordered.isEmpty()) {
            return output;
        }
        return redactRendered(output, ordered);
    }

    private static List<String> orderedSecrets(Set<String> secrets) {
        List<String> ordered = new ArrayList<String>(secrets);
        Collections.sort(ordered, new java.util.Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return Integer.compare(b.length(), a.length());
            }
        });
        return ordered;
    }

    private static String redactRendered(String output, List<String> secrets) {
        String marker = "JSON: ";
        int jsonStart;
        int prefixEnd;
        if (output.startsWith(marker)) {
            jsonStart = marker.length();
            prefixEnd = 0;
        } else {
            int idx = output.lastIndexOf("\n" + marker);
            if (idx < 0) {
                return replaceAll(output, secrets);
            }
            jsonStart = idx + 1 + marker.length();
            prefixEnd = idx + 1;
        }
        String prefix = output.substring(0, prefixEnd);
        String trailer = output.substring(jsonStart);
        return replaceAll(prefix, secrets) + marker + redactJsonStringValues(trailer, secrets);
    }

    private static String replaceAll(String text, List<String> secrets) {
        String redacted = text;
        for (String secret : secrets) {
            redacted = redacted.replace(secret, "***");
        }
        return redacted;
    }

    /**
     * Masks secret substrings inside JSON string values while preserving raw
     * keys, formatting, numbers, booleans and null literals. Works on partial
     * or truncated JSON as well.
     */
    private static String redactJsonStringValues(String text, List<String> secrets) {
        StringBuilder out = new StringBuilder(text.length());
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            if (c != '"') {
                out.append(c);
                i++;
                continue;
            }
            int start = i;
            i++;
            StringBuilder decoded = new StringBuilder();
            boolean closed = false;
            while (i < n) {
                char d = text.charAt(i);
                if (d == '\\') {
                    if (i + 1 >= n) {
                        i++;
                        break;
                    }
                    char e = text.charAt(i + 1);
                    switch (e) {
                        case '"':
                            decoded.append('"');
                            i += 2;
                            break;
                        case '\\':
                            decoded.append('\\');
                            i += 2;
                            break;
                        case '/':
                            decoded.append('/');
                            i += 2;
                            break;
                        case 'b':
                            decoded.append('\b');
                            i += 2;
                            break;
                        case 'f':
                            decoded.append('\f');
                            i += 2;
                            break;
                        case 'n':
                            decoded.append('\n');
                            i += 2;
                            break;
                        case 'r':
                            decoded.append('\r');
                            i += 2;
                            break;
                        case 't':
                            decoded.append('\t');
                            i += 2;
                            break;
                        case 'u':
                            if (i + 6 <= n) {
                                try {
                                    decoded.append((char) Integer.parseInt(text.substring(i + 2, i + 6), 16));
                                    i += 6;
                                } catch (NumberFormatException ex) {
                                    decoded.append('u');
                                    i += 2;
                                }
                            } else {
                                i += 2;
                            }
                            break;
                        default:
                            decoded.append(e);
                            i += 2;
                            break;
                    }
                } else if (d == '"') {
                    closed = true;
                    i++;
                    break;
                } else {
                    decoded.append(d);
                    i++;
                }
            }
            String raw = text.substring(start, i);
            int k = i;
            while (k < n && Character.isWhitespace(text.charAt(k))) {
                k++;
            }
            boolean isKey = k < n && text.charAt(k) == ':';
            if (isKey) {
                out.append(raw);
                continue;
            }
            String original = decoded.toString();
            String redacted = replaceAll(original, secrets);
            if (redacted.equals(original) && closed) {
                out.append(raw);
            } else {
                out.append('"').append(DoAnythingJson.escape(redacted));
                if (closed) {
                    out.append('"');
                }
            }
        }
        return out.toString();
    }

    private static void collectSecrets(Object value, Set<String> secrets) {
        if (value instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) value;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = entry.getKey() == null ? "" : String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT);
                Object item = entry.getValue();
                if (isSensitiveKey(key)) {
                    collectStrings(item, secrets);
                }
                if ("vars".equals(key) && item instanceof List) {
                    collectVarPairStrings((List<?>) item, secrets);
                }
                collectSecrets(item, secrets);
            }
        } else if (value instanceof List) {
            for (Object item : (List<?>) value) {
                collectSecrets(item, secrets);
            }
        } else if (value instanceof String) {
            collectEnvReferences((String) value, secrets);
        }
    }

    private static void collectVarPairStrings(List<?> vars, Set<String> secrets) {
        for (Object item : vars) {
            String pair = DoAnythingJson.asString(item);
            if (pair == null) {
                continue;
            }
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = pair.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            if (isSensitiveKey(key)) {
                addSecret(pair.substring(eq + 1), secrets);
            }
        }
    }

    private static void collectStrings(Object value, Set<String> secrets) {
        if (value instanceof String) {
            addSecret((String) value, secrets);
        } else if (value instanceof Map) {
            for (Object item : ((Map<?, ?>) value).values()) {
                collectStrings(item, secrets);
            }
        } else if (value instanceof List) {
            for (Object item : (List<?>) value) {
                collectStrings(item, secrets);
            }
        } else if (value instanceof Number || value instanceof Boolean) {
            addSecret(String.valueOf(value), secrets);
        }
    }

    private static boolean isSensitiveKey(String key) {
        return key.contains("password") || key.contains("passwd") || key.contains("secret")
                || key.contains("token") || key.contains("credential") || key.contains("apikey")
                || key.contains("api_key") || key.equals("pin");
    }

    private static void collectEnvReferences(String text, Set<String> secrets) {
        if (text == null) {
            return;
        }
        int idx = 0;
        while ((idx = text.indexOf("${env:", idx)) >= 0) {
            int end = text.indexOf('}', idx + 6);
            if (end < 0) {
                break;
            }
            String name = text.substring(idx + 6, end).trim();
            if (!name.isEmpty()) {
                addSecret(System.getenv(name), secrets);
            }
            idx = end + 1;
        }
    }

    private static void addSecret(String value, Set<String> secrets) {
        if (value != null && value.trim().length() >= 3) {
            secrets.add(value);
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
