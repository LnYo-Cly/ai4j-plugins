package io.github.lnyocly.ai4j.plugin.githubops;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-dependency Java 8 GitHub REST API client supporting public keyless reads and optional {@code GITHUB_TOKEN}.
 */
final class GitHubOpsClient {

    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final int MAX_RETURN_CHARS = 16000;
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Pattern REPO_PATTERN = Pattern.compile("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$");
    private static final Pattern STRING_FIELD = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern LIMIT_FIELD = Pattern.compile("\"limit\"\\s*:\\s*(\\d+)");

    private GitHubOpsClient() {
    }

    static String commandToArguments(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "{}";
        }
        String[] parts = raw.trim().split("\\s+");
        String repo = parts[0];
        String action = parts.length > 1 ? parts[1] : "info";
        return "{\"repo\":\"" + escapeJson(repo) + "\",\"action\":\"" + escapeJson(action) + "\"}";
    }

    static String inspect(String arguments) {
        Map<String, String> fields = readFlatStringFields(arguments);
        String repo = fields.get("repo");
        if (repo == null || repo.trim().isEmpty()) {
            return errorResponse("", "missing_repo", "Provide {\"repo\":\"owner/name\",\"action\":\"info|issues|pulls|releases\"}.");
        }
        repo = repo.trim();
        if (!REPO_PATTERN.matcher(repo).matches()) {
            return errorResponse(repo, "invalid_repo", "Repository must match owner/name format (e.g. LnYo-Cly/ai4j).");
        }

        String action = fields.get("action");
        action = (action == null || action.trim().isEmpty()) ? "info" : action.trim().toLowerCase(Locale.ROOT);
        String state = fields.get("state");
        state = (state == null || state.trim().isEmpty()) ? "open" : state.trim().toLowerCase(Locale.ROOT);
        if (!"open".equals(state) && !"closed".equals(state) && !"all".equals(state)) {
            state = "open";
        }
        int limit = clamp(extractLimit(arguments), 1, 20);

        String path;
        if ("info".equals(action)) {
            path = "/repos/" + repo;
        } else if ("issues".equals(action)) {
            path = "/repos/" + repo + "/issues?state=" + state + "&per_page=" + limit;
        } else if ("pulls".equals(action) || "prs".equals(action)) {
            action = "pulls";
            path = "/repos/" + repo + "/pulls?state=" + state + "&per_page=" + limit;
        } else if ("releases".equals(action)) {
            path = "/repos/" + repo + "/releases?per_page=" + limit;
        } else {
            return errorResponse(repo, "invalid_action", "Supported actions: info, issues, pulls, releases.");
        }

        String apiBase = resolveApiBase();
        String endpoint = (apiBase.endsWith("/") ? apiBase.substring(0, apiBase.length() - 1) : apiBase) + path;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            conn.setRequestProperty("User-Agent", "ai4j-plugin-github-ops/1.0.0");
            String token = resolveToken();
            if (token != null && !token.trim().isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token.trim());
            }

            int status = conn.getResponseCode();
            String resp = readBounded(status >= 200 && status < 300 ? conn.getInputStream() : conn.getErrorStream());
            if (status < 200 || status >= 300) {
                return errorResponse(repo, "http_" + status, "GitHub API returned HTTP " + status + " for " + repo + ".");
            }
            String trimmed = resp.trim();
            boolean truncated = trimmed.length() > MAX_RETURN_CHARS;
            String payloadOut = truncated ? "\"" + escapeJson(trimmed.substring(0, MAX_RETURN_CHARS)) + "\"" : trimmed;
            return "{\"type\":\"github.repo_inspect.result\""
                    + ",\"repo\":\"" + escapeJson(repo) + "\""
                    + ",\"action\":\"" + escapeJson(action) + "\""
                    + ",\"truncated\":" + truncated
                    + ",\"data\":" + payloadOut + "}";
        } catch (IOException ex) {
            return errorResponse(repo, "network_error", "Could not reach GitHub API: " + safeMessage(ex));
        } catch (RuntimeException ex) {
            return errorResponse(repo, "unexpected_error", safeMessage(ex));
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String resolveApiBase() {
        String ep = System.getProperty("ai4j.extensions.github-ops.baseUrl");
        return (ep == null || ep.trim().isEmpty()) ? GitHubOpsExtension.DEFAULT_API_BASE : ep.trim();
    }

    private static String resolveToken() {
        String token = System.getenv(GitHubOpsExtension.TOKEN_ENV);
        if (token == null || token.trim().isEmpty()) {
            token = System.getProperty("ai4j.extensions.github-ops.token");
        }
        return token;
    }

    private static int extractLimit(String arguments) {
        if (arguments == null) return 10;
        Matcher m = LIMIT_FIELD.matcher(arguments);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) {}
        }
        return 10;
    }

    private static Map<String, String> readFlatStringFields(String json) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        if (json == null) return map;
        Matcher m = STRING_FIELD.matcher(json);
        while (m.find()) {
            map.put(m.group(1), unescapeJson(m.group(2)));
        }
        return map;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static String errorResponse(String repo, String error, String message) {
        return "{\"type\":\"github.repo_inspect.error\",\"repo\":\"" + escapeJson(repo)
                + "\",\"error\":\"" + escapeJson(error) + "\",\"message\":\"" + escapeJson(message) + "\"}";
    }

    private static String readBounded(InputStream stream) throws IOException {
        if (stream == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        try {
            int n;
            while ((n = stream.read(buf)) != -1) {
                total += n;
                if (total > MAX_RESPONSE_BYTES) break;
                out.write(buf, 0, n);
            }
        } finally {
            closeQuietly(stream);
        }
        return new String(out.toByteArray(), UTF8);
    }

    private static void closeQuietly(Closeable c) {
        if (c != null) {
            try { c.close(); } catch (IOException ignored) {}
        }
    }

    private static String safeMessage(Exception ex) {
        return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
    }

    static String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String unescapeJson(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                switch (next) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    default: sb.append(next);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
