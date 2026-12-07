package io.github.lnyocly.ai4j.plugin.doanything;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Bundled zero-token RPA YAML templates shipped with {@code ai4j-plugin-do-anything}.
 * Supports offline listing, inspection, and workspace scaffolding via {@code /da template}.
 */
final class DoAnythingTemplates {

    private static final String RULE = "────────────────────────────────────────────────────────────";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    static final class TemplateSpec {
        final String id;
        final String title;
        final String summary;
        final String resourcePath;
        final List<String> requiredEnvVars;

        TemplateSpec(String id, String title, String summary, String resourcePath, List<String> requiredEnvVars) {
            this.id = id;
            this.title = title;
            this.summary = summary;
            this.resourcePath = resourcePath;
            this.requiredEnvVars = Collections.unmodifiableList(requiredEnvVars);
        }
    }

    private static final List<TemplateSpec> CATALOG = Collections.unmodifiableList(Arrays.asList(
            new TemplateSpec(
                    "web-data-extract",
                    "Web Portal Data Extraction",
                    "Browser login with env credentials, navigate to report table, wait & extract structured text.",
                    "templates/web-data-extract.yaml",
                    Arrays.asList("PORTAL_USER", "PORTAL_PASSWORD")),
            new TemplateSpec(
                    "web-form-batch-fill",
                    "Parameterized Web Form Batch Entry",
                    "Zero-token parameterized form submission using persistent browser profile cookies.",
                    "templates/web-form-batch-fill.yaml",
                    Collections.<String>emptyList()),
            new TemplateSpec(
                    "daily-cross-layer-inspection",
                    "Daily Cross-Layer Inspection (HTTP + Web + SQL)",
                    "Unattended Studio RPA schedule template verifying API health, web dashboard, and read-only SQL.",
                    "templates/daily-cross-layer-inspection.yaml",
                    Collections.singletonList("INSPECTION_DB_URL")),
            new TemplateSpec(
                    "desktop-visual-client",
                    "Native Desktop Visual Client (UIA + OCR + Image)",
                    "Native desktop RPA combining UIA automation_id, local 0-token OCR, and PNG image anchors.",
                    "templates/desktop-visual-client.yaml",
                    Collections.singletonList("CLIENT_PIN"))
    ));

    private DoAnythingTemplates() {
    }

    static List<TemplateSpec> catalog() {
        return CATALOG;
    }

    static TemplateSpec find(String rawId) {
        if (rawId == null || rawId.trim().isEmpty()) {
            return null;
        }
        String normalized = rawId.trim().toLowerCase(Locale.ROOT);
        if (normalized.endsWith(".yaml")) {
            normalized = normalized.substring(0, normalized.length() - 5);
        } else if (normalized.endsWith(".yml")) {
            normalized = normalized.substring(0, normalized.length() - 4);
        }
        for (TemplateSpec spec : CATALOG) {
            if (spec.id.equals(normalized)) {
                return spec;
            }
        }
        return null;
    }

