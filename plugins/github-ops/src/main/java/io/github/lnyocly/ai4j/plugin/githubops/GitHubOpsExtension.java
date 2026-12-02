package io.github.lnyocly.ai4j.plugin.githubops;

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
 * Official AI4J extension plugin for inspecting GitHub repositories, issues, PRs, and releases.
 * Works read-only on public repos without a token; optional {@code GITHUB_TOKEN} raises rate limits and unlocks private repos.
 */
public final class GitHubOpsExtension implements Ai4jExtension {

    public static final String EXTENSION_ID = "github-ops";
    public static final String TOOL_NAME = "github_repo_inspect";
    public static final String COMMAND_NAME = "github-ops";
    public static final String SKILL_NAME = "github-ops";
    public static final String PROMPT_NAME = "github-ops-triage";
    public static final String TOKEN_ENV = "GITHUB_TOKEN";
    public static final String DEFAULT_API_BASE = "https://api.github.com";
    private static final String VERSION = "1.0.0";

    @Override
    public ExtensionManifest manifest() {
        return ExtensionManifest.builder()
                .id(EXTENSION_ID)
                .name("GitHub Ops")
                .version(VERSION)
                .vendor("LnYo-Cly")
                .capability(ExtensionCapability.TOOL)
                .capability(ExtensionCapability.COMMAND)
                .capability(ExtensionCapability.SKILL)
                .capability(ExtensionCapability.PROMPT)
                .permission("network:api.github.com")
                .configPrefix("ai4j.extensions.github-ops")
                .build();
    }

    @Override
    public void apply(ExtensionContext context) {
        context.tools().register(toolSpec(), new ExtensionToolExecutor() {
            @Override
            public String execute(ExtensionToolCall call) {
                return GitHubOpsClient.inspect(call == null ? null : call.getArguments());
            }
        });

        context.commands().register(commandSpec(), new ExtensionCommandHandler() {
            @Override
            public String handle(ExtensionCommandRequest request) {
                String raw = request == null ? null : request.getArguments();
                return GitHubOpsClient.inspect(GitHubOpsClient.commandToArguments(raw));
            }
        });

        context.skills().register(ExtensionSkillResource.builder()
                .name(SKILL_NAME)
                .description("Inspect GitHub repositories, open issues, pull requests, and releases.")
                .resourcePath("skills/github-ops/SKILL.md")
                .build());

        context.prompts().register(ExtensionPromptResource.builder()
                .name(PROMPT_NAME)
                .description("Prompt template for triaging GitHub issues, pull requests, and releases.")
                .resourcePath("prompts/github-ops-triage.md")
                .build());
    }

    public static ExtensionToolSpec toolSpec() {
        return ExtensionToolSpec.builder()
                .name(TOOL_NAME)
                .description("Inspect a GitHub repository's metadata, issues, pull requests, or releases via GitHub REST API.")
                .inputSchema("{\"type\":\"object\",\"properties\":{"
                        + "\"repo\":{\"type\":\"string\",\"description\":\"Repository in owner/name format, e.g. LnYo-Cly/ai4j\"},"
                        + "\"action\":{\"type\":\"string\",\"description\":\"Action: info, issues, pulls, or releases (default info)\"},"
                        + "\"state\":{\"type\":\"string\",\"description\":\"Optional state filter for issues/pulls: open, closed, or all\"},"
                        + "\"limit\":{\"type\":\"integer\",\"description\":\"Maximum items to return (1-20, default 10)\"}"
                        + "},\"required\":[\"repo\"]}")
                .build();
    }

    public static ExtensionCommandSpec commandSpec() {
        return ExtensionCommandSpec.builder()
                .name(COMMAND_NAME)
                .description("Inspect GitHub repository info, issues, pulls, or releases.")
                .usage("/github-ops <owner/repo> [info|issues|pulls|releases]")
                .build();
    }
}
