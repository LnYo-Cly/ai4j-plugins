package io.github.lnyocly.ai4j.plugin.jinareader;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal zero-dependency Java 8 HTTP client for Jina Reader ({@code https://r.jina.ai/<url>}).
 */
final class JinaReaderClient {

    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final int DEFAULT_MAX_CHARS = 16000;
    private static final int MIN_CHARS = 500;
    private static final int MAX_CHARS_LIMIT = 60000;
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Pattern URL_FIELD = Pattern.compile("\"url\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern MAX_CHARS_FIELD = Pattern.compile("\"maxChars\"\\s*:\\s*(\\d+)");

    private JinaReaderClient() {
    }

    static String urlOnlyArguments(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.isEmpty()) {
            return "{}";
        }
        return "{\"url\":\"" + escapeJson(trimmed) + "\"}";
    }

    static String readUrl(String arguments) {
        String targetUrl = extractUrl(arguments);
        if (targetUrl == null || targetUrl.isEmpty()) {
            return errorResponse("", "missing_url", "Provide tool arguments like {\"url\":\"https://example.com\"} or /jina-read <url>.");
        }
        String lower = targetUrl.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return errorResponse(targetUrl, "invalid_url", "Only http:// and https:// URLs are supported.");
        }
        int maxChars = clamp(extractMaxChars(arguments), MIN_CHARS, MAX_CHARS_LIMIT);

        String baseUrl = resolveBaseUrl();
        String endpoint = baseUrl.endsWith("/") ? baseUrl + targetUrl : baseUrl + "/" + targetUrl;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "text/markdown, text/plain;q=0.9");
            conn.setRequestProperty("User-Agent", "ai4j-plugin-jina-reader/1.0.0");
            String apiKey = resolveApiKey();
            if (apiKey != null && !apiKey.trim().isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            }

            int status = conn.getResponseCode();
            String body = readBounded(status >= 200 && status < 300 ? conn.getInputStream() : conn.getErrorStream());
            if (status < 200 || status >= 300) {
                return errorResponse(targetUrl, "http_" + status, "Jina Reader returned HTTP " + status + ".");
            }
            boolean truncated = body.length() > maxChars;
            String content = truncated ? body.substring(0, maxChars) : body;
            return "{\"type\":\"jina.read_url.result\""
                    + ",\"url\":\"" + escapeJson(targetUrl) + "\""
                    + ",\"length\":" + content.length()
                    + ",\"truncated\":" + truncated
                    + ",\"markdown\":\"" + escapeJson(content) + "\"}";
        } catch (IOException ex) {
            return errorResponse(targetUrl, "network_error", "Could not reach Jina Reader: " + safeMessage(ex));
        } catch (RuntimeException ex) {
            return errorResponse(targetUrl, "unexpected_error", safeMessage(ex));
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String resolveBaseUrl() {
        String configured = System.getProperty("ai4j.extensions.jina-reader.baseUrl");
        if (configured == null || configured.trim().isEmpty()) {
            return JinaReaderExtension.DEFAULT_BASE_URL;
        }
        return configured.trim();
    }

    private static String resolveApiKey() {
        String key = System.getenv(JinaReaderExtension.API_KEY_ENV);
        if (key == null || key.trim().isEmpty()) {
            key = System.getProperty("ai4j.extensions.jina-reader.apiKey");
        }
        return key;
    }

    private static String extractUrl(String arguments) {
        if (arguments == null) {
            return null;
        }
        String trimmed = arguments.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        Matcher m = URL_FIELD.matcher(trimmed);
        if (m.find()) {
            return unescapeJson(m.group(1)).trim();
        }
        if (!trimmed.startsWith("{")) {
            return trimmed;
        }
        return null;
    }

    private static int extractMaxChars(String arguments) {
        if (arguments == null) {
            return DEFAULT_MAX_CHARS;
        }
        Matcher m = MAX_CHARS_FIELD.matcher(arguments);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return DEFAULT_MAX_CHARS;
            }
        }
        return DEFAULT_MAX_CHARS;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String errorResponse(String url, String error, String message) {
        return "{\"type\":\"jina.read_url.error\""
                + ",\"url\":\"" + escapeJson(url) + "\""
                + ",\"error\":\"" + escapeJson(error) + "\""
                + ",\"message\":\"" + escapeJson(message) + "\"}";
    }

    private static String readBounded(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        try {
            int n;
            while ((n = stream.read(buf)) != -1) {
                total += n;
                if (total > MAX_RESPONSE_BYTES) {
                    out.write(buf, 0, Math.max(0, n - (total - MAX_RESPONSE_BYTES)));
                    break;
                }
                out.write(buf, 0, n);
            }
        } finally {
            closeQuietly(stream);
        }
        return new String(out.toByteArray(), UTF8);
    }

    private static void closeQuietly(Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static String safeMessage(Exception ex) {
        return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
    }

    static String escapeJson(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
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
