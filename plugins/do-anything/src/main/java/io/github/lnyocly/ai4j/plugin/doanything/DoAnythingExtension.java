package io.github.lnyocly.ai4j.plugin.doanything;

import io.github.lnyocly.ai4j.extension.Ai4jExtension;
import io.github.lnyocly.ai4j.extension.ExtensionCapability;
import io.github.lnyocly.ai4j.extension.ExtensionContext;
import io.github.lnyocly.ai4j.extension.ExtensionManifest;
import io.github.lnyocly.ai4j.extension.command.ExtensionCommandHandler;
import io.github.lnyocly.ai4j.extension.command.ExtensionCommandRequest;
import io.github.lnyocly.ai4j.extension.command.ExtensionCommandSpec;
import io.github.lnyocly.ai4j.extension.prompt.ExtensionPromptResource;
import io.github.lnyocly.ai4j.extension.skill.ExtensionSkillResource;
import io.github.lnyocly.ai4j.extension.tool.ExtensionToolCall;
import io.github.lnyocly.ai4j.extension.tool.ExtensionToolExecutor;
import io.github.lnyocly.ai4j.extension.tool.ExtensionToolSpec;

/**
 * Official AI4J extension plugin integrating {@code do-anything} ({@code da}) for
 * deterministic cross-layer verification, hybrid 0-token/AI-heal RPA sessions,
 * and offline HTML evidence reporting across Web, Desktop, Android, HTTP, CLI,
 * SQL, and Redis targets.
 */
public final class DoAnythingExtension implements Ai4jExtension {

    public static final String EXTENSION_ID = "do-anything";
    public static final String TOOL_RUN = "da_run";
    public static final String TOOL_LINT = "da_lint";
    public static final String TOOL_SESSION = "da_session";
    public static final String TOOL_REPORT = "da_report";
    public static final String COMMAND_NAME = "da";
    public static final String SKILL_NAME = "do-anything";
    public static final String PROMPT_NAME = "do-anything-automation";
    private static final String VERSION = "1.0.0";

    @Override
    public ExtensionManifest manifest() {
        return ExtensionManifest.builder()
                .id(EXTENSION_ID)
                .name("do-anything (跨端测试与 RPA)")
                .version(VERSION)
                .vendor("LnYo-Cly")
                .capability(ExtensionCapability.TOOL)
                .capability(ExtensionCapability.COMMAND)
                .capability(ExtensionCapability.SKILL)
                .capability(ExtensionCapability.PROMPT)
                .permission("process:da")
                .permission("filesystem:workspace")
                .configPrefix("ai4j.extensions.do-anything")
                .build();
    }

    @Override
    public void apply(ExtensionContext context) {
        context.tools().register(runToolSpec(), new ExtensionToolExecutor() {
            @Override
            public String execute(ExtensionToolCall call) {
                return DoAnythingClient.executeRun(call == null ? null : call.getArguments());
            }
        });

        context.tools().register(lintToolSpec(), new ExtensionToolExecutor() {
            @Override
            public String execute(ExtensionToolCall call) {
                return DoAnythingClient.executeLint(call == null ? null : call.getArguments());
            }
        });

        context.tools().register(sessionToolSpec(), new ExtensionToolExecutor() {
            @Override
            public String execute(ExtensionToolCall call) {
                return DoAnythingClient.executeSession(call == null ? null : call.getArguments());
            }
        });

        context.tools().register(reportToolSpec(), new ExtensionToolExecutor() {
            @Override
            public String execute(ExtensionToolCall call) {
                return DoAnythingClient.executeReport(call == null ? null : call.getArguments());
            }
        });

        context.commands().register(commandSpec(), new ExtensionCommandHandler() {
            @Override
            public String handle(ExtensionCommandRequest request) {
                return DoAnythingClient.executeCommand(request == null ? null : request.getArguments());
            }
        });

        context.skills().register(ExtensionSkillResource.builder()
                .name(SKILL_NAME)
                .description("Cross-layer E2E verification and hybrid 0-token/AI-heal automation workflow with do-anything (da).")
                .resourcePath("skills/do-anything/SKILL.md")
                .build());

        context.prompts().register(ExtensionPromptResource.builder()
                .name(PROMPT_NAME)
                .description("Prompt template for authoring, running, and healing do-anything YAML cases and hybrid RPA flows.")
                .resourcePath("prompts/do-anything-automation.md")
                .build());
    }

