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
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "run", "cases/pass.yaml",
                    "--var", "env=staging", "--record", "out/rec", "--trace-steps"), recorded.get(0));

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
            Assert.assertFalse("allowAi must remain off by default", recorded.get(0).contains("--allow-ai"));

            String lintOut = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"cases\",\"config\":\"da.yaml\",\"project\":\"shop\",\"layer\":[\"api\",\"contract\"],"
                            + "\"tag\":[\"fast\",\"smoke\"],\"skipTag\":\"slow\"}"));
            Assert.assertTrue(lintOut, lintOut.contains("[do-anything lint] OK"));
            Assert.assertTrue(lintOut, lintOut.contains("\"mode\":\"lint\""));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "lint", "cases", "--config", "da.yaml",
                    "--project", "shop", "--layer", "api", "--layer", "contract",
                    "--tag", "fast", "--tag", "smoke", "--skip-tag", "slow"), recorded.get(1));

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
    public void lintToolsGuardAgainstAndAllowWeakenWithExplicitHumanApproval() throws Exception {
        final List<List<String>> recorded = new ArrayList<List<String>>();
        DoAnythingClient.setCommandRunnerForTest(new DoAnythingClient.CommandRunner() {
            @Override
            public DoAnythingClient.ExecResult run(List<String> command, File workDir, int timeoutSec) {
                recorded.add(new ArrayList<String>(command));
                boolean acknowledged = command.contains("--allow-weaken");
                if (acknowledged) {
                    return DoAnythingClient.ExecResult.ok(0,
                            "{\"ok\":true,\"files\":1,\"cases\":[{\"name\":\"probe_case\"}],\"errors\":[],"
                                    + "\"against\":\"base.yaml\",\"strength_findings\":[{\"kind\":\"matcher_weakened\",\"acknowledged\":true,\"acknowledged_reason\":\"intentional contract update\"}],"
                                    + "\"acknowledged_reason\":\"intentional contract update\"}", "");
                }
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

            String unapproved = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"weak.yaml\",\"against\":\"base.yaml\",\"allowWeaken\":\"intentional contract update\"}"));
            Assert.assertTrue(unapproved, unapproved.contains("\"error\":\"human_approval_required\""));
            Assert.assertTrue("Unapproved allowWeaken must never spawn da", recorded.isEmpty());

            String unapprovedFalse = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"weak.yaml\",\"against\":\"base.yaml\",\"allowWeaken\":\"intentional contract update\",\"humanApproved\":false}"));
            Assert.assertTrue(unapprovedFalse, unapprovedFalse.contains("\"error\":\"human_approval_required\""));
            Assert.assertTrue(recorded.isEmpty());

            String unapprovedRun = runExec.execute(new ExtensionToolCall("plugin__do-anything__da_run",
                    "{\"mode\":\"lint\",\"target\":\"weak.yaml\",\"against\":\"base.yaml\",\"allowWeaken\":\"intentional contract update\"}"));
            Assert.assertTrue(unapprovedRun, unapprovedRun.contains("\"error\":\"human_approval_required\""));
            Assert.assertTrue(recorded.isEmpty());

            String againstOnly = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"weak.yaml\",\"against\":\"base.yaml\"}"));
            Assert.assertTrue(againstOnly, againstOnly.contains("[do-anything lint] INVALID"));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "lint", "weak.yaml", "--against", "base.yaml"), recorded.get(0));

            String approved = lintExec.execute(new ExtensionToolCall("plugin__do-anything__da_lint",
                    "{\"target\":\"weak.yaml\",\"against\":\"base.yaml\",\"allowWeaken\":\"intentional contract update\",\"humanApproved\":true}"));
            Assert.assertTrue(approved, approved.contains("[do-anything lint] OK"));
            Assert.assertTrue(approved, approved.contains("\"acknowledged_reason\":\"intentional contract update\""));
            Assert.assertEquals(Arrays.asList("da", "--output", "json", "lint", "weak.yaml", "--against", "base.yaml",
                    "--allow-weaken", "intentional contract update"), recorded.get(1));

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

            String stepOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                    "{\"action\":\"step\",\"sessionId\":\"s-42\",\"step\":\"cli.run: { cmd: echo hi }\"}"));
            Assert.assertTrue(stepOut, stepOut.contains("✓ cli.run [passed] 7 ms"));
            Assert.assertTrue(stepOut, stepOut.contains("Saved:   token=abc"));
            Assert.assertEquals(
                    Arrays.asList("da", "--output", "json", "session", "step", "s-42", "--step", "cli.run: { cmd: echo hi }"),
                    recorded.get(1));

            String replayOut = executor.execute(new ExtensionToolCall("plugin__do-anything__da_session",
                    "{\"action\":\"replay\",\"sessionId\":\"s-42\",\"casePath\":\"cases/erp.yaml\","
                            + "\"vars\":{\"date\":\"2026-12-06\"},\"fromStep\":1,\"untilStep\":6,"
                            + "\"onFailure\":\"ai-heal\",\"healMaxSteps\":3,\"som\":true,\"model\":\"openai:gpt-4o\"}"));
            Assert.assertTrue(replayOut, replayOut.contains("5 replayed (0-token) · 1 healed · session alive"));
            Assert.assertTrue(replayOut, replayOut.contains("order_id=ORD-9"));
            Assert.assertEquals(
                    Arrays.asList("da", "--output", "json", "session", "replay", "s-42", "cases/erp.yaml",
                            "--var", "date=2026-12-06", "--from-step", "1", "--until-step", "6",
                            "--on-failure", "ai-heal", "--heal-max-steps", "3", "--som", "--model", "openai:gpt-4o"),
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
}