    static String loadRawYaml(TemplateSpec spec) throws IOException {
        if (spec == null) {
            return null;
        }
        InputStream in = DoAnythingTemplates.class.getClassLoader().getResourceAsStream(spec.resourcePath);
        if (in == null) {
            throw new IOException("Template resource missing from classpath: " + spec.resourcePath);
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), UTF8);
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
                // Ignore close error.
            }
        }
    }

    static String executeTemplateCommand(List<String> tokens) {
        if (tokens.size() < 2) {
            return renderList();
        }
        String action = tokens.get(1).toLowerCase(Locale.ROOT);
        if ("list".equals(action) || "ls".equals(action)) {
            return renderList();
        }
        if ("show".equals(action) || "cat".equals(action)) {
            if (tokens.size() < 3) {
                return DoAnythingRenderer.renderError(
                        "do-anything template", "missing_template_id",
                        "Usage: /da template show <id>. Run `/da template list` to view available templates.");
            }
            return renderShow(tokens.get(2));
        }
        if ("init".equals(action) || "copy".equals(action)) {
            if (tokens.size() < 4) {
                return DoAnythingRenderer.renderError(
                        "do-anything template", "missing_arguments",
                        "Usage: /da template init <id> <out.yaml> [--force]");
            }
            boolean force = false;
            for (int i = 4; i < tokens.size(); i++) {
                if ("--force".equals(tokens.get(i)) || "-f".equals(tokens.get(i))) {
                    force = true;
                }
            }
            return renderInit(tokens.get(2), tokens.get(3), force);
        }
        return DoAnythingRenderer.renderError(
                "do-anything template", "unknown_action",
                "Unknown template action '" + action + "'; expected list, show, or init.");
    }

    static String renderList() {
        StringBuilder sb = new StringBuilder();
        sb.append("[do-anything templates] ").append(CATALOG.size()).append(" bundled 0-token RPA templates\n");
        sb.append(RULE).append('\n');
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (TemplateSpec spec : CATALOG) {
            sb.append("• ").append(spec.id).append(" — ").append(spec.title).append('\n');
            sb.append("  ").append(spec.summary).append('\n');
            if (!spec.requiredEnvVars.isEmpty()) {
                sb.append("  Env: ").append(join(spec.requiredEnvVars, ", ")).append('\n');
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("id", spec.id);
            item.put("title", spec.title);
            item.put("summary", spec.summary);
            item.put("resourcePath", spec.resourcePath);
            item.put("requiredEnvVars", spec.requiredEnvVars);
            items.add(item);
        }
        sb.append("Next: /da template init <id> cases/<name>.yaml\n");
        Map<String, Object> meta = new LinkedHashMap<String, Object>();
        meta.put("ok", Boolean.TRUE);
        meta.put("action", "template_list");
        meta.put("count", Integer.valueOf(CATALOG.size()));
        meta.put("templates", items);
        sb.append("JSON: ").append(DoAnythingJson.stringify(meta));
        return sb.toString();
    }

    static String renderShow(String rawId) {
        TemplateSpec spec = find(rawId);
        if (spec == null) {
            return DoAnythingRenderer.renderError(
                    "do-anything template", "template_not_found",
                    "Unknown template '" + rawId + "'. Available: " + joinIds());
        }
        String yaml;
        try {
            yaml = loadRawYaml(spec);
        } catch (IOException ex) {
            return DoAnythingRenderer.renderError("do-anything template", "io_error", ex.getMessage());
        }
        StringBuilder sb = new StringBuilder();
        sb.append("[do-anything template] ").append(spec.id).append(" · ").append(spec.title).append('\n');
        sb.append(RULE).append('\n');
        sb.append(yaml);
        if (!yaml.endsWith("\n")) {
            sb.append('\n');
        }
        Map<String, Object> meta = new LinkedHashMap<String, Object>();
        meta.put("ok", Boolean.TRUE);
        meta.put("action", "template_show");
        meta.put("id", spec.id);
        meta.put("requiredEnvVars", spec.requiredEnvVars);
        sb.append("JSON: ").append(DoAnythingJson.stringify(meta));
        return sb.toString();
    }

    static String renderInit(String rawId, String outPath, boolean force) {
        TemplateSpec spec = find(rawId);
        if (spec == null) {
            return DoAnythingRenderer.renderError(
                    "do-anything template", "template_not_found",
                    "Unknown template '" + rawId + "'. Available: " + joinIds());
        }
        if (outPath == null || outPath.trim().isEmpty()) {
            return DoAnythingRenderer.renderError(
                    "do-anything template", "missing_output_path", "Provide a destination YAML file path.");
        }
        File target = new File(outPath.trim());
        if (target.exists() && !force) {
            return DoAnythingRenderer.renderError(
                    "do-anything template", "file_exists",
                    "Destination already exists: " + target.getPath() + " (pass --force to overwrite).");
        }
        String yaml;
        try {
            yaml = loadRawYaml(spec);
        } catch (IOException ex) {
            return DoAnythingRenderer.renderError("do-anything template", "io_error", ex.getMessage());
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
            return DoAnythingRenderer.renderError(
                    "do-anything template", "io_error", "Could not create directory: " + parent.getPath());
        }
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(target);
            fos.write(yaml.getBytes(UTF8));
        } catch (IOException ex) {
            return DoAnythingRenderer.renderError(
                    "do-anything template", "io_error", "Could not write template file: " + ex.getMessage());
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (IOException ignored) {
                    // Ignore close error.
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("[do-anything template] CREATED · ").append(spec.id).append('\n');
        sb.append(RULE).append('\n');
        sb.append("✓ File: ").append(target.getPath()).append('\n');
        if (!spec.requiredEnvVars.isEmpty()) {
            sb.append("  Env:  ").append(join(spec.requiredEnvVars, ", ")).append('\n');
        }
        sb.append("  Next: /da lint ").append(target.getPath()).append("  |  /da run ").append(target.getPath()).append('\n');

        Map<String, Object> meta = new LinkedHashMap<String, Object>();
        meta.put("ok", Boolean.TRUE);
        meta.put("action", "template_init");
        meta.put("id", spec.id);
        meta.put("path", target.getPath());
        meta.put("requiredEnvVars", spec.requiredEnvVars);
        sb.append("JSON: ").append(DoAnythingJson.stringify(meta));
        return sb.toString();
    }

    private static String joinIds() {
        List<String> ids = new ArrayList<String>(CATALOG.size());
        for (TemplateSpec spec : CATALOG) {
            ids.add(spec.id);
        }
        return join(ids, ", ");
    }

    private static String join(List<String> items, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(items.get(i));
        }
        return sb.toString();
    }
}