    public static ExtensionToolSpec runToolSpec() {
        return ExtensionToolSpec.builder()
                .name(TOOL_RUN)
                .description("Run, lint, or inspect schema of deterministic do-anything (da) YAML cases across HTTP, CLI, SQL, Redis, Browser, Desktop, and Android.")
                .inputSchema("{\"type\":\"object\",\"properties\":{"
                        + "\"mode\":{\"type\":\"string\",\"description\":\"Execution mode: run (default), lint, or schema.\"},"
                        + "\"target\":{\"type\":\"string\",\"description\":\"Path to a YAML case file or directory (optional when config or project selects cases; required otherwise for run and lint).\"},"
                        + "\"config\":{\"type\":\"string\",\"description\":\"Workspace config file such as da.yaml (--config).\"},"
                        + "\"vars\":{\"type\":\"object\",\"description\":\"Optional key-value variable overrides passed as --var name=value.\"},"
                        + "\"varsFile\":{\"type\":\"string\",\"description\":\"Optional YAML variables file passed as --vars-file.\"},"
                        + "\"project\":{\"type\":\"string\",\"description\":\"Optional project filter (--project); an array of strings passes the flag repeatedly.\"},"
                        + "\"suite\":{\"type\":\"string\",\"description\":\"Optional suite filter (--suite); an array of strings passes the flag repeatedly.\"},"
                        + "\"layer\":{\"type\":\"string\",\"description\":\"Optional layer filter (--layer); an array of strings passes the flag repeatedly.\"},"
                        + "\"tag\":{\"type\":\"string\",\"description\":\"Optional tag filter (--tag); an array of strings passes the flag repeatedly.\"},"
                        + "\"skipTag\":{\"type\":\"string\",\"description\":\"Optional excluded tag filter (--skip-tag); an array of strings passes the flag repeatedly.\"},"
                        + "\"jobs\":{\"type\":\"integer\",\"minimum\":1,\"description\":\"Parallel case worker count (--jobs).\"},"
                        + "\"bail\":{\"type\":\"boolean\",\"description\":\"Stop scheduling queued cases after the first failure or error (--bail, run mode only).\"},"
                        + "\"recordDir\":{\"type\":\"string\",\"description\":\"Empty directory to record passing and failing evidence (--record).\"},"
                        + "\"traceSteps\":{\"type\":\"boolean\",\"description\":\"Capture per-step evidence when recordDir is set (--trace-steps).\"},"
                        + "\"noBundle\":{\"type\":\"boolean\",\"description\":\"Disable failure bundles (--no-bundle).\"},"
                        + "\"bundleDir\":{\"type\":\"string\",\"description\":\"Custom failure bundle output directory (--bundle-dir).\"},"
                        + "\"summaryMd\":{\"type\":\"string\",\"description\":\"Write a compact secret-redacted Markdown summary to this file (--summary-md, run mode only).\"},"
                        + "\"reportLink\":{\"type\":\"string\",\"description\":\"Optional report URL or path prefix for #case links in --summary-md (--report-link, run mode only).\"},"
                        + "\"allowAi\":{\"type\":\"boolean\",\"description\":\"Explicit opt-in to model calls during da run (--allow-ai). Defaults to false: da run stays strictly 0-token unless this is true.\"},"
                        + "\"model\":{\"type\":\"string\",\"description\":\"Optional built-in model spec forwarded as --model only when allowAi is true.\"},"
                        + "\"against\":{\"type\":\"string\",\"description\":\"Baseline case file or directory for the Goodhart assertion-strength guard (--against, lint mode only).\"},"
                        + "\"allowWeaken\":{\"type\":\"string\",\"description\":\"Non-empty reason acknowledging intentional assertion weakening (--allow-weaken, lint mode only). Forwarded only when humanApproved is true.\"},"
                        + "\"humanApproved\":{\"type\":\"boolean\",\"description\":\"Explicit human approval required before allowWeaken is forwarded (<reason> only with explicit human consent).\"},"
                        + "\"workDir\":{\"type\":\"string\",\"description\":\"Optional working directory for running da.\"},"
                        + "\"timeoutSec\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":600,\"description\":\"Process timeout in seconds (default 120).\"}"
                        + "}}")
                .build();
    }

