package io.github.lnyocly.ai4j.plugin.bochasearch;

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
 * Official AI4J extension plugin integrating Bocha AI Web Search ({@code https://api.bochaai.com/v1/web-search}).
 */
public final class BochaSearchExtension implements Ai4jExtension {

    public static final String EXTENSION_ID = "bocha-search";
    public static final String TOOL_NAME = "bocha_web_search";
    public static final String COMMAND_NAME = "bocha-search";
    public static final String SKILL_NAME = "bocha-search";
    public static final String PROMPT_NAME = "bocha-search-answer";
    public static final String API_KEY_ENV = "BOCHA_API_KEY";
    public static final String DEFAULT_ENDPOINT = "https://api.bochaai.com/v1/web-search";
    private static final String VERSION = "1.0.0";

    @Override
    public ExtensionManifest manifest() {
        return ExtensionManifest.builder()
                .id(EXTENSION_ID)
                .name("Bocha Search (博查搜索)")
                .version(VERSION)
                .vendor("LnYo-Cly")
                .capability(ExtensionCapability.TOOL)
                .capability(ExtensionCapability.COMMAND)
                .capability(ExtensionCapability.SKILL)
                .capability(ExtensionCapability.PROMPT)
                .permission("network:api.bochaai.com")
                .configPrefix("ai4j.extensions.bocha-search")
                .build();
    }

    @Override
    public void apply(ExtensionContext context) {
        context.tools().register(toolSpec(), new ExtensionToolExecutor() {
            @Override
            public String execute(ExtensionToolCall call) {
                return BochaSearchClient.search(call == null ? null : call.getArguments());
            }
        });

        context.commands().register(commandSpec(), new ExtensionCommandHandler() {
            @Override
            public String handle(ExtensionCommandRequest request) {
                String raw = request == null ? null : request.getArguments();
                return BochaSearchClient.search(BochaSearchClient.queryOnlyArguments(raw));
            }
        });

        context.skills().register(ExtensionSkillResource.builder()
                .name(SKILL_NAME)
                .description("Search Chinese and global web content via Bocha AI Web Search.")
                .resourcePath("skills/bocha-search/SKILL.md")
                .build());

        context.prompts().register(ExtensionPromptResource.builder()
                .name(PROMPT_NAME)
                .description("Prompt template for grounded answers from Bocha web search results.")
                .resourcePath("prompts/bocha-search-answer.md")
                .build());
    }

    public static ExtensionToolSpec toolSpec() {
        return ExtensionToolSpec.builder()
                .name(TOOL_NAME)
                .description("Search the web via Bocha AI Web Search (博查搜索) and return structured results with titles, URLs, and snippets.")
                .inputSchema("{\"type\":\"object\",\"properties\":{"
                        + "\"query\":{\"type\":\"string\",\"description\":\"The web search query\"},"
                        + "\"count\":{\"type\":\"integer\",\"description\":\"Number of results to return (1-20, default 5)\"},"
                        + "\"freshness\":{\"type\":\"string\",\"description\":\"Optional freshness filter: noLimit, oneDay, oneWeek, oneMonth, oneYear\"}"
                        + "},\"required\":[\"query\"]}")
                .build();
    }

    public static ExtensionCommandSpec commandSpec() {
        return ExtensionCommandSpec.builder()
                .name(COMMAND_NAME)
                .description("Run a Bocha web search from CLI arguments.")
                .usage("/bocha-search <query>")
                .build();
    }
}
