package io.github.lnyocly.ai4j.plugin.jinareader;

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
 * Official AI4J extension plugin converting web pages to clean Markdown via Jina Reader (r.jina.ai).
 * Works keyless out of the box; optional {@code JINA_API_KEY} raises rate limits.
 */
public final class JinaReaderExtension implements Ai4jExtension {

    public static final String EXTENSION_ID = "jina-reader";
    public static final String TOOL_NAME = "jina_read_url";
    public static final String COMMAND_NAME = "jina-read";
    public static final String SKILL_NAME = "jina-reader";
    public static final String PROMPT_NAME = "jina-reader-summary";
    public static final String API_KEY_ENV = "JINA_API_KEY";
    public static final String DEFAULT_BASE_URL = "https://r.jina.ai/";
    private static final String VERSION = "1.0.0";

    @Override
    public ExtensionManifest manifest() {
        return ExtensionManifest.builder()
                .id(EXTENSION_ID)
                .name("Jina Reader")
                .version(VERSION)
                .vendor("LnYo-Cly")
                .capability(ExtensionCapability.TOOL)
                .capability(ExtensionCapability.COMMAND)
                .capability(ExtensionCapability.SKILL)
                .capability(ExtensionCapability.PROMPT)
                .permission("network:r.jina.ai")
                .configPrefix("ai4j.extensions.jina-reader")
                .build();
    }

    @Override
    public void apply(ExtensionContext context) {
        context.tools().register(toolSpec(), new ExtensionToolExecutor() {
            @Override
            public String execute(ExtensionToolCall call) {
                return JinaReaderClient.readUrl(call == null ? null : call.getArguments());
            }
        });

        context.commands().register(commandSpec(), new ExtensionCommandHandler() {
            @Override
            public String handle(ExtensionCommandRequest request) {
                String raw = request == null ? null : request.getArguments();
                return JinaReaderClient.readUrl(JinaReaderClient.urlOnlyArguments(raw));
            }
        });

        context.skills().register(ExtensionSkillResource.builder()
                .name(SKILL_NAME)
                .description("Fetch web pages as clean LLM-friendly Markdown via Jina Reader.")
                .resourcePath("skills/jina-reader/SKILL.md")
                .build());

        context.prompts().register(ExtensionPromptResource.builder()
                .name(PROMPT_NAME)
                .description("Prompt template for summarizing web pages fetched with Jina Reader.")
                .resourcePath("prompts/jina-reader-summary.md")
                .build());
    }

    public static ExtensionToolSpec toolSpec() {
        return ExtensionToolSpec.builder()
                .name(TOOL_NAME)
                .description("Fetch a public http/https web page and return clean LLM-friendly Markdown via Jina Reader.")
                .inputSchema("{\"type\":\"object\",\"properties\":{"
                        + "\"url\":{\"type\":\"string\",\"description\":\"The public http:// or https:// URL to read\"},"
                        + "\"maxChars\":{\"type\":\"integer\",\"description\":\"Optional maximum characters to return (500-60000, default 16000)\"}"
                        + "},\"required\":[\"url\"]}")
                .build();
    }

    public static ExtensionCommandSpec commandSpec() {
        return ExtensionCommandSpec.builder()
                .name(COMMAND_NAME)
                .description("Fetch a web page as clean Markdown via Jina Reader.")
                .usage("/jina-read <url>")
                .build();
    }
}
