package io.github.lnyocly.ai4j.plugin.tavilysearch;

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
 * Official AI4J extension plugin integrating Tavily AI Search ({@code https://api.tavily.com/search}).
 */
public final class TavilySearchExtension implements Ai4jExtension {

    public static final String EXTENSION_ID = "tavily-search";
    public static final String TOOL_NAME = "tavily_web_search";
    public static final String COMMAND_NAME = "tavily-search";
    public static final String SKILL_NAME = "tavily-search";
    public static final String PROMPT_NAME = "tavily-search-answer";
    public static final String API_KEY_ENV = "TAVILY_API_KEY";
    public static final String DEFAULT_ENDPOINT = "https://api.tavily.com/search";
    private static final String VERSION = "1.0.0";

    @Override
    public ExtensionManifest manifest() {
        return ExtensionManifest.builder()
                .id(EXTENSION_ID)
                .name("Tavily Search")
                .version(VERSION)
                .vendor("LnYo-Cly")
                .capability(ExtensionCapability.TOOL)
                .capability(ExtensionCapability.COMMAND)
                .capability(ExtensionCapability.SKILL)
                .capability(ExtensionCapability.PROMPT)
                .permission("network:api.tavily.com")
                .configPrefix("ai4j.extensions.tavily-search")
                .build();
    }

    @Override
    public void apply(ExtensionContext context) {
        context.tools().register(toolSpec(), new ExtensionToolExecutor() {
            @Override
            public String execute(ExtensionToolCall call) {
                return TavilySearchClient.search(call == null ? null : call.getArguments());
            }
        });

        context.commands().register(commandSpec(), new ExtensionCommandHandler() {
            @Override
            public String handle(ExtensionCommandRequest request) {
                String raw = request == null ? null : request.getArguments();
                return TavilySearchClient.search(TavilySearchClient.queryOnlyArguments(raw));
            }
        });

        context.skills().register(ExtensionSkillResource.builder()
                .name(SKILL_NAME)
                .description("Search web and news sources via Tavily AI Search.")
                .resourcePath("skills/tavily-search/SKILL.md")
                .build());

        context.prompts().register(ExtensionPromptResource.builder()
                .name(PROMPT_NAME)
                .description("Prompt template for grounded answers from Tavily search results.")
                .resourcePath("prompts/tavily-search-answer.md")
                .build());
    }

    public static ExtensionToolSpec toolSpec() {
        return ExtensionToolSpec.builder()
                .name(TOOL_NAME)
                .description("Search the web via Tavily AI Search and return structured results with titles, URLs, and extracted content.")
                .inputSchema("{\"type\":\"object\",\"properties\":{"
                        + "\"query\":{\"type\":\"string\",\"description\":\"The web search query\"},"
                        + "\"maxResults\":{\"type\":\"integer\",\"description\":\"Number of results to return (1-10, default 5)\"},"
                        + "\"searchDepth\":{\"type\":\"string\",\"description\":\"Optional search depth: basic or advanced\"},"
                        + "\"topic\":{\"type\":\"string\",\"description\":\"Optional topic: general or news\"}"
                        + "},\"required\":[\"query\"]}")
                .build();
    }

    public static ExtensionCommandSpec commandSpec() {
        return ExtensionCommandSpec.builder()
                .name(COMMAND_NAME)
                .description("Run a Tavily web search from CLI arguments.")
                .usage("/tavily-search <query>")
                .build();
    }
}