    public static ExtensionToolSpec lintToolSpec() {
        return ExtensionToolSpec.builder()
                .name(TOOL_LINT)
                .description("Validate do-anything (da) YAML cases with da lint, including workspace/selectors and optional --against assertion-strength guard. --allow-weaken requires explicit humanApproved=true.")
                .inputSchema("{\"type\":\"object\",\"properties\":{"
                        + "\"target\":{\"type\":\"string\",\"description\":\"Path to a YAML case file or directory (optional when config or project selects cases).\"},"
                        + "\"config\":{\"type\":\"string\",\"description\":\"Workspace config file such as da.yaml (--config).\"},"
                        + "\"vars\":{\"type\":\"object\",\"description\":\"Optional key-value variable overrides passed as --var name=value.\"},"
                        + "\"varsFile\":{\"type\":\"string\",\"description\":\"Optional YAML variables file passed as --vars-file.\"},"
                        + "\"project\":{\"type\":\"string\",\"description\":\"Optional project filter (--project); an array of strings passes the flag repeatedly.\"},"
                        + "\"suite\":{\"type\":\"string\",\"description\":\"Optional suite filter (--suite); an array of strings passes the flag repeatedly.\"},"
                        + "\"layer\":{\"type\":\"string\",\"description\":\"Optional layer filter (--layer); an array of strings passes the flag repeatedly.\"},"
                        + "\"tag\":{\"type\":\"string\",\"description\":\"Optional tag filter (--tag); an array of strings passes the flag repeatedly.\"},"
                        + "\"skipTag\":{\"type\":\"string\",\"description\":\"Optional excluded tag filter (--skip-tag); an array of strings passes the flag repeatedly.\"},"
                        + "\"against\":{\"type\":\"string\",\"description\":\"Baseline case file or directory for the Goodhart assertion-strength guard (--against).\"},"
                        + "\"allowWeaken\":{\"type\":\"string\",\"description\":\"Non-empty reason acknowledging intentional assertion weakening (--allow-weaken). Forwarded only when humanApproved is true.\"},"
                        + "\"humanApproved\":{\"type\":\"boolean\",\"description\":\"Explicit human approval required before allowWeaken is forwarded (<reason> only with explicit human consent).\"},"
                        + "\"workDir\":{\"type\":\"string\",\"description\":\"Optional working directory for running da.\"},"
                        + "\"timeoutSec\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":600,\"description\":\"Process timeout in seconds (default 120).\"}"
                        + "}}")
                .build();
    }

