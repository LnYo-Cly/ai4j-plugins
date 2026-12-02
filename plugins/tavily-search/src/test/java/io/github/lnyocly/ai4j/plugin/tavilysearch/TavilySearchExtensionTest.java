package io.github.lnyocly.ai4j.plugin.tavilysearch;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import io.github.lnyocly.ai4j.extension.ExtensionCapability;
import io.github.lnyocly.ai4j.extension.ExtensionManifest;
import io.github.lnyocly.ai4j.extension.ExtensionRegistry;
import io.github.lnyocly.ai4j.extension.tool.ExtensionToolCall;
import io.github.lnyocly.ai4j.extension.tool.ExtensionToolExecutor;
import io.github.lnyocly.ai4j.extension.validation.ExtensionValidationReport;
import io.github.lnyocly.ai4j.extension.validation.ExtensionValidator;
import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.Charset;

public class TavilySearchExtensionTest {

    @Test
    public void manifestAndContractAreValid() {
        TavilySearchExtension ext = new TavilySearchExtension();
        ExtensionManifest manifest = ext.manifest();
        Assert.assertEquals("tavily-search", manifest.getId());
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.TOOL));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.COMMAND));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.SKILL));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.PROMPT));

        ExtensionValidationReport report = ExtensionValidator.validate(ExtensionRegistry.of(ext), "tavily-search");
        Assert.assertTrue(report.getIssues().toString(), report.isValid());
    }

    @Test
    public void handlesMissingQueryAndParsesTavilyPayload() throws Exception {
        ExtensionRegistry registry = ExtensionRegistry.of(new TavilySearchExtension())
                .enable("tavily-search")
                .exposeTool("tavily_web_search");
        ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__tavily-search__tavily_web_search");

        String missing = executor.execute(new ExtensionToolCall("plugin__tavily-search__tavily_web_search", "{}"));
        Assert.assertTrue(missing.contains("\"error\":\"missing_query\""));

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                String mock = "{\"answer\":\"JDK 25 is an LTS release.\",\"results\":[{\"title\":\"JDK 25 Release Notes\",\"url\":\"https://openjdk.org/projects/jdk/25/\",\"content\":\"Project Leyden AOT cache and Compact Object Headers.\"}]}";
                byte[] body = mock.getBytes(Charset.forName("UTF-8"));
                exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(200, body.length);
                OutputStream os = exchange.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.start();
        String prevUrl = System.getProperty("ai4j.extensions.tavily-search.baseUrl");
        String prevKey = System.getProperty("ai4j.extensions.tavily-search.apiKey");
        try {
            System.setProperty("ai4j.extensions.tavily-search.baseUrl", "http://127.0.0.1:" + server.getAddress().getPort() + "/search");
            System.setProperty("ai4j.extensions.tavily-search.apiKey", "tvly-test");
            String res = executor.execute(new ExtensionToolCall("plugin__tavily-search__tavily_web_search", "{\"query\":\"JDK 25\",\"maxResults\":3}"));
            Assert.assertTrue(res.contains("\"type\":\"tavily.web_search.result\""));
            Assert.assertTrue(res.contains("JDK 25 is an LTS release."));
            Assert.assertTrue(res.contains("https://openjdk.org/projects/jdk/25/"));
        } finally {
            restoreProp("ai4j.extensions.tavily-search.baseUrl", prevUrl);
            restoreProp("ai4j.extensions.tavily-search.apiKey", prevKey);
            server.stop(0);
        }
    }

    private static void restoreProp(String key, String prev) {
        if (prev == null) System.clearProperty(key);
        else System.setProperty(key, prev);
    }
}
