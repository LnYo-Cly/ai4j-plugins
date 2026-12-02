package io.github.lnyocly.ai4j.plugin.githubops;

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

public class GitHubOpsExtensionTest {

    @Test
    public void manifestAndContractAreValid() {
        GitHubOpsExtension ext = new GitHubOpsExtension();
        ExtensionManifest manifest = ext.manifest();
        Assert.assertEquals("github-ops", manifest.getId());
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.TOOL));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.COMMAND));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.SKILL));
        Assert.assertTrue(manifest.hasCapability(ExtensionCapability.PROMPT));

        ExtensionValidationReport report = ExtensionValidator.validate(ExtensionRegistry.of(ext), "github-ops");
        Assert.assertTrue(report.getIssues().toString(), report.isValid());
    }

    @Test
    public void validatesRepoAndFetchesPublicReleasesWithoutToken() throws Exception {
        ExtensionRegistry registry = ExtensionRegistry.of(new GitHubOpsExtension())
                .enable("github-ops")
                .exposeTool("github_repo_inspect");
        ExtensionToolExecutor executor = registry.snapshot().getToolExecutors().get("plugin__github-ops__github_repo_inspect");

        String bad = executor.execute(new ExtensionToolCall("plugin__github-ops__github_repo_inspect", "{\"repo\":\"invalid-format\"}"));
        Assert.assertTrue(bad.contains("\"error\":\"invalid_repo\""));

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/repos/LnYo-Cly/ai4j/releases", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                byte[] body = "[{\"tag_name\":\"studio-v0.1.0\",\"name\":\"AI4J Studio v0.1.0\"}]".getBytes(Charset.forName("UTF-8"));
                exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(200, body.length);
                OutputStream os = exchange.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.start();
        String prev = System.getProperty("ai4j.extensions.github-ops.baseUrl");
        try {
            System.setProperty("ai4j.extensions.github-ops.baseUrl", "http://127.0.0.1:" + server.getAddress().getPort());
            String res = executor.execute(new ExtensionToolCall("plugin__github-ops__github_repo_inspect",
                    "{\"repo\":\"LnYo-Cly/ai4j\",\"action\":\"releases\",\"limit\":5}"));
            Assert.assertTrue(res.contains("\"type\":\"github.repo_inspect.result\""));
            Assert.assertTrue(res.contains("studio-v0.1.0"));
        } finally {
            if (prev == null) System.clearProperty("ai4j.extensions.github-ops.baseUrl");
            else System.setProperty("ai4j.extensions.github-ops.baseUrl", prev);
            server.stop(0);
        }
    }
}
