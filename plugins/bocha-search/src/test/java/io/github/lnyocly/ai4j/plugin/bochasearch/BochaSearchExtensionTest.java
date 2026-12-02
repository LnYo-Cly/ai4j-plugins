package io.github.lnyocly.ai4j.plugin.bochasearch;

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

public class BochaSearchExtensionTest {

    @Test
    public void manifestAndContractAreValid() {
        BochaSearchExtension ext = new BochaSearchExtension();
        ExtensionManifest manifest = ext.manifest();
        Assert.assertEquals("bocha-search", manifest.getId());
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.TOOL));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.COMMAND));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.SKILL));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.PROMPT));

        ExtensionValidationReport report = ExtensionValidator.validate(ExtensionRegistry.of(ext), "bocha-search");
        Assert.assertTrue(report.getIssues().toString(), report.isValid());
    }

    @Test
    public void handlesMissingQueryAndParsesBochaPayload() throws Exception {
        ExtensionRegistry registry = ExtensionRegistry.of(new BochaSearchExtension())
                .enable("bocha-search")
                .exposeTool("bocha_web_search");
        ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__bocha-search__bocha_web_search");

        String missing = executor.execute(new ExtensionToolCall("plugin__bocha-search__bocha_web_search", "{}"));
        Assert.assertTrue(missing.contains("\"error\":\"missing_query\""));

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/web-search", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                String mock = "{\"code\":200,\"data\":{\"webPages\":{\"value\":[{\"name\":\"AI4J SDK\",\"url\":\"https://github.com/LnYo-Cly/ai4j\",\"siteName\":\"GitHub\",\"summary\":\"Java AI Agentic SDK\"}]}}}";
                byte[] body = mock.getBytes(Charset.forName("UTF-8"));
                exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(200, body.length);
                OutputStream os = exchange.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.start();
        String prevUrl = System.getProperty("ai4j.extensions.bocha-search.baseUrl");
        String prevKey = System.getProperty("ai4j.extensions.bocha-search.apiKey");
        try {
            System.setProperty("ai4j.extensions.bocha-search.baseUrl", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/web-search");
            System.setProperty("ai4j.extensions.bocha-search.apiKey", "test-key");
            String res = executor.execute(new ExtensionToolCall("plugin__bocha-search__bocha_web_search", "{\"query\":\"AI4J\",\"count\":3}"));
            Assert.assertTrue(res.contains("\"type\":\"bocha.web_search.result\""));
            Assert.assertTrue(res.contains("AI4J SDK"));
            Assert.assertTrue(res.contains("https://github.com/LnYo-Cly/ai4j"));
        } finally {
            restoreProp("ai4j.extensions.bocha-search.baseUrl", prevUrl);
            restoreProp("ai4j.extensions.bocha-search.apiKey", prevKey);
            server.stop(0);
        }
    }

    private static void restoreProp(String key, String prev) {
        if (prev == null) System.clearProperty(key);
        else System.setProperty(key, prev);
    }
}
