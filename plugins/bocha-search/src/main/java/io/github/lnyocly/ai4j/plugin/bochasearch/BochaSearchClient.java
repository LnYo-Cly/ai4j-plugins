package io.github.lnyocly.ai4j.plugin.bochasearch;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-dependency Java 8 client for the Bocha Web Search API.
 */
final class BochaSearchClient {

    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final int DEFAULT_COUNT = 5;
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Pattern STRING_FIELD = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern COUNT_FIELD = Pattern.compile("\"count\"\\s*:\\s*(\\d+)");

    private BochaSearchClient() {
    }

    static String queryOnlyArguments(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        return trimmed.isEmpty() ? "{}" : "{\"query\":\"" + escapeJson(trimmed) + "\"}";
    }

    static String search(String arguments) {
        Map<String, String> fields = readFlatStringFields(arguments);
        String query = fields.get("query");
        if ((query == null || query.trim().isEmpty()) && arguments != null && !arguments.trim().startsWith("{")) {
            query = arguments.trim();
        }
        if (query == null || query.trim().isEmpty()) {
            return errorResponse("", "missing_query", "Provide {\"query\":\"...\"} or /bocha-search <query>.");
        }
        query = query.trim();

        String apiKey = resolveApiKey();
        if (apiKey == null || apiKey.trim().isEmpty()) {
            return errorResponse(query, "missing_api_key",
                    "Set the BOCHA_API_KEY environment variable (https://open.bochaai.com) or -Dai4j.extensions.bocha-search.apiKey.");
        }

        int count = clamp(extractCount(arguments), 1, 20);
        String freshness = fields.get("freshness");
        if (freshness == null || freshness.trim().isEmpty()) {
            freshness = "noLimit";
        }
        String endpoint = resolveEndpoint();
        String body = "{\"query\":\"" + escapeJson(query) + "\",\"freshness\":\"" + escapeJson(freshness.trim())
                + "\",\"summary\":true,\"count\":" + count + "}";

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            conn.setDoOutput(true);
            byte[] payload = body.getBytes(UTF8);
            conn.setFixedLengthStreamingMode(payload.length);
            OutputStream os = conn.getOutputStream();
            try {
                os.write(payload);
            } finally {
                closeQuietly(os);
            }

            int status = conn.getResponseCode();
            String resp = readBounded(status >= 200 && status < 300 ? conn.getInputStream() : conn.getErrorStream());
            if (status < 200 || status >= 300) {
                return errorResponse(query, "http_" + status, "Bocha Search API returned HTTP " + status + ".");
            }
            List<Map<String, String>> hits = extractWebPages(resp, count);
            return buildSuccessResponse(query, hits);
        } catch (IOException ex) {
            return errorResponse(query, "network_error", "Could not reach " + endpoint + ": " + safeMessage(ex));
        } catch (RuntimeException ex) {
            return errorResponse(query, "unexpected_error", safeMessage(ex));
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static List<Map<String, String>> extractWebPages(String json, int maxCount) {
        List<Map<String, String>> hits = new ArrayList<Map<String, String>>();
        if (json == null || json.isEmpty()) {
            return hits;
        }
        int start = json.indexOf("\"value\"");
        if (start < 0) {
            start = json.indexOf("\"results\"");
        }
        if (start < 0) {
            return hits;
        }
        int arrStart = json.indexOf('[', start);
        if (arrStart < 0) {
            return hits;
        }
        int depth = 1;
        int objStart = -1;
        for (int i = arrStart + 1; i < json.length() && depth > 0 && hits.size() < maxCount; i++) {
            char c = json.charAt(i);
            if (c == '"') {
                i = skipString(json, i);
            } else if (c == '{') {
                if (depth == 1) {
                    objStart = i;
                }
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 1 && objStart >= 0) {
                    Map<String, String> item = readFlatStringFields(json.substring(objStart, i + 1));
                    String url = item.get("url");
                    String title = firstNonEmpty(item.get("name"), item.get("title"));
                    String snippet = firstNonEmpty(item.get("summary"), item.get("snippet"), item.get("description"));
                    if (url != null || title != null) {
                        Map<String, String> hit = new LinkedHashMap<String, String>();
                        hit.put("title", title == null ? "" : title);
                        hit.put("url", url == null ? "" : url);
                        hit.put("siteName", item.get("siteName") == null ? "" : item.get("siteName"));
                        hit.put("snippet", snippet == null ? "" : cap(snippet, 800));
                        hits.add(hit);
                    }
                    objStart = -1;
                }
            } else if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
            }
        }
        return hits;
    }

    private static String buildSuccessResponse(String query, List<Map<String, String>> hits) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"type\":\"bocha.web_search.result\",\"query\":\"").append(escapeJson(query))
                .append("\",\"count\":").append(hits.size()).append(",\"results\":[");
        for (int i = 0; i < hits.size(); i++) {
            if (i > 0) sb.append(',');
            Map<String, String> h = hits.get(i);
            sb.append("{\"title\":\"").append(escapeJson(h.get("title")))
                    .append("\",\"url\":\"").append(escapeJson(h.get("url")))
                    .append("\",\"siteName\":\"").append(escapeJson(h.get("siteName")))
                    .append("\",\"snippet\":\"").append(escapeJson(h.get("snippet"))).append("\"}");
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String resolveApiKey() {
        String key = System.getenv(BochaSearchExtension.API_KEY_ENV);
        if (key == null || key.trim().isEmpty()) {
            key = System.getProperty("ai4j.extensions.bocha-search.apiKey");
        }
        return key;
    }

    private static String resolveEndpoint() {
        String ep = System.getProperty("ai4j.extensions.bocha-search.baseUrl");
        return (ep == null || ep.trim().isEmpty()) ? BochaSearchExtension.DEFAULT_ENDPOINT : ep.trim();
    }

    private static int extractCount(String arguments) {
        if (arguments == null) return DEFAULT_COUNT;
        Matcher m = COUNT_FIELD.matcher(arguments);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return DEFAULT_COUNT;
            }
        }
        return DEFAULT_COUNT;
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

    private static int skipString(String s, int start) {
        for (int i = start + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') i++;
            else if (c == '"') return i;
        }
        return s.length() - 1;
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) {
            if (v != null && !v.trim().isEmpty()) return v;
        }
        return null;
    }

    private static String cap(String s, int limit) {
        return s.length() <= limit ? s : s.substring(0, limit) + "...";
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static String errorResponse(String query, String error, String message) {
        return "{\"type\":\"bocha.web_search.error\",\"query\":\"" + escapeJson(query)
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