    public static ExtensionToolSpec sessionToolSpec() {
        return ExtensionToolSpec.builder()
                .name(TOOL_SESSION)
                .description("Drive a persistent do-anything interactive session: start, step, snapshot, 0-token YAML replay with optional ai-heal, act, judge, extract, export to YAML, pause, resume, stop, or list. Use pause/resume for human takeover (login/2FA/CAPTCHA).")
                .inputSchema("{\"type\":\"object\",\"properties\":{"
                        + "\"action\":{\"type\":\"string\",\"enum\":[\"start\",\"step\",\"snapshot\",\"replay\",\"act\",\"judge\",\"extract\",\"export\",\"pause\",\"resume\",\"stop\",\"list\"],\"description\":\"Session action: start, step, snapshot, replay, act, judge, extract, export, pause, resume, stop, or list.\"},"
                        + "\"sessionId\":{\"type\":\"string\",\"description\":\"Active session id (required for all actions except start and list).\"},"
                        + "\"step\":{\"type\":\"string\",\"description\":\"YAML or JSON single step payload for action=step.\"},"
                        + "\"casePath\":{\"type\":\"string\",\"description\":\"Path to YAML case skeleton for action=replay.\"},"
                        + "\"vars\":{\"type\":\"object\",\"description\":\"Optional key-value variable overrides for action=replay. Sensitive keys (password/token/secret/apiKey) are redacted by the plugin.\"},"
                        + "\"varsFile\":{\"type\":\"string\",\"description\":\"Optional YAML variables file for action=replay.\"},"
                        + "\"fromStep\":{\"type\":\"integer\",\"minimum\":1,\"description\":\"First 1-based step index to replay.\"},"
                        + "\"untilStep\":{\"type\":\"integer\",\"minimum\":1,\"description\":\"Last 1-based step index to replay (inclusive).\"},"
                        + "\"onFailure\":{\"type\":\"string\",\"enum\":[\"stop\",\"ai-heal\"],\"description\":\"Replay failure policy: stop (default) or ai-heal (explicit model-backed healing).\"},"
                        + "\"healMaxSteps\":{\"type\":\"integer\",\"minimum\":1,\"description\":\"Max AI actions per healed replay step.\"},"
                        + "\"goal\":{\"type\":\"string\",\"description\":\"Goal text for action=act.\"},"
                        + "\"maxSteps\":{\"type\":\"integer\",\"minimum\":1,\"description\":\"Max autonomous steps for action=act.\"},"
                        + "\"rubric\":{\"type\":\"string\",\"description\":\"Evaluation rubric for action=judge.\"},"
                        + "\"query\":{\"type\":\"string\",\"description\":\"Extraction query for action=extract.\"},"
                        + "\"schema\":{\"type\":\"string\",\"description\":\"Optional JSON schema string for action=extract.\"},"
                        + "\"save\":{\"type\":\"string\",\"description\":\"Session variable name to store extracted result.\"},"
                        + "\"screenshot\":{\"type\":\"boolean\",\"description\":\"Attach masked viewport screenshot for visual actions.\"},"
                        + "\"som\":{\"type\":\"boolean\",\"description\":\"Draw Set-of-Mark overlays on screenshots.\"},"
                        + "\"model\":{\"type\":\"string\",\"description\":\"Optional built-in model spec override (e.g. openai:gpt-4o).\"},"
                        + "\"caseName\":{\"type\":\"string\",\"description\":\"Exported YAML case name for action=export.\"},"
                        + "\"outPath\":{\"type\":\"string\",\"description\":\"Output YAML file path for action=export.\"},"
                        + "\"includeReads\":{\"type\":\"boolean\",\"description\":\"Include read-only steps without expect/save on export.\"},"
                        + "\"reason\":{\"type\":\"string\",\"description\":\"Optional human takeover reason for action=pause.\"},"
                        + "\"sessionsDir\":{\"type\":\"string\",\"description\":\"Optional session storage directory (defaults to .da/sessions).\"},"
                        + "\"workDir\":{\"type\":\"string\",\"description\":\"Optional working directory.\"},"
                        + "\"timeoutSec\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":600,\"description\":\"Process timeout in seconds (default 120).\"}"
                        + "},\"required\":[\"action\"]}")
                .build();
    }

    public static ExtensionToolSpec reportToolSpec() {
        return ExtensionToolSpec.builder()
                .name(TOOL_REPORT)
                .description("Check do-anything installation readiness (doctor), build a self-contained offline HTML report from recorded runs or sessions (build), or compare two recorded runs (compare).")
                .inputSchema("{\"type\":\"object\",\"properties\":{"
                        + "\"action\":{\"type\":\"string\",\"enum\":[\"doctor\",\"build\",\"compare\"],\"description\":\"Action: doctor (default), build, or compare.\"},"
                        + "\"recordDir\":{\"type\":\"string\",\"description\":\"Recorded run, failure bundle, or session directory (required for build and compare).\"},"
                        + "\"baselineDir\":{\"type\":\"string\",\"description\":\"Baseline recorded run directory (required for compare).\"},"
                        + "\"outPath\":{\"type\":\"string\",\"description\":\"Output HTML file path for action=build.\"},"
                        + "\"shareable\":{\"type\":\"boolean\",\"description\":\"Strip screenshots from the HTML report (--shareable).\"},"
                        + "\"summaryMd\":{\"type\":\"string\",\"description\":\"Write a compact secret-redacted Markdown summary alongside the HTML report (--summary-md, build only).\"},"
                        + "\"reportLink\":{\"type\":\"string\",\"description\":\"Report URL or path prefix for links inside summaryMd (--report-link, build only).\"},"
                        + "\"workDir\":{\"type\":\"string\",\"description\":\"Optional working directory.\"},"
                        + "\"timeoutSec\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":600,\"description\":\"Process timeout in seconds (default 120).\"}"
                        + "}}")
                .build();
    }

    public static ExtensionCommandSpec commandSpec() {
        return ExtensionCommandSpec.builder()
                .name(COMMAND_NAME)
                .description("Run do-anything checks, RPA templates, interactive recording, hybrid sessions, and offline HTML reports from GUI/TUI.")
                .usage("/da <doctor|template|record|run|lint|schema|session|report|compare> [args...]")
                .build();
    }
}
