package io.github.lnyocly.ai4j.plugin.jinareader;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import io.github.lnyocly.ai4j.extension.Ai4jExtension;
import io.github.lnyocly.ai4j.extension.ExtensionCapability;
import io.github.lnyocly.ai4j.extension.ExtensionManifest;
import io.github.lnyocly.ai4j.extension.ExtensionRegistry;
import io.github.lnyocly.ai4j.extension.ServiceLoaderExtensionLoader;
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
import java.util.List;

public class JinaReaderExtensionTest {

    @Test
    public void manifestAndContractAreValid() {
        JinaReaderExtension ext = new JinaReaderExtension();
        ExtensionManifest manifest = ext.manifest();

        Assert.assertEquals("jina-reader", manifest.getId());
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.TOOL));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.COMMAND));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.SKILL));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.PROMPT));

        ExtensionRegistry registry = ExtensionRegistry.of(ext);
        ExtensionValidationReport report = ExtensionValidator.validate(registry, "jina-reader");
        Assert.assertTrue(report.getIssues().toString(), report.isValid());
    }

    @Test
    public void serviceLoaderDiscoversExtension() {
        List<Ai4jExtension> loaded = new ServiceLoaderExtensionLoader().load();
        boolean found = false;
        for (Ai4jExtension ext : loaded) {
            if ("jina-reader".equals(ext.manifest().getId())) {
                found = true;
                break;
            }
        }
        Assert.assertTrue("ServiceLoader should discover jina-reader", found);
    }

    @Test
    public void rejectsMissingOrNonHttpUrl() throws Exception {
        ExtensionRegistry registry = ExtensionRegistry.of(new JinaReaderExtension())
                .enable("jina-reader")
                .exposeTool("jina_read_url");
        ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__jina-reader__jina_read_url");

        String missing = executor.execute(new ExtensionToolCall("plugin__jina-reader__jina_read_url", "{}"));
        Assert.assertTrue(missing.contains("\"error\":\"missing_url\""));

        String invalid = executor.execute(new ExtensionToolCall("plugin__jina-reader__jina_read_url",
                "{\"url\":\"file:///etc/passwd\"}"));
        Assert.assertTrue(invalid.contains("\"error\":\"invalid_url\""));
    }

    @Test
    public void readsMarkdownFromEndpointWithoutApiKey() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                byte[] body = "# AI4J Docs\nClean Markdown content.".getBytes(Charset.forName("UTF-8"));
                exchange.getResponseHeaders().add("Content-Type", "text/markdown; charset=utf-8");
                exchange.sendResponseHeaders(200, body.length);
                OutputStream os = exchange.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.start();
        String prev = System.getProperty("ai4j.extensions.jina-reader.baseUrl");
        try {
            System.setProperty("ai4j.extensions.jina-reader.baseUrl", "http://127.0.0.1:" + server.getAddress().getPort() + "/");
            ExtensionRegistry registry = ExtensionRegistry.of(new JinaReaderExtension())
                    .enable("jina-reader")
                    .exposeTool("jina_read_url");
            ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__jina-reader__jina_read_url");
            String res = executor.execute(new ExtensionToolCall("plugin__jina-reader__jina_read_url",
                    "{\"url\":\"https://example.com/guide\",\"maxChars\":1000}"));
            Assert.assertTrue(res.contains("\"type\":\"jina.read_url.result\""));
            Assert.assertTrue(res.contains("# AI4J Docs"));
            Assert.assertTrue(res.contains("\"truncated\":false"));
        } finally {
            if (prev == null) {
                System.clearProperty("ai4j.extensions.jina-reader.baseUrl");
            } else {
                System.setProperty("ai4j.extensions.jina-reader.baseUrl", prev);
            }
            server.stop(0);
        }
    }
}
