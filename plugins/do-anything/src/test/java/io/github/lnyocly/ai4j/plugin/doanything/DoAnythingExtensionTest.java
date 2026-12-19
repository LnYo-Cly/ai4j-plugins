package io.github.lnyocly.ai4j.plugin.doanything;

import io.github.lnyocly.ai4j.extension.Ai4jExtension;
import io.github.lnyocly.ai4j.extension.ExtensionCapability;
import io.github.lnyocly.ai4j.extension.ExtensionManifest;
import io.github.lnyocly.ai4j.extension.ExtensionRegistry;
import io.github.lnyocly.ai4j.extension.ExtensionRuntimeSnapshot;
import io.github.lnyocly.ai4j.extension.ServiceLoaderExtensionLoader;
import io.github.lnyocly.ai4j.extension.command.ExtensionCommandHandler;
import io.github.lnyocly.ai4j.extension.command.ExtensionCommandRequest;
import io.github.lnyocly.ai4j.extension.tool.ExtensionToolCall;
import io.github.lnyocly.ai4j.extension.tool.ExtensionToolExecutor;
import io.github.lnyocly.ai4j.extension.validation.ExtensionValidationReport;
import io.github.lnyocly.ai4j.extension.validation.ExtensionValidator;
import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class DoAnythingExtensionTest {

    @Test
    public void manifestAndContractAreValid() {
        DoAnythingExtension ext = new DoAnythingExtension();
        ExtensionManifest manifest = ext.manifest();

        Assert.assertEquals("do-anything", manifest.getId());
        Assert.assertEquals("1.0.0", manifest.getVersion());
        Assert.assertEquals("LnYo-Cly", manifest.getVendor());
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.TOOL));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.COMMAND));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.SKILL));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.PROMPT));
        Assert.assertEquals("ai4j.extensions.do-anything", manifest.getConfigPrefix());

        ExtensionRegistry registry = ExtensionRegistry.of(ext);
        ExtensionValidationReport report = ExtensionValidator.validate(registry, "do-anything");
        Assert.assertTrue(report.getIssues().toString(), report.isValid());
        Assert.assertEquals("pass", report.getStatus());
        Assert.assertTrue(report.getIssues().toString(), report.getIssues().isEmpty());
    }

    @Test
    public void serviceLoaderDiscoversExtension() {
        List<Ai4jExtension> loaded = new ServiceLoaderExtensionLoader().load();
        boolean found = false;
        for (Ai4jExtension ext : loaded) {
            if ("do-anything".equals(ext.manifest().getId())) {
                found = true;
                break;
            }
        }
        Assert.assertTrue("ServiceLoader should discover do-anything", found);
    }

    @Test
    public void runToolRendersPassAndFailVisualCardsWithoutAnsi() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                if (command.contains("cases/pass.yaml")) {
                    String json = "{\"ok\":true,\"summary\":{\"cases\":1,\"cases_passed\":1,\"cases_failed\":0,"
                            + "\"cases_errored\":0,\"steps\":3,\"steps_passed\":3,\"duration_ms\":42},"
                            + "\"cases\":[{\"file\":\"cases/pass.yaml\",\"name\":\"checkout\",\"status\":\"passed\","
                            + "\"duration_ms\":42,\"steps\":[{\"name\":\"open\",\"status\":\"passed\"},"
                            + "{\"name\":\"pay\",\"status\":\"passed\"},{\"name\":\"db\",\"status\":\"passed\"}]}]}";
                    return DoAnythingClient.ExecResult.ok(0, json, "");
                }
                String failJson = "{\"ok\":false,\"summary\":{\"cases\":1,\"cases_passed\":0,\"cases_failed\":1,"
                        + "\"cases_errored\":0,\"steps\":2,\"steps_passed\":1,\"duration_ms\":118},"
                        + "\"cases\":[{\"file\":\"cases/fail.yaml\",\"name\":\"order_verify\",\"status\":\"failed\","
                        + "\"duration_ms\":118,\"bundle\":\".da/bundles/order_verify\","
                        + "\"steps\":[{\"name\":\"create\",\"status\":\"passed\"},"
                        + "{\"name\":\"check_db\",\"status\":\"failed\",\"assertions\":[{\"path\":\"rows[0].status\","
                        + "\"comparison\":\"equals\",\"expected\":\"paid\",\"actual\":\"pending\",\"passed\":false}]}]}]}";
                return DoAnythingClient.ExecResult.ok(1, failJson, "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_run");
            ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");

            String passOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"target\":\"cases/pass.yaml\",\"vars\":{\"env\":\"staging\"},\"recordDir\":\"out/rec\",\"traceSteps\":true}"));
            Assert.assertTrue(passOut, passOut.contains("[do-anything] PASS"));
            Assert.assertTrue(passOut, passOut.contains("✓ PASS  cases/pass.yaml [checkout] 42 ms (3 steps)"));
            Assert.assertTrue(passOut, passOut.contains("Record: out/rec"));
            Assert.assertTrue(passOut, passOut.contains("JSON: {\"ok\":true"));
            Assert.assertFalse("Output must be ANSI-free for GUI/TUI", passOut.contains("\u001b["));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "run",
                    "--var", "env=staging", "--record", "out/rec", "--trace-steps", "--", "cases/pass.yaml"), recorded.get(0));

            String failOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"target\":\"cases/fail.yaml\"}"));
            Assert.assertTrue(failOut, failOut.contains("[do-anything] FAIL"));
            Assert.assertTrue(failOut, failOut.contains("✗ FAIL  cases/fail.yaml [order_verify]"));
            Assert.assertTrue(failOut, failOut.contains("step 2 (check_db): rows[0].status equals \"paid\" (actual \"pending\")"));
            Assert.assertTrue(failOut, failOut.contains("bundle: .da/bundles/order_verify"));
            Assert.assertTrue(failOut, failOut.contains("\"bundles\":[\".da/bundles/order_verify\"]"));

            String badMode = executor.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"mode\":\"unknown\"}"));
            Assert.assertTrue(badMode, badMode.contains("\"error\":\"invalid_mode\""));

            String missingTarget = executor.execute(new ExtensionToolCall("plugin__do-anything__da_run", "{}"));
            Assert.assertTrue(missingTarget, missingTarget.contains("\"error\":\"missing_target\""));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void runToolSupportsLintAndSchemaModes() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                if (command.contains("lint")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"files\":2,\"cases\":[{},{}],\"errors\":[],\"warnings\":[]}", "");
                }
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"$defs\":{\"http.request\":{},\"browser.click\":{},\"desktop.click\":{},\"redis.command\":{}}}", "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_run");
            ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");

            String lintOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"mode\":\"lint\",\"target\":\"cases\"}"));
            Assert.assertTrue(lintOut, lintOut.contains("[do-anything lint] OK · 2 files · 2 cases · 0 errors"));

            String schemaOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"mode\":\"schema\"}"));
            Assert.assertTrue(schemaOut, schemaOut.contains("[do-anything schema] OK · 4 registered steps/observers"));
            Assert.assertTrue(schemaOut, schemaOut.contains("redis.command"));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "schema"), recorded.get(1));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void runAndLintToolsForwardSelectorsConfigBailAndSummaryFlags() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                if (command.contains("lint")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"files\":1,\"cases\":[{\"name\":\"demo\"}],\"errors\":[]}", "");
                }
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"ok\":true,\"summary\":{\"cases\":1,\"cases_passed\":1,\"cases_failed\":0,\"cases_errored\":0,\"steps\":1,\"steps_passed\":1,\"duration_ms\":9},\"cases\":[]}",
                        "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_run")
                    .exposeTool("plugin__do-anything__da_lint");
            ExtensionToolExecutor runExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");
            ExtensionToolExecutor lintExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_lint");

            String runOut = runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"config\":\"da.yaml\",\"project\":[\"shop\",\"billing\"],\"suite\":\"smoke\","
                            + "\"layer\":[\"api\",\"contract\"],\"tag\":\"fast\",\"skipTag\":[\"slow\",\"flaky\"],"
                            + "\"jobs\":3,\"bail\":true,\"summaryMd\":\"out/summary.md\",\"reportLink\":\"out/report.html\"}"));
            Assert.assertTrue(runOut, runOut.contains("[do-anything] PASS"));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "run", "--config", "da.yaml",
                    "--project", "shop", "--project", "billing", "--suite", "smoke",
                    "--layer", "api", "--layer", "contract", "--tag", "fast",
                    "--skip-tag", "slow", "--skip-tag", "flaky", "--jobs", "3", "--bail",
                    "--summary-md", "out/summary.md", "--report-link", "out/report.html"), recorded.get(0));
            // Negative control for N4: the pre-change client passed a List through asString() and da rejected
            // "[api, contract]" / "api,contract" with exit 2 (verified against da 0.3.14 and 0.3.15). The
            // repeated flags above must never be collapsed into a single comma or list-repr argument.
            for (String arg : recorded.get(0)) {
                Assert.assertFalse("Selector argument must not be a list repr: " + arg, arg.startsWith("["));
                Assert.assertFalse("Selector argument must not be comma-joined: " + arg, arg.contains(","));
            }
            Assert.assertFalse("allowAi must remain off by default", recorded.get(0).contains("--allow-ai"));

            String lintOut = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"cases\",\"config\":\"da.yaml\",\"project\":\"shop\",\"layer\":[\"api\",\"contract\"],"
                            + "\"tag\":[\"fast\",\"smoke\"],\"skipTag\":\"slow\"}"));
            Assert.assertTrue(lintOut, lintOut.contains("[do-anything lint] OK"));
            Assert.assertTrue(lintOut, lintOut.contains("\"mode\":\"lint\""));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "lint", "--config", "da.yaml",
                    "--project", "shop", "--layer", "api", "--layer", "contract",
                    "--tag", "fast", "--tag", "smoke", "--skip-tag", "slow", "--", "cases"), recorded.get(1));

            String configOnly = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"config\":\"da.yaml\",\"project\":\"shop\"}"));
            Assert.assertTrue(configOnly, configOnly.contains("[do-anything lint] OK"));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "lint", "--config", "da.yaml", "--project", "shop"), recorded.get(2));

            String missing = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint", "{}"));
            Assert.assertTrue(missing, missing.contains("\"error\":\"missing_target\""));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void lintToolsRefuseAllowWeakenEvenWhenCallerClaimsHumanApproval() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                return DoAnythingClient.ExecResult.ok(3,
                        "{\"ok\":false,\"files\":1,\"cases\":[{\"name\":\"probe_case\"}],\"errors\":[],"
                                + "\"against\":\"base.yaml\",\"strength_findings\":[{\"kind\":\"matcher_weakened\",\"message\":\"weakened equals -> contains\",\"acknowledged\":false}]}", "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_lint")
                    .exposeTool("plugin__do-anything__da_run");
            ExtensionToolExecutor lintExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_lint");
            ExtensionToolExecutor runExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");

            // F6: any caller-supplied approval boolean is model-controlled input, never a real human-approval signal.
            String callerFlag = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"weak.yaml\",\"against\":\"base.yaml\",\"allowWeaken\":\"intentional contract update\",\"humanApproved\":true}"));
            Assert.assertTrue(callerFlag, callerFlag.contains("\"error\":\"human_approval_required\""));
            Assert.assertTrue(callerFlag, callerFlag.contains("directly in a terminal"));
            Assert.assertTrue("Refused allowWeaken must never spawn da", recorded.isEmpty());

            String unapproved = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"weak.yaml\",\"against\":\"base.yaml\",\"allowWeaken\":\"intentional contract update\"}"));
            Assert.assertTrue(unapproved, unapproved.contains("\"error\":\"human_approval_required\""));
            Assert.assertTrue("Refused allowWeaken must never spawn da", recorded.isEmpty());

            String unapprovedFalse = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"weak.yaml\",\"against\":\"base.yaml\",\"allowWeaken\":\"intentional contract update\",\"humanApproved\":false}"));
            Assert.assertTrue(unapprovedFalse, unapprovedFalse.contains("\"error\":\"human_approval_required\""));
            Assert.assertTrue(recorded.isEmpty());

            String unapprovedRun = runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"mode\":\"lint\",\"target\":\"weak.yaml\",\"against\":\"base.yaml\",\"allowWeaken\":\"intentional contract update\",\"humanApproved\":true}"));
            Assert.assertTrue(unapprovedRun, unapprovedRun.contains("\"error\":\"human_approval_required\""));
            Assert.assertTrue(recorded.isEmpty());

            String againstOnly = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"weak.yaml\",\"against\":\"base.yaml\"}"));
            Assert.assertTrue(againstOnly, againstOnly.contains("[do-anything lint] INVALID"));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "lint", "--against", "base.yaml", "--", "weak.yaml"), recorded.get(0));

            String againstOnRun = runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"target\":\"weak.yaml\",\"against\":\"base.yaml\"}"));
            Assert.assertTrue(againstOnRun, againstOnRun.contains("\"error\":\"invalid_option\""));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void runAllowAiIsExplicitOptInOnly() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"ok\":true,\"summary\":{\"cases\":1,\"cases_passed\":1,\"cases_failed\":0,\"cases_errored\":0,\"steps\":1,\"steps_passed\":1,\"duration_ms\":4},\"cases\":[]}",
                        "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_run");
            ExtensionToolExecutor runExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");

            runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run", "{\"target\":\"cases/a.yaml\"}"));
            Assert.assertFalse("Default run must not pass --allow-ai", recorded.get(0).contains("--allow-ai"));
            runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"target\":\"cases/a.yaml\",\"allowAi\":false,\"model\":\"openai::gpt-4o-mini\"}"));
            Assert.assertFalse("allowAi=false must not pass --allow-ai or --model", recorded.get(1).contains("--allow-ai"));
            Assert.assertFalse(recorded.get(1).contains("--model"));
            runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"target\":\"cases/a.yaml\",\"allowAi\":true,\"model\":\"openai::gpt-4o-mini\"}"));
            Assert.assertTrue(recorded.get(2).contains("--allow-ai"));
            Assert.assertTrue(recorded.get(2).contains("--model"));
            Assert.assertEquals("openai::gpt-4o-mini", recorded.get(2).get(recorded.get(2).indexOf("--model") + 1));
            Assert.assertFalse("allowAi=true must not turn on --allow-weaken", recorded.get(2).contains("--allow-weaken"));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void sessionToolBuildsCorrectArgvForStepReplayAndExport() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                if (command.contains("start")) {
                    return DoAnythingClient.ExecResult.ok(0, "{\"ok\":true,\"session_id\":\"s-42\"}", "");
                }
                if (command.contains("step")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"session_id\":\"s-42\",\"step\":{\"name\":\"cli.run\",\"status\":\"passed\",\"duration_ms\":7,\"saved\":{\"token\":\"abc\"}}}",
                            "");
                }
                if (command.contains("replay")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"session_id\":\"s-42\",\"case_name\":\"erp_sync\",\"replayed_steps\":5,\"healed_steps\":1,\"session_alive\":true,\"saved_vars\":{\"order_id\":\"ORD-9\"}}",
                            "");
                }
                if (command.contains("export")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"session_id\":\"s-42\",\"case_name\":\"erp_sync\",\"exported_steps\":6,\"path\":\"cases/erp_sync.yaml\"}",
                            "");
                }
                return DoAnythingClient.ExecResult.ok(0, "{\"ok\":true,\"sessions\":[{\"session_id\":\"s-42\"}]}", "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_session");
            ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_session");

            String startOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                    "{\"action\":\"start\"}"));
            Assert.assertTrue(startOut, startOut.contains("[do-anything session] OK · start · s-42"));
            java.util.Map<String, Object> startJson = DoAnythingJson.parseObjectOrEmpty(startOut.substring(startOut.indexOf("JSON: ") + 6));
            Assert.assertEquals(Boolean.TRUE, startJson.get("active"));
            List<Object> startHints = DoAnythingJson.asList(startJson.get("hints"));
            Assert.assertEquals(1, startHints.size());
            Assert.assertEquals("open_da_session", DoAnythingJson.asMap(startHints.get(0)).get("action"));
            Assert.assertEquals("s-42", DoAnythingJson.asMap(startHints.get(0)).get("sessionId"));

            String stepOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                    "{\"action\":\"step\",\"sessionId\":\"s-42\",\"step\":\"cli.run: { cmd: echo hi }\"}"));
            Assert.assertTrue(stepOut, stepOut.contains("✓ cli.run [passed] 7 ms"));
            Assert.assertTrue(stepOut, stepOut.contains("Saved:   token=abc"));
            Assert.assertEquals(
                    Arrays.asList("da", "--output", "json", "session", "step", "--step", "cli.run: { cmd: echo hi }", "--", "s-42"),
                    recorded.get(1));

            String replayOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                    "{\"action\":\"replay\",\"sessionId\":\"s-42\",\"casePath\":\"cases/erp.yaml\","
                            + "\"vars\":{\"date\":\"2026-12-06\"},\"fromStep\":1,\"untilStep\":6,"
                            + "\"onFailure\":\"ai-heal\",\"healMaxSteps\":3,\"som\":true,\"model\":\"openai:gpt-4o\"}"));
            Assert.assertTrue(replayOut, replayOut.contains("5 replayed (0-token) · 1 healed · session alive"));
            Assert.assertTrue(replayOut, replayOut.contains("order_id=ORD-9"));
            Assert.assertEquals(
                    Arrays.asList("da", "--output", "json", "session", "replay",
                            "--var", "date=2026-12-06", "--from-step", "1", "--until-step", "6",
                            "--on-failure", "ai-heal", "--heal-max-steps", "3", "--som", "--model", "openai:gpt-4o",
                            "--", "s-42", "cases/erp.yaml"),
                    recorded.get(2));

            String exportOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                    "{\"action\":\"export\",\"sessionId\":\"s-42\",\"caseName\":\"erp_sync\",\"outPath\":\"cases/erp_sync.yaml\"}"));
            Assert.assertTrue(exportOut, exportOut.contains("Output:  cases/erp_sync.yaml"));

            String listOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                    "{\"action\":\"list\"}"));
            Assert.assertTrue(listOut, listOut.contains("Active:  1 session(s)"));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void reportToolHandlesDoctorReadyMissingAndHtmlBuild() throws Exception {
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                if (command.contains("--version")) {
                    return DoAnythingClient.ExecResult.ok(0, "da 0.3.0\n", "");
                }
                if (command.contains("schema")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"$defs\":{\"http.request\":{},\"browser.goto\":{},\"desktop.click\":{},\"android.tap\":{},\"sql.query\":{},\"redis.command\":{}}}",
                            "");
                }
                if (command.contains("report")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"report\":\"out/report.html\",\"cases\":3,\"passed\":3,\"failed\":0,\"errors\":0,\"images_embedded\":4,\"bytes\":15360}",
                            "");
                }
                return DoAnythingClient.ExecResult.ok(0, "{\"ok\":true,\"regressions\":0}", "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_report");
            ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_report");

            String doctorReady = executor.execute(new ExtensionToolCall("plugin__do-anything__da_report", "{\"action\":\"doctor\"}"));
            Assert.assertTrue(doctorReady, doctorReady.contains("[do-anything doctor] READY · da 0.3.0"));
            Assert.assertTrue(doctorReady, doctorReady.contains("✓ Drivers: http, browser, desktop, android, sql, redis"));

            String htmlOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_report",
                    "{\"action\":\"build\",\"recordDir\":\"out/rec\",\"outPath\":\"out/report.html\",\"shareable\":true}"));
            Assert.assertTrue(htmlOut, htmlOut.contains("✓ HTML:   out/report.html (15.0 KB · 4 screenshots)"));

            String compareOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_report",
                    "{\"action\":\"compare\",\"baselineDir\":\"out/base\",\"recordDir\":\"out/cur\"}"));
            Assert.assertTrue(compareOut, compareOut.contains("[do-anything compare] NO REGRESSIONS"));

            DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
                @Override
                public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                    return DoAnythingClient.ExecResult.notFound("CreateProcess error=2");
                }
            });
            String missing = executor.execute(new ExtensionToolCall("plugin__do-anything__da_report", "{\"action\":\"doctor\"}"));
            Assert.assertTrue(missing, missing.contains("[do-anything doctor] NOT INSTALLED"));
            Assert.assertTrue(missing, missing.contains("cargo install do-anything --locked"));
            Assert.assertTrue(missing, missing.contains("\"error\":\"da_not_found\""));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void slashCommandSupportsHelpDoctorRunAndSessionReplay() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                if (command.contains("--version")) {
                    return DoAnythingClient.ExecResult.ok(0, "da 0.3.0", "");
                }
                if (command.contains("schema")) {
                    return DoAnythingClient.ExecResult.ok(0, "{\"$defs\":{\"http.request\":{}}}", "");
                }
                if (command.contains("replay")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"session_id\":\"s-1\",\"replayed_steps\":3,\"healed_steps\":0,\"session_alive\":true}",
                            "");
                }
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"ok\":true,\"summary\":{\"cases\":1,\"cases_passed\":1,\"cases_failed\":0,\"cases_errored\":0,\"steps\":1,\"steps_passed\":1,\"duration_ms\":5},\"cases\":[]}",
                        "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension()).enable("do-anything");
            ExtensionRuntimeSnapshot snapshot = registry.snapshot();
            ExtensionCommandHandler handler = snapshot.getCommandHandlers().get("da");
            Assert.assertNotNull(handler);

            String help = handler.handle(new ExtensionCommandRequest("da", ""));
            Assert.assertTrue(help, help.contains("/da doctor"));
            Assert.assertTrue(help, help.contains("/da session replay"));

            String doctor = handler.handle(new ExtensionCommandRequest("da", "doctor"));
            Assert.assertTrue(doctor, doctor.contains("READY · da 0.3.0"));

            String run = handler.handle(new ExtensionCommandRequest("da", "run cases/smoke.yaml --var base=http://127.0.0.1:8080 --record out/run1"));
            Assert.assertTrue(run, run.contains("[do-anything] PASS"));
            Assert.assertTrue(recorded.get(2).contains("--var"));
            Assert.assertTrue(recorded.get(2).contains("base=http://127.0.0.1:8080"));
            Assert.assertTrue(recorded.get(2).contains("--record"));

            String replay = handler.handle(new ExtensionCommandRequest("da", "session replay s-1 cases/erp.yaml --on-failure ai-heal"));
            Assert.assertTrue(replay, replay.contains("3 replayed (0-token)"));

            String unknown = handler.handle(new ExtensionCommandRequest("da", "bogus"));
            Assert.assertTrue(unknown, unknown.contains("\"error\":\"unknown_subcommand\""));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void bundledTemplatesListShowInitAndRespectOverwriteGuard() throws Exception {
        ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension()).enable("do-anything");
        ExtensionCommandHandler handler = registry.snapshot().getCommandHandlers().get("da");
        Assert.assertNotNull(handler);

        String listOut = handler.handle(new ExtensionCommandRequest("da", "template list"));
        Assert.assertTrue(listOut, listOut.contains("4 bundled 0-token RPA templates"));
        Assert.assertTrue(listOut, listOut.contains("web-data-extract"));
        Assert.assertTrue(listOut, listOut.contains("web-form-batch-fill"));
        Assert.assertTrue(listOut, listOut.contains("daily-cross-layer-inspection"));
        Assert.assertTrue(listOut, listOut.contains("desktop-visual-client"));

        for (DoAnythingTemplates.TemplateSpec spec : DoAnythingTemplates.catalog()) {
            String yaml = DoAnythingTemplates.loadRawYaml(spec);
            Assert.assertNotNull("Template YAML missing: " + spec.id, yaml);
            Assert.assertTrue("Template must declare steps: " + spec.id, yaml.contains("steps:"));
            for (String envVar : spec.requiredEnvVars) {
                Assert.assertTrue("Template " + spec.id + " must reference ${env:" + envVar + "}",
                        yaml.contains("${env:" + envVar + "}"));
            }
            String showOut = handler.handle(new ExtensionCommandRequest("da", "template show " + spec.id));
            Assert.assertTrue(showOut, showOut.contains("[do-anything template] " + spec.id));
            Assert.assertTrue(showOut, showOut.contains("steps:"));
        }

        File tmpDir = File.createTempFile("da-tpl-test", "");
        Assert.assertTrue(tmpDir.delete());
        Assert.assertTrue(tmpDir.mkdirs());
        File outFile = new File(tmpDir, "cases/daily.yaml");
        try {
            String initOut = handler.handle(new ExtensionCommandRequest("da",
                    "template init daily-cross-layer-inspection \"" + outFile.getAbsolutePath() + "\""));
            Assert.assertTrue(initOut, initOut.contains("[do-anything template] CREATED"));
            Assert.assertTrue("Scaffolded YAML should exist", outFile.isFile());

            String existsErr = handler.handle(new ExtensionCommandRequest("da",
                    "template init daily-cross-layer-inspection \"" + outFile.getAbsolutePath() + "\""));
            Assert.assertTrue(existsErr, existsErr.contains("\"error\":\"file_exists\""));

            String forceOut = handler.handle(new ExtensionCommandRequest("da",
                    "template init daily-cross-layer-inspection \"" + outFile.getAbsolutePath() + "\" --force"));
            Assert.assertTrue(forceOut, forceOut.contains("[do-anything template] CREATED"));
        } finally {
            if (outFile.exists()) {
                outFile.delete();
            }
            File parent = outFile.getParentFile();
            if (parent != null && parent.exists()) {
                parent.delete();
            }
            tmpDir.delete();
        }
    }

    @Test
    public void recordSlashCommandForwardsArgumentsAndRendersCard() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"ok\":true,\"case_name\":\"Login Flow\",\"raw_events\":8,\"step_count\":4,"
                                + "\"output_path\":\"cases/login.yaml\",\"required_env_vars\":[\"LOGIN_PASSWORD\"]}",
                        "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension()).enable("do-anything");
            ExtensionCommandHandler handler = registry.snapshot().getCommandHandlers().get("da");
            Assert.assertNotNull(handler);

            String missing = handler.handle(new ExtensionCommandRequest("da", "record"));
            Assert.assertTrue(missing, missing.contains("\"error\":\"missing_source\""));

            String out = handler.handle(new ExtensionCommandRequest("da",
                    "record --url https://app.example.com/login -o cases/login.yaml --name \"Login Flow\""));
            Assert.assertTrue(out, out.contains("[do-anything record] OK · 4 steps (from 8 events)"));
            Assert.assertTrue(out, out.contains("✓ YAML:  cases/login.yaml"));
            Assert.assertTrue(out, out.contains("Secrets: LOGIN_PASSWORD (masked as ${env:...})"));
            Assert.assertEquals(
                    Arrays.asList("da", "--output", "json", "record", "--url", "https://app.example.com/login",
                            "-o", "cases/login.yaml", "--name", "Login Flow"),
                    recorded.get(0));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void runOutputExposesStructuredFieldsAndManifestFixtureHints() throws Exception {
        File tmpDir = File.createTempFile("da-structured-test", "");
        Assert.assertTrue(tmpDir.delete());
        Assert.assertTrue(tmpDir.mkdirs());
        File recordDir = new File(tmpDir, "rec");
        Assert.assertTrue(recordDir.mkdirs());
        try {
            java.io.FileWriter fw = new java.io.FileWriter(new File(recordDir, "manifest.json"), false);
            fw.write("{\"schema_version\":1,\"da_version\":\"0.3.14\",\"allow_ai\":true,\"ai_calls\":0,"
                    + "\"coverage_scope\":\"partial\",\"cases_digest\":\"abc123\",\"exit_code\":1}");
            fw.close();

            final List<List<String>> recorded = new ArrayList<List<String>>();
            DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
                @Override
                public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                    recorded.add(new ArrayList<String>(command));
                    String failJson = "{\"ok\":false,\"summary\":{\"cases\":1,\"cases_passed\":0,\"cases_failed\":1,"
                            + "\"cases_errored\":0,\"steps\":2,\"steps_passed\":1,\"duration_ms\":118},"
                            + "\"cases\":[{\"file\":\"cases/fail.yaml\",\"name\":\"order_verify\",\"status\":\"failed\","
                            + "\"duration_ms\":118,\"bundle\":\".da/bundles/order_verify\","
                            + "\"steps\":[{\"name\":\"create\",\"status\":\"passed\"},"
                            + "{\"name\":\"check_db\",\"status\":\"failed\",\"assertions\":[{\"path\":\"rows[0].status\","
                            + "\"comparison\":\"equals\",\"expected\":\"paid\",\"actual\":\"pending\",\"passed\":false}]}]}]}";
                    return DoAnythingClient.ExecResult.ok(1, failJson, "");
                }
            });
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_run");
            ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");

            String out = executor.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"config\":\"da.yaml\",\"project\":\"shop\",\"layer\":[\"api\",\"contract\"],\"jobs\":2,\"bail\":true,"
                            + "\"recordDir\":\"" + escapeJson(recordDir.getAbsolutePath()) + "\","
                            + "\"summaryMd\":\"out/summary.md\"}"));
            Assert.assertTrue(out, out.contains("[do-anything] FAIL"));
            String jsonLine = out.substring(out.indexOf("JSON: ") + 6);
            java.util.Map<String, Object> parsed = DoAnythingJson.parseObjectOrEmpty(jsonLine);
            Assert.assertEquals(Boolean.FALSE, parsed.get("ok"));
            Assert.assertEquals(Long.valueOf(1), parsed.get("exitCode"));
            Assert.assertEquals(Boolean.TRUE, parsed.get("allowAi"));
            Assert.assertEquals("partial", parsed.get("coverageScope"));
            Assert.assertEquals(recordDir.getAbsolutePath().replace('\\', '/') + "/manifest.json",
                    String.valueOf(parsed.get("manifestPath")).replace('\\', '/'));
            Assert.assertEquals(recordDir.getAbsolutePath().replace('\\', '/'),
                    String.valueOf(parsed.get("recordDir")).replace('\\', '/'));
            Assert.assertTrue(String.valueOf(parsed.get("bundles")), String.valueOf(parsed.get("bundles")).contains(".da/bundles/order_verify"));
            List<Object> assertions = DoAnythingJson.asList(parsed.get("assertions"));
            Assert.assertEquals(1, assertions.size());
            java.util.Map<String, Object> row = DoAnythingJson.asMap(assertions.get(0));
            Assert.assertEquals("order_verify", row.get("case"));
            Assert.assertEquals("2 check_db", row.get("step"));
            Assert.assertEquals("rows[0].status", row.get("path"));
            Assert.assertEquals("equals", row.get("comparison"));
            Assert.assertEquals("\"paid\"", row.get("expected"));
            Assert.assertEquals("\"pending\"", row.get("actual"));
            List<Object> hints = DoAnythingJson.asList(parsed.get("hints"));
            Assert.assertEquals(2, hints.size());
            Assert.assertEquals("open_file", DoAnythingJson.asMap(hints.get(0)).get("action"));
            Assert.assertEquals("open_file", DoAnythingJson.asMap(hints.get(1)).get("action"));
            Assert.assertEquals("out/summary.md", parsed.get("summaryMd"));
            Assert.assertTrue(out.contains("Summary: out/summary.md"));
            Assert.assertTrue(recorded.get(0).contains("--allow-ai") == false);
        } finally {
            deleteRecursively(tmpDir);
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void reportBuildEmitsReportPathAndDesktopHints() throws Exception {
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"ok\":true,\"report\":\"out/report.html\",\"cases\":3,\"passed\":3,\"failed\":0,\"errors\":0,\"images_embedded\":4,\"bytes\":15360}",
                        "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_report");
            ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_report");
            String out = executor.execute(new ExtensionToolCall("plugin__do-anything__da_report",
                    "{\"action\":\"build\",\"recordDir\":\"out/rec\",\"outPath\":\"out/report.html\",\"summaryMd\":\"out/summary.md\",\"reportLink\":\"out/report.html\"}"));
            Assert.assertTrue(out, out.contains("[do-anything report] OK"));
            java.util.Map<String, Object> parsed = DoAnythingJson.parseObjectOrEmpty(out.substring(out.indexOf("JSON: ") + 6));
            Assert.assertEquals("out/report.html", parsed.get("report"));
            Assert.assertEquals("out/report.html", parsed.get("reportPath"));
            Assert.assertEquals(Long.valueOf(0), parsed.get("exitCode"));
            List<Object> hints = DoAnythingJson.asList(parsed.get("hints"));
            Assert.assertEquals(2, hints.size());
            Assert.assertEquals("open_in_preview", DoAnythingJson.asMap(hints.get(0)).get("action"));
            Assert.assertEquals("out/report.html", DoAnythingJson.asMap(hints.get(0)).get("path"));
            Assert.assertEquals("open_file", DoAnythingJson.asMap(hints.get(1)).get("action"));
            Assert.assertEquals("out/summary.md", DoAnythingJson.asMap(hints.get(1)).get("path"));
            Assert.assertEquals("out/summary.md", parsed.get("summaryMd"));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void sessionPauseResumeAndListEmitActiveSessionHints() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                if (command.contains("pause")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"session_id\":\"s-42\",\"paused_for_human\":true,\"paused_at_ms\":1,\"paused_reason\":\"human takeover\"}",
                            "");
                }
                if (command.contains("resume")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"session_id\":\"s-42\",\"paused_for_human\":false}", "");
                }
                if (command.contains("list")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"sessions\":[{\"id\":\"s-42\",\"status\":\"active\"}],\"reaped\":[],\"errors\":[]}", "");
                }
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"ok\":true,\"session_id\":\"s-42\",\"errors\":[]}", "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_session");
            ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_session");

            String pauseOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                    "{\"action\":\"pause\",\"sessionId\":\"s-42\",\"reason\":\"human takeover\",\"sessionsDir\":\"tmp/sess\"}"));
            Assert.assertTrue(pauseOut, pauseOut.contains("Session paused for human takeover: human takeover"));
            java.util.Map<String, Object> pauseJson = DoAnythingJson.parseObjectOrEmpty(pauseOut.substring(pauseOut.indexOf("JSON: ") + 6));
            Assert.assertEquals(Boolean.TRUE, pauseJson.get("pausedForHuman"));
            Assert.assertEquals("human takeover", pauseJson.get("pausedReason"));
            Assert.assertEquals("s-42", pauseJson.get("sessionId"));
            Assert.assertEquals(Boolean.TRUE, pauseJson.get("active"));
            Assert.assertEquals("tmp/sess", pauseJson.get("sessionsDir"));
            Assert.assertEquals("open_da_session", DoAnythingJson.asMap(DoAnythingJson.asList(pauseJson.get("hints")).get(0)).get("action"));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "session", "--sessions-dir", "tmp/sess",
                    "pause", "--reason", "human takeover", "--", "s-42"), recorded.get(0));

            String resumeOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                    "{\"action\":\"resume\",\"sessionId\":\"s-42\"}"));
            Assert.assertTrue(resumeOut, resumeOut.contains("Session resumed"));
            java.util.Map<String, Object> resumeJson = DoAnythingJson.parseObjectOrEmpty(resumeOut.substring(resumeOut.indexOf("JSON: ") + 6));
            Assert.assertEquals(Boolean.FALSE, resumeJson.get("pausedForHuman"));
            Assert.assertEquals(Boolean.TRUE, resumeJson.get("active"));

            String listOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_session", "{\"action\":\"list\"}"));
            Assert.assertTrue(listOut, listOut.contains("Active:  1 session(s)"));
            java.util.Map<String, Object> listJson = DoAnythingJson.parseObjectOrEmpty(listOut.substring(listOut.indexOf("JSON: ") + 6));
            Assert.assertEquals(Long.valueOf(1), listJson.get("count"));
            Assert.assertEquals("s-42", DoAnythingJson.asMap(DoAnythingJson.asList(listJson.get("sessions")).get(0)).get("sessionId"));
            Assert.assertEquals("open_da_session", DoAnythingJson.asMap(DoAnythingJson.asList(listJson.get("hints")).get(0)).get("action"));

            String stopOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                    "{\"action\":\"stop\",\"sessionId\":\"s-42\"}"));
            java.util.Map<String, Object> stopJson = DoAnythingJson.parseObjectOrEmpty(stopOut.substring(stopOut.indexOf("JSON: ") + 6));
            Assert.assertEquals(Boolean.FALSE, stopJson.get("active"));
            Assert.assertTrue(DoAnythingJson.asList(stopJson.get("hints")).isEmpty());
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void outputsRedactSecretsFromArgumentsAndEnvReferences() throws Exception {
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                return DoAnythingClient.ExecResult.ok(1,
                        "{\"ok\":false,\"summary\":{\"cases\":1,\"cases_passed\":0,\"cases_failed\":1,\"cases_errored\":0,\"steps\":1,\"steps_passed\":0,\"duration_ms\":5},"
                                + "\"cases\":[{\"file\":\"cases/login.yaml\",\"name\":\"login\",\"status\":\"failed\",\"duration_ms\":5,"
                                + "\"steps\":[{\"name\":\"login\",\"status\":\"failed\",\"assertions\":[{\"path\":\"$.body.token\","
                                + "\"comparison\":\"equals\",\"expected\":\"tok-SUPERSECRET-123\",\"actual\":\"WpSecretValue9\",\"passed\":false}]}]}]}",
                        "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_run");
            ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");
            String out = executor.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"target\":\"cases/login.yaml\",\"vars\":{\"apiToken\":\"tok-SUPERSECRET-123\",\"password\":\"WpSecretValue9\"}}"));
            Assert.assertFalse("Secret argument values must be redacted", out.contains("tok-SUPERSECRET-123"));
            Assert.assertFalse("Secret argument values must be redacted", out.contains("WpSecretValue9"));
            Assert.assertTrue(out, out.contains("***"));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void listVarsAndSlashVarsRedactSecretsInBothViewsAndJsonTrailer() throws Exception {
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                return DoAnythingClient.ExecResult.ok(1,
                        "{\"ok\":false,\"summary\":{\"cases\":1,\"cases_passed\":0,\"cases_failed\":1,\"cases_errored\":0,\"steps\":1,\"steps_passed\":0,\"duration_ms\":5},"
                                + "\"cases\":[{\"file\":\"cases/login.yaml\",\"name\":\"login\",\"status\":\"failed\",\"duration_ms\":5,"
                                + "\"steps\":[{\"name\":\"login\",\"status\":\"failed\",\"assertions\":[{\"path\":\"$.body.password\","
                                + "\"comparison\":\"equals\",\"expected\":\"SUPERSECRETVARVALUE\",\"actual\":\"HUNTER2-SLASH-SECRET\",\"passed\":false}]}]}]}",
                        "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension()).enable("do-anything")
                    .exposeTool("plugin__do-anything__da_run");
            ExtensionToolExecutor runExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");
            ExtensionCommandHandler handler = registry.snapshot().getCommandHandlers().get("da");

            // F1: list-form vars and /da --var must be redacted in both the visual card and the JSON trailer.
            String listVars = runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"target\":\"cases/login.yaml\",\"vars\":[\"password=SUPERSECRETVARVALUE\"]}"));
            Assert.assertFalse("F1: list-form vars secret must be redacted: " + listVars, listVars.contains("SUPERSECRETVARVALUE"));
            Assert.assertTrue(listVars, listVars.contains("***"));

            String slashVars = handler.handle(new ExtensionCommandRequest("da",
                    "run cases/login.yaml --var password=HUNTER2-SLASH-SECRET"));
            Assert.assertFalse("F1: slash --var secret must be redacted: " + slashVars, slashVars.contains("HUNTER2-SLASH-SECRET"));
            Assert.assertTrue(slashVars, slashVars.contains("***"));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void sessionReplayListVarsRedactSecrets() throws Exception {
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"ok\":true,\"session_id\":\"s-42\",\"case_name\":\"erp_sync\",\"replayed_steps\":2,\"healed_steps\":0,"
                                + "\"session_alive\":true,\"saved_vars\":{\"note\":\"REPLAY-SECRET-TOKEN-9\"}}", "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension()).enable("do-anything")
                    .exposeTool("plugin__do-anything__da_session");
            ExtensionToolExecutor sessionExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_session");
            String out = sessionExec.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                    "{\"action\":\"replay\",\"sessionId\":\"s-42\",\"casePath\":\"cases/erp.yaml\",\"vars\":[\"apiToken=REPLAY-SECRET-TOKEN-9\"]}"));
            Assert.assertFalse("F1: replay list-form vars secret must be redacted: " + out, out.contains("REPLAY-SECRET-TOKEN-9"));
            Assert.assertTrue(out, out.contains("***"));
            java.util.Map<String, Object> parsed = DoAnythingJson.parseObjectOrEmpty(out.substring(out.indexOf("JSON: ") + 6));
            Assert.assertEquals(Boolean.TRUE, parsed.get("sessionAlive"));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void redactionPreservesJsonTrailerStructureForSecretEqualLiterals() throws Exception {
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"ok\":true,\"summary\":{\"cases\":1,\"cases_passed\":1,\"cases_failed\":0,\"cases_errored\":0,\"steps\":1,\"steps_passed\":1,\"duration_ms\":5},"
                                + "\"cases\":[{\"file\":\"cases/c.yaml\",\"name\":\"password_case\",\"status\":\"passed\",\"duration_ms\":12,"
                                + "\"steps\":[{\"name\":\"check\",\"status\":\"passed\",\"assertions\":[{\"path\":\"$.flag\","
                                + "\"comparison\":\"equals\",\"expected\":\"false\",\"actual\":\"password-val\",\"passed\":false}]}]}]}", "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension()).enable("do-anything")
                    .exposeTool("plugin__do-anything__da_run");
            ExtensionToolExecutor runExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");
            String out = runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"target\":\"cases/c.yaml\",\"vars\":{\"password\":\"false\"}}"));
            String trailer = out.substring(out.indexOf("JSON: ") + 6);
            java.util.Map<String, Object> parsed = DoAnythingJson.tryParseObject(trailer);
            Assert.assertNotNull("F2: JSON trailer must stay valid after redaction: " + trailer, parsed);
            Assert.assertEquals(Boolean.TRUE, parsed.get("ok"));
            Assert.assertEquals(Long.valueOf(0), parsed.get("exitCode"));
            Assert.assertEquals("run", parsed.get("mode"));
            Assert.assertEquals(Boolean.FALSE, parsed.get("allowAi"));
            Assert.assertEquals("full", parsed.get("coverageScope"));
            // The human-readable line still masks the secret, while the trailer only masks JSON string values.
            List<Object> assertions = DoAnythingJson.asList(parsed.get("assertions"));
            Assert.assertEquals(1, assertions.size());
            Assert.assertEquals("\"***\"", DoAnythingJson.asMap(assertions.get(0)).get("expected"));
            Assert.assertEquals("\"password-val\"", DoAnythingJson.asMap(assertions.get(0)).get("actual"));
            Assert.assertFalse("F2: secret literal must be gone from the trailer", trailer.contains("\"false\""));
            Assert.assertTrue("F2: trailer literals must not be rewritten: " + trailer, trailer.contains("\"allowAi\":false"));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void assertionsCompleteBeyondVisibleCaseLimitAndBundleHintsEmitWithoutRecordDir() throws Exception {
        StringBuilder casesJson = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            if (i > 0) {
                casesJson.append(',');
            }
            casesJson.append("{\"file\":\"cases/c").append(i).append(".yaml\",\"name\":\"case").append(i)
                    .append("\",\"status\":\"failed\",\"duration_ms\":1,\"bundle\":\".da/failures/1/").append(i).append("-case").append(i)
                    .append("\",\"steps\":[{\"name\":\"check\",\"status\":\"failed\",\"assertions\":[{\"path\":\"$.size\",")
                    .append("\"comparison\":\"equals\",\"expected\":").append(i).append(",\"actual\":99,\"passed\":false}]}]}");
        }
        final String failJson = "{\"ok\":false,\"summary\":{\"cases\":12,\"cases_passed\":0,\"cases_failed\":12,"
                + "\"cases_errored\":0,\"steps\":12,\"steps_passed\":0,\"duration_ms\":12},\"cases\":[" + casesJson + "]}";
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                return DoAnythingClient.ExecResult.ok(1, failJson, "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension()).enable("do-anything")
                    .exposeTool("plugin__do-anything__da_run");
            ExtensionToolExecutor runExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");
            String out = runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"target\":\"cases\",\"noBundle\":true}"));
            java.util.Map<String, Object> parsed = DoAnythingJson.parseObjectOrEmpty(out.substring(out.indexOf("JSON: ") + 6));
            List<Object> assertions = DoAnythingJson.asList(parsed.get("assertions"));
            Assert.assertEquals("F3: all 12 failing assertion rows must be emitted", 12, assertions.size());
            Assert.assertEquals("case11", DoAnythingJson.asMap(assertions.get(11)).get("case"));
            Assert.assertEquals("1 check", DoAnythingJson.asMap(assertions.get(11)).get("step"));
            Assert.assertTrue(out, out.contains("... +4 more cases"));
            List<Object> bundles = DoAnythingJson.asList(parsed.get("bundles"));
            Assert.assertEquals(12, bundles.size());
            Assert.assertTrue("--no-bundle must be forwarded verbatim", recorded.get(0).contains("--no-bundle"));
            Assert.assertFalse("recordDir was not requested", recorded.get(0).contains("--record"));
            List<Object> hints = DoAnythingJson.asList(parsed.get("hints"));
            Assert.assertEquals("F5: bundle hints must be emitted without recordDir", 12, hints.size());
            Assert.assertEquals("open_file", DoAnythingJson.asMap(hints.get(0)).get("action"));
            Assert.assertEquals(".da/failures/1/0-case0", DoAnythingJson.asMap(hints.get(0)).get("path"));
            Assert.assertEquals("open_file", DoAnythingJson.asMap(hints.get(11)).get("action"));
            Assert.assertEquals(".da/failures/1/11-case11", DoAnythingJson.asMap(hints.get(11)).get("path"));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void slashCommandForwardsNewSelectorsAndGuardsAllowWeaken() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                if (command.contains("lint")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"files\":1,\"cases\":[{}],\"errors\":[]}", "");
                }
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"ok\":true,\"summary\":{\"cases\":1,\"cases_passed\":1,\"cases_failed\":0,\"cases_errored\":0,\"steps\":1,\"steps_passed\":1,\"duration_ms\":5},\"cases\":[]}",
                        "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension()).enable("do-anything");
            ExtensionCommandHandler handler = registry.snapshot().getCommandHandlers().get("da");

            String run = handler.handle(new ExtensionCommandRequest("da",
                    "run --config da.yaml --project shop --project billing --layer api --layer contract --bail --jobs 2 --summary-md out/summary.md --report-link out/report.html"));
            Assert.assertTrue(run, run.contains("[do-anything] PASS"));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "run", "--config", "da.yaml",
                    "--project", "shop", "--project", "billing",
                    "--layer", "api", "--layer", "contract", "--jobs", "2", "--bail",
                    "--summary-md", "out/summary.md", "--report-link", "out/report.html"), recorded.get(0));

            String unapproved = handler.handle(new ExtensionCommandRequest("da",
                    "lint cases --against base.yaml --allow-weaken \"contract change\""));
            Assert.assertTrue(unapproved, unapproved.contains("\"error\":\"human_approval_required\""));
            Assert.assertEquals(1, recorded.size());

            String refused = handler.handle(new ExtensionCommandRequest("da",
                    "lint cases --against base.yaml --allow-weaken \"contract change\" --human-approved"));
            Assert.assertTrue(refused, refused.contains("\"error\":\"human_approval_required\""));
            Assert.assertEquals("Slash command must never forward --allow-weaken or spawn da", 1, recorded.size());
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void callerControlledArgvValuesCannotInjectDaFlags() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                if (command.contains("lint")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"files\":1,\"cases\":[{}],\"errors\":[]}", "");
                }
                if (command.contains("record")) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"case_name\":\"x\",\"raw_events\":1,\"step_count\":1,\"output_path\":\"x.yaml\"}",
                            "");
                }
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"ok\":true,\"summary\":{\"cases\":1,\"cases_passed\":1,\"cases_failed\":0,\"cases_errored\":0,\"steps\":1,\"steps_passed\":1,\"duration_ms\":5},\"cases\":[]}",
                        "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension()).enable("do-anything")
                    .exposeTool("plugin__do-anything__da_run")
                    .exposeTool("plugin__do-anything__da_lint")
                    .exposeTool("plugin__do-anything__da_session")
                    .exposeTool("plugin__do-anything__da_report");
            ExtensionRuntimeSnapshot snapshot = registry.snapshot();
            ExtensionToolExecutor runExec = snapshot.getToolExecutors().get("plugin__do-anything__da_run");
            ExtensionToolExecutor lintExec = snapshot.getToolExecutors().get("plugin__do-anything__da_lint");
            ExtensionToolExecutor sessionExec = snapshot.getToolExecutors().get("plugin__do-anything__da_session");
            ExtensionToolExecutor reportExec = snapshot.getToolExecutors().get("plugin__do-anything__da_report");
            ExtensionCommandHandler handler = snapshot.getCommandHandlers().get("da");

            // F1 (review): every caller-controlled value that starts with '-' is refused before any spawn.
            String[] lintPayloads = new String[]{
                    "{\"target\":\"--allow-weaken=x\",\"against\":\"base.yaml\"}",
                    "{\"target\":\"--allow-weaken=x\",\"config\":\"da.yaml\",\"against\":\"c.yaml\"}",
                    "{\"target\":\"--plugin=C:/Windows/System32/notepad.exe\",\"config\":\"da.yaml\"}",
                    "{\"target\":\"--trust-config-plugins\",\"config\":\"da.yaml\"}",
                    "{\"target\":\"cases\",\"config\":\"--plugin=x\"}",
                    "{\"target\":\"cases\",\"against\":\"--allow-weaken=x\"}",
                    "{\"target\":\"cases\",\"project\":\"--trust-config-plugins\"}",
                    "{\"target\":\"cases\",\"suite\":[\"--plugin=x\"]}",
                    "{\"target\":\"cases\",\"tag\":\"--allow-weaken=x\"}",
                    "{\"target\":\"cases\",\"vars\":[\"--allow-weaken=x=1\"]}",
                    "{\"target\":\"cases\",\"vars\":{\"--allow-weaken\":\"x\"}}",
                    "{\"target\":\"cases\",\"varsFile\":\"--plugin=x\"}",
                    "{\"target\":\"cases\",\"layer\":\"-x\"}"
            };
            for (String payload : lintPayloads) {
                String out = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint", payload));
                Assert.assertTrue("Must refuse " + payload + " but got: " + out,
                        out.contains("\"error\":\"invalid_option\"") && out.contains("must not begin with '-'"));
            }
            Assert.assertEquals("Refused value injections must never spawn da", 0, recorded.size());

            String[] runPayloads = new String[]{
                    "{\"mode\":\"lint\",\"target\":\"--allow-weaken=x\",\"against\":\"base.yaml\"}",
                    "{\"target\":\"--plugin=C:/Windows/System32/notepad.exe\"}",
                    "{\"target\":\"--allow-weaken=x\"}",
                    "{\"config\":\"da.yaml\",\"recordDir\":\"--plugin=x\"}",
                    "{\"config\":\"da.yaml\",\"summaryMd\":\"--allow-weaken=x\"}",
                    "{\"config\":\"da.yaml\",\"bundleDir\":\"--trust-config-plugins\"}",
                    "{\"config\":\"da.yaml\",\"reportLink\":\"--shareable\"}",
                    "{\"config\":\"da.yaml\",\"allowAi\":true,\"model\":\"--allow-weaken=x\"}"
            };
            for (String payload : runPayloads) {
                String out = runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run", payload));
                Assert.assertTrue("Must refuse " + payload + " but got: " + out,
                        out.contains("\"error\":\"invalid_option\"") && out.contains("must not begin with '-'"));
            }
            Assert.assertEquals("Refused value injections must never spawn da", 0, recorded.size());

            String[] sessionPayloads = new String[]{
                    "{\"action\":\"snapshot\",\"sessionId\":\"--allow-weaken=x\"}",
                    "{\"action\":\"replay\",\"sessionId\":\"s-1\",\"casePath\":\"--plugin=x\"}",
                    "{\"action\":\"step\",\"sessionId\":\"s-1\",\"step\":\"--allow-weaken=x\"}",
                    "{\"action\":\"pause\",\"sessionId\":\"s-1\",\"reason\":\"--plugin=x\"}",
                    "{\"action\":\"start\",\"sessionsDir\":\"--trust-config-plugins\"}",
                    "{\"action\":\"start\",\"model\":\"--allow-ai\"}"
            };
            for (String payload : sessionPayloads) {
                String out = sessionExec.execute(new ExtensionToolCall("plugin__do-anything__da_session", payload));
                Assert.assertTrue("Must refuse " + payload + " but got: " + out,
                        out.contains("\"error\":\"invalid_option\"") && out.contains("must not begin with '-'"));
            }
            Assert.assertEquals("Refused value injections must never spawn da", 0, recorded.size());

            String[] reportPayloads = new String[]{
                    "{\"action\":\"build\",\"recordDir\":\"--plugin=x\"}",
                    "{\"action\":\"build\",\"recordDir\":\"out/rec\",\"outPath\":\"--shareable\"}",
                    "{\"action\":\"compare\",\"baselineDir\":\"out/a\",\"recordDir\":\"--plugin=x\"}"
            };
            for (String payload : reportPayloads) {
                String out = reportExec.execute(new ExtensionToolCall("plugin__do-anything__da_report", payload));
                Assert.assertTrue("Must refuse " + payload + " but got: " + out,
                        out.contains("\"error\":\"invalid_option\"") && out.contains("must not begin with '-'"));
            }
            Assert.assertEquals("Refused value injections must never spawn da", 0, recorded.size());

            // Slash command: positional injection of --allow-weaken in both space and `=` forms, and
            // forwarding of options the plugin never allows (--plugin, --trust-config-plugins).
            String[] slashLint = new String[]{
                    "lint --allow-weaken=x",
                    "lint --allow-weaken=x cases --against base.yaml",
                    "lint cases --against base.yaml --allow-weaken=x",
                    "lint cases --against base.yaml --plugin=x",
                    "lint cases --trust-config-plugins",
                    "run --allow-weaken=x cases",
                    "run cases --plugin=C:/Windows/System32/notepad.exe",
                    "run cases --trust-config-plugins",
                    "lint -- --allow-weaken=x"
            };
            for (String line : slashLint) {
                String out = handler.handle(new ExtensionCommandRequest("da", line));
                boolean isLintWeaken = line.contains("--allow-weaken") && !line.startsWith("run ");
                if (isLintWeaken) {
                    Assert.assertTrue("Slash must refuse " + line + " but got: " + out,
                            out.contains("\"error\":\"human_approval_required\""));
                } else {
                    Assert.assertTrue("Slash must refuse " + line + " but got: " + out,
                            out.contains("\"error\":\"invalid_option\"") || out.contains("\"error\":\"human_approval_required\"")
                                    || out.contains("must not begin with '-'"));
                }
                Assert.assertEquals("Slash injection must never spawn da: " + line, 0, recorded.size());
            }
            String recordPlugin = handler.handle(new ExtensionCommandRequest("da",
                    "record --plugin=C:/Windows/System32/notepad.exe --url https://example.com"));
            Assert.assertTrue(recordPlugin, recordPlugin.contains("\"error\":\"invalid_option\""));
            String recordTrust = handler.handle(new ExtensionCommandRequest("da", "record --trust-config-plugins"));
            Assert.assertTrue(recordTrust, recordTrust.contains("\"error\":\"invalid_option\""));
            String recordHyphenValue = handler.handle(new ExtensionCommandRequest("da", "record --url --plugin=x"));
            Assert.assertTrue(recordHyphenValue, recordHyphenValue.contains("\"error\":\"invalid_option\""));
            Assert.assertEquals("Slash record injections must never spawn da", 0, recorded.size());

            // Blank option values must be refused before spawn: a null argv element would make the
            // real ProcessBuilder runner throw NullPointerException, and `--headless` alone is not a source.
            String[] recordBlankValues = new String[]{
                    "record --url https://example.com --name \"   \"",
                    "record --url \"   \"",
                    "record --desktop-title \"  \"",
                    "record --from-events \" \"",
                    "record --url https://example.com -o \"  \"",
                    "record --url https://example.com --max-events \"  \""
            };
            for (String line : recordBlankValues) {
                String out = handler.handle(new ExtensionCommandRequest("da", line));
                Assert.assertTrue("Blank record value must be refused: " + line + " -> " + out,
                        out.contains("\"error\":\"invalid_option\"") && out.contains("requires a non-empty value"));
            }
            String recordBoolOnly = handler.handle(new ExtensionCommandRequest("da", "record --headless"));
            Assert.assertTrue(recordBoolOnly, recordBoolOnly.contains("\"error\":\"missing_source\""));
            String recordOutOnly = handler.handle(new ExtensionCommandRequest("da", "record -o cases/out.yaml"));
            Assert.assertTrue(recordOutOnly, recordOutOnly.contains("\"error\":\"missing_source\""));
            Assert.assertEquals("Refused/blank record calls must never spawn da", 0, recorded.size());
            // Inline `--flag=value` form: allowlisted options are accepted and split into flag+value,
            // while inline `--plugin=...` stays refused and an inline hyphen value is rejected.
            String recordInlinePlugin = handler.handle(new ExtensionCommandRequest("da",
                    "record --url=https://example.com --plugin=C:/Windows/System32/notepad.exe"));
            Assert.assertTrue(recordInlinePlugin, recordInlinePlugin.contains("\"error\":\"invalid_option\""));
            String recordInlineHyphen = handler.handle(new ExtensionCommandRequest("da",
                    "record --url https://example.com --name=--allow-weaken=x"));
            Assert.assertTrue(recordInlineHyphen, recordInlineHyphen.contains("\"error\":\"invalid_option\"")
                    && recordInlineHyphen.contains("must not begin with '-'"));
            Assert.assertEquals("Inline injection must never spawn da", 0, recorded.size());
            String okRecordInline = handler.handle(new ExtensionCommandRequest("da",
                    "record --url=https://example.com --name=\"Inline Flow\""));
            Assert.assertTrue(okRecordInline, okRecordInline.contains("[do-anything record] OK"));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "record", "--url", "https://example.com",
                    "--name", "Inline Flow"), recorded.get(0));

            // Positive path: a selector call emits options before `--` and the target after it, so the
            // positional slot can never be parsed as a flag.
            String ok = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"cases\",\"against\":\"base.yaml\",\"layer\":[\"api\",\"contract\"]}"));
            Assert.assertTrue(ok, ok.contains("[do-anything lint] OK"));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "lint",
                    "--layer", "api", "--layer", "contract", "--against", "base.yaml", "--", "cases"), recorded.get(1));
            String okRecord = handler.handle(new ExtensionCommandRequest("da",
                    "record --url https://example.com --name \"Login Flow\""));
            Assert.assertTrue(okRecord, okRecord.contains("[do-anything record] OK"));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "record", "--url", "https://example.com",
                    "--name", "Login Flow"), recorded.get(2));
            // da 0.3.15 accepts `record --desktop-live` as a recording source on its own; it is an
            // allowlisted boolean and must still be forwarded rather than refused as missing_source.
            String okDesktopLive = handler.handle(new ExtensionCommandRequest("da", "record --desktop-live"));
            Assert.assertTrue(okDesktopLive, okDesktopLive.contains("[do-anything record] OK"));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "record", "--desktop-live"), recorded.get(3));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void resourcesAndRegistryDescribeSelectorsHintsIsolationAndSafety() throws Exception {
        String skill = readResource("skills/do-anything/SKILL.md");
        String prompt = readResource("prompts/do-anything-automation.md");
        String readme = new String(java.nio.file.Files.readAllBytes(new File("README.md").toPath()), "UTF-8");
        for (String text : new String[]{skill, prompt, readme}) {
            Assert.assertTrue("--config must be documented", text.contains("--config"));
            Assert.assertTrue("--jobs isolation with ${worker_id} must be documented", text.contains("${worker_id}"));
            Assert.assertTrue("--allow-ai opt-in must be documented", text.contains("--allow-ai"));
            Assert.assertTrue("--allow-weaken human approval must be documented", text.contains("--allow-weaken"));
            Assert.assertTrue("WitnessRunner independence must be documented", text.contains("WitnessRunner"));
            Assert.assertTrue("pause/resume takeover must be documented", text.contains("pause"));
            Assert.assertTrue("resume must be documented", text.contains("resume"));
        }
        for (String text : new String[]{skill, prompt}) {
            Assert.assertTrue("open_in_preview hint contract must be documented", text.contains("open_in_preview"));
            Assert.assertTrue("open_da_session hint contract must be documented", text.contains("open_da_session"));
            Assert.assertTrue("ai4j-harness decoupling must be documented", text.contains("ai4j-harness"));
        }
        // L0 -> api,contract -> UI discipline in skill
        Assert.assertTrue(skill.contains("layer: [\"api\", \"contract\"]"));
        Assert.assertTrue(skill.contains("layer: \"ui\"") || skill.contains("--layer ui"));

        File registryFile = new File("../../registry.json");
        if (registryFile.isFile()) {
            String registry = new String(java.nio.file.Files.readAllBytes(registryFile.toPath()), "UTF-8");
            int idx = registry.indexOf("\"id\": \"do-anything\"");
            Assert.assertTrue("do-anything entry present in registry.json", idx >= 0);
            int end = registry.indexOf("\"sourceType\"", idx);
            String entry = registry.substring(idx, end);
            Assert.assertTrue(entry.contains("da_lint"));
            Assert.assertTrue(entry.contains("da_run"));
            Assert.assertTrue(entry.contains("open_in_preview"));
            Assert.assertTrue(entry.contains("open_da_session"));
            Assert.assertTrue(entry.contains("allowAi"));
            Assert.assertTrue(entry.contains("fieldsByTool"));
            Assert.assertTrue(entry.contains("0.3.14, 0.3.15"));
            Assert.assertFalse("Registry must not claim a single verified version range without a real run",
                    entry.contains("\"verifiedCli\": \"0.3.14-0.3.15\""));
        }
        String pom = new String(java.nio.file.Files.readAllBytes(new File("pom.xml").toPath()), "UTF-8");
        Assert.assertFalse("Plugin must never depend on ai4j-harness", pom.contains("ai4j-harness"));
    }

    @Test
    public void realDaCliWhenInstalledMatchesSelectorAndStructuredContract() throws Exception {
        File daBin = new File(System.getenv("DA_BIN") != null && !System.getenv("DA_BIN").trim().isEmpty()
                ? System.getenv("DA_BIN").trim() : "da");
        File defaultInstall = new File(System.getProperty("user.home"), "AppData/Local/Programs/da/da.exe");
        File executable = daBin.isFile() ? daBin : (System.getProperty("os.name", "").toLowerCase().contains("win")
                && defaultInstall.isFile() ? defaultInstall : null);
        if (executable == null) {
            return; // Unverified on hosts without an installed da binary.
        }
        File tmpDir = File.createTempFile("da-real-test", "");
        Assert.assertTrue(tmpDir.delete());
        Assert.assertTrue(tmpDir.mkdirs());
        try {
            java.io.File cases = new File(tmpDir, "cases");
            Assert.assertTrue(cases.mkdirs());
            java.io.FileWriter fw = new java.io.FileWriter(new File(cases, "probe.yaml"), false);
            fw.write("name: probe_case\nproject: demo\nsuite: smoke\nlayer: api\ntags: [fast]\nsteps:\n"
                    + "  - cli.run:\n      command: cmd\n      args: [\"/c\", \"echo ok\"]\n    expect:\n"
                    + "      - path: \"$.exit_code\"\n        equals: 0\n");
            fw.close();
            java.io.FileWriter vw = new java.io.FileWriter(new File(cases, "varprobe.yaml"), false);
            vw.write("name: var_probe\nvars:\n  password: \"default-value\"\nsteps:\n"
                    + "  - cli.run:\n      command: cmd\n      args: [\"/c\", \"echo ${password}\"]\n    expect:\n"
                    + "      - path: \"$.stdout\"\n        equals: \"wrong-value\"\n");
            vw.close();
            java.io.FileWriter cfg = new java.io.FileWriter(new File(tmpDir, "da.yaml"), false);
            cfg.write("version: 1\nprojects:\n  demo:\n    paths:\n      - cases\n    layer: api\n");
            cfg.close();
            String oldProp = System.getProperty(DoAnythingClient.BIN_PROP);
            System.setProperty(DoAnythingClient.BIN_PROP, executable.getAbsolutePath());
            try {
                ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                        .enable("do-anything")
                        .exposeTool("plugin__do-anything__da_run")
                        .exposeTool("plugin__do-anything__da_lint")
                        .exposeTool("plugin__do-anything__da_report")
                        .exposeTool("plugin__do-anything__da_session");
                ExtensionToolExecutor runExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");
                ExtensionToolExecutor lintExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_lint");
                ExtensionToolExecutor reportExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_report");
                File recordDir = new File(tmpDir, "rec");
                File summary = new File(tmpDir, "summary.md");
                String runOut = runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                        "{\"workDir\":\"" + escapeJson(tmpDir.getAbsolutePath()) + "\",\"config\":\"da.yaml\","
                                + "\"project\":\"demo\",\"suite\":\"smoke\",\"layer\":\"api\",\"tag\":\"fast\","
                                + "\"skipTag\":\"slow\",\"jobs\":2,\"bail\":true,"
                                + "\"recordDir\":\"" + escapeJson(recordDir.getAbsolutePath()) + "\","
                                + "\"summaryMd\":\"" + escapeJson(summary.getAbsolutePath()) + "\","
                                + "\"reportLink\":\"out/report.html\"}"));
                Assert.assertTrue(runOut, runOut.contains("[do-anything] PASS"));
                java.util.Map<String, Object> runJson = DoAnythingJson.parseObjectOrEmpty(runOut.substring(runOut.indexOf("JSON: ") + 6));
                Assert.assertEquals(Boolean.TRUE, runJson.get("ok"));
                Assert.assertEquals(Long.valueOf(0), runJson.get("exitCode"));
                Assert.assertEquals(Boolean.FALSE, runJson.get("allowAi"));
                Assert.assertEquals("partial", runJson.get("coverageScope"));
                Assert.assertTrue("summary file must exist", summary.isFile());
                Assert.assertFalse("No implicit --allow-ai", runJson.toString().contains("allowAi\":true"));

                String lintOut = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                        "{\"workDir\":\"" + escapeJson(tmpDir.getAbsolutePath()) + "\","
                                + "\"config\":\"da.yaml\",\"project\":\"demo\",\"against\":\"cases\"}"));
                Assert.assertTrue(lintOut, lintOut.contains("[do-anything lint] OK"));

                String mixedOut = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                        "{\"workDir\":\"" + escapeJson(tmpDir.getAbsolutePath()) + "\",\"target\":\"cases\","
                                + "\"config\":\"da.yaml\",\"project\":\"demo\"}"));
                Assert.assertTrue("da rejects mixing positional target with --config; plugin must surface exitCode 2: " + mixedOut,
                        mixedOut.contains("\"exitCode\":2"));

                String reportOut = reportExec.execute(new ExtensionToolCall("plugin__do-anything__da_report",
                        "{\"action\":\"build\",\"workDir\":\"" + escapeJson(tmpDir.getAbsolutePath()) + "\","
                                + "\"recordDir\":\"" + escapeJson(recordDir.getAbsolutePath()) + "\","
                                + "\"outPath\":\"" + escapeJson(new File(tmpDir, "report.html").getAbsolutePath()) + "\"}"));
                Assert.assertTrue(reportOut, reportOut.contains("[do-anything report] OK"));
                Assert.assertTrue(reportOut, reportOut.contains("open_in_preview"));

                // F1 real-CLI probe: da echoes the --var value in args/actual; the plugin must mask it.
                String varOut = runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                        "{\"workDir\":\"" + escapeJson(tmpDir.getAbsolutePath()) + "\","
                                + "\"target\":\"cases/varprobe.yaml\",\"vars\":[\"password=REAL-SECRET-VAR-7\"]}"));
                Assert.assertTrue(varOut, varOut.contains("[do-anything] FAIL"));
                Assert.assertFalse("F1: real da --var echo must be redacted: " + varOut, varOut.contains("REAL-SECRET-VAR-7"));
                Assert.assertTrue(varOut, varOut.contains("***"));
                java.util.Map<String, Object> varJson = DoAnythingJson.tryParseObject(varOut.substring(varOut.indexOf("JSON: ") + 6));
                Assert.assertNotNull("F1: redacted real trailer must stay parseable: " + varOut, varJson);
                Assert.assertEquals(Boolean.FALSE, varJson.get("ok"));

                // F4 real-CLI probe: `da session start` returns session_id and the plugin marks it active with a hint.
                ExtensionToolExecutor sessionExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_session");
                Assert.assertNotNull(sessionExec);
                String startOut = sessionExec.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                        "{\"action\":\"start\",\"workDir\":\"" + escapeJson(tmpDir.getAbsolutePath()) + "\"}"));
                Assert.assertTrue(startOut, startOut.contains("[do-anything session] OK · start"));
                java.util.Map<String, Object> startJson = DoAnythingJson.parseObjectOrEmpty(startOut.substring(startOut.indexOf("JSON: ") + 6));
                Assert.assertEquals(Boolean.TRUE, startJson.get("active"));
                Assert.assertNotNull(startJson.get("sessionId"));
                Assert.assertEquals("open_da_session", DoAnythingJson.asMap(DoAnythingJson.asList(startJson.get("hints")).get(0)).get("action"));
            } finally {
                if (oldProp == null) {
                    System.clearProperty(DoAnythingClient.BIN_PROP);
                } else {
                    System.setProperty(DoAnythingClient.BIN_PROP, oldProp);
                }
            }
        } finally {
            deleteRecursively(tmpDir);
        }
    }

    @Test
    public void packagedJarLoadsThroughSdkIsolatedExtensionLoader() throws Exception {
        File jar = new File("target/ai4j-plugin-do-anything-1.0.0.jar");
        if (!jar.isFile()) {
            return; // Unverified unless `mvn package` ran first.
        }
        ClassLoader parent = DoAnythingExtensionTest.class.getClassLoader();
        Class<?> loaderClass = null;
        try {
            loaderClass = Class.forName("io.github.lnyocly.ai4j.extension.IsolatedExtensionLoader", true, parent);
        } catch (ClassNotFoundException ignored) {
            return; // Extension API version without IsolatedExtensionLoader.
        }
        Object loader = loaderClass.getConstructor(java.util.List.class)
                .newInstance(java.util.Collections.singletonList(jar.toPath()));
        try {
            List<?> loaded = (List<?>) loaderClass.getMethod("load").invoke(loader);
            Assert.assertEquals(1, loaded.size());
            Object ext = loaded.get(0);
            Assert.assertEquals("io.github.lnyocly.ai4j.plugin.doanything.DoAnythingExtension", ext.getClass().getName());
            Object manifest = ext.getClass().getMethod("manifest").invoke(ext);
            Assert.assertEquals("do-anything", manifest.getClass().getMethod("getId").invoke(manifest));
            ExtensionRegistry registry = ExtensionRegistry.of((Ai4jExtension) ext)
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_run")
                    .exposeTool("plugin__do-anything__da_lint")
                    .exposeTool("plugin__do-anything__da_session")
                    .exposeTool("plugin__do-anything__da_report");
            ExtensionRuntimeSnapshot snapshot = registry.snapshot();
            Assert.assertNotNull(snapshot.getToolExecutors().get("plugin__do-anything__da_lint"));
            Assert.assertNotNull(snapshot.getToolExecutors().get("plugin__do-anything__da_run"));
            Assert.assertNotNull(snapshot.getToolExecutors().get("plugin__do-anything__da_session"));
            Assert.assertNotNull(snapshot.getToolExecutors().get("plugin__do-anything__da_report"));
            Assert.assertNotNull(snapshot.getCommandHandlers().get("da"));
            Assert.assertEquals(1, snapshot.getSkills().size());
            Assert.assertEquals(1, snapshot.getPrompts().size());
            ExtensionValidationReport report = ExtensionValidator.validate(registry, "do-anything");
            Assert.assertTrue(report.getIssues().toString(), report.isValid());
        } finally {
            loaderClass.getMethod("close").invoke(loader);
        }
    }

    @Test
    public void lintAndSchemaTrailersAlwaysExposeAllowAiAndCoverageScope() throws Exception {
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                if (command.contains("schema")) {
                    return DoAnythingClient.ExecResult.ok(0, "{\"$defs\":{\"http.request\":{},\"cli.run\":{}}}", "");
                }
                return DoAnythingClient.ExecResult.ok(0,
                        "{\"ok\":true,\"files\":1,\"cases\":[{}],\"errors\":[],\"warnings\":[]}", "");
            }
        });
        try {
            ExtensionRegistry registry = ExtensionRegistry.of(new DoAnythingExtension())
                    .enable("do-anything")
                    .exposeTool("plugin__do-anything__da_lint")
                    .exposeTool("plugin__do-anything__da_run");
            ExtensionToolExecutor lintExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_lint");
            ExtensionToolExecutor runExec = registry.snapshot().getToolExecutors().get("plugin__do-anything__da_run");

            String lintFull = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint", "{\"target\":\"cases\"}"));
            java.util.Map<String, Object> fullJson = DoAnythingJson.parseObjectOrEmpty(lintFull.substring(lintFull.indexOf("JSON: ") + 6));
            Assert.assertEquals(Boolean.FALSE, fullJson.get("allowAi"));
            Assert.assertEquals("full", fullJson.get("coverageScope"));

            String lintPartial = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"cases\",\"layer\":[\"api\",\"contract\"]}"));
            java.util.Map<String, Object> partialJson = DoAnythingJson.parseObjectOrEmpty(lintPartial.substring(lintPartial.indexOf("JSON: ") + 6));
            Assert.assertEquals("partial", partialJson.get("coverageScope"));

            String schema = runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run", "{\"mode\":\"schema\"}"));
            java.util.Map<String, Object> schemaJson = DoAnythingJson.parseObjectOrEmpty(schema.substring(schema.indexOf("JSON: ") + 6));
            Assert.assertEquals(Boolean.FALSE, schemaJson.get("allowAi"));
            Assert.assertEquals("full", schemaJson.get("coverageScope"));
            Assert.assertEquals(Long.valueOf(0), schemaJson.get("exitCode"));
        } finally {
            DoAnythingClient.resetCommandRunnerForTest();
        }
    }

    @Test
    public void toolSchemasExposeSelectorAndGuardProperties() throws Exception {
        String raw = DoAnythingExtension.runToolSpec().getInputSchema();
        for (String field : new String[]{"config", "project", "suite", "layer", "tag", "skipTag", "jobs", "bail",
                "summaryMd", "reportLink", "allowAi", "against", "allowWeaken", "model"}) {
            Assert.assertTrue("run schema missing " + field, raw.contains("\"" + field + "\":"));
        }
        Assert.assertFalse("F6: tools must not advertise a caller-supplied humanApproved flag", raw.contains("\"humanApproved\""));
        String lintRaw = DoAnythingExtension.lintToolSpec().getInputSchema();
        for (String field : new String[]{"target", "config", "project", "suite", "layer", "tag", "skipTag",
                "against", "allowWeaken", "vars", "varsFile"}) {
            Assert.assertTrue("lint schema missing " + field, lintRaw.contains("\"" + field + "\":"));
        }
        Assert.assertFalse("F6: lint schema must not advertise a caller-supplied humanApproved flag", lintRaw.contains("\"humanApproved\""));
        String reportRaw = DoAnythingExtension.reportToolSpec().getInputSchema();
        Assert.assertTrue(reportRaw.contains("\"summaryMd\":"));
        Assert.assertTrue(reportRaw.contains("\"reportLink\":"));
        Assert.assertTrue(raw.contains("\"minimum\":1"));
    }

    private static String readResource(String path) throws Exception {
        java.io.InputStream in = DoAnythingExtensionTest.class.getClassLoader().getResourceAsStream(path);
        Assert.assertNotNull("Missing resource " + path, in);
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }

    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        file.delete();
    }
}
