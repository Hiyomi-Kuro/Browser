package com.kaori.browser.userscript;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Bounded HTTP GET helper shared by installer, updater and dependency loader. */
public final class UserScriptHttp {
    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 15_000;
    public static final int DEFAULT_READ_TIMEOUT_MS = 20_000;
    public static final int MAX_SCRIPT_BYTES = 2 * 1024 * 1024;
    public static final int MAX_REQUIRE_BYTES = 2 * 1024 * 1024;
    public static final int MAX_RESOURCE_BYTES = 1024 * 1024;

    private UserScriptHttp() {
    }

    public static final class Response {
        public int status;
        public String body = "";
        public String contentType = "";
        public String finalUrl = "";
        public String etag = "";
        public String lastModified = "";
        public int size;
        public boolean notModified;
    }

    public static boolean isHttpUrl(String value) {
        if (value == null || value.trim().isEmpty()) {
            return false;
        }
        try {
            URL url = new URL(value.trim());
            String scheme = url.getProtocol().toLowerCase(Locale.ROOT);
            return ("http".equals(scheme) || "https".equals(scheme))
                    && url.getHost() != null && !url.getHost().isEmpty();
        } catch (MalformedURLException e) {
            return false;
        }
    }

    public static Response fetch(String rawUrl, int maxBytes, String ifNoneMatch,
                                 String ifModifiedSince, boolean rejectHtml) throws IOException {
        if (!isHttpUrl(rawUrl)) {
            throw new IOException("Only http:// and https:// URLs are supported: " + rawUrl);
        }
        URL url = new URL(rawUrl.trim());
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(DEFAULT_CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(DEFAULT_READ_TIMEOUT_MS);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestMethod("GET");
        connection.setRequestProperty("Accept", "*/*");
        connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android) KaoriBrowser-UserScript/2.0");
        if (ifNoneMatch != null && !ifNoneMatch.isEmpty()) {
            connection.setRequestProperty("If-None-Match", ifNoneMatch);
        }
        if (ifModifiedSince != null && !ifModifiedSince.isEmpty()) {
            connection.setRequestProperty("If-Modified-Since", ifModifiedSince);
        }

        try {
            Response response = new Response();
            response.status = connection.getResponseCode();
            response.etag = safeHeader(connection, "ETag");
            response.lastModified = safeHeader(connection, "Last-Modified");
            response.contentType = safeHeader(connection, "Content-Type");
            response.finalUrl = connection.getURL() == null ? rawUrl : connection.getURL().toString();
            if (response.status == HttpURLConnection.HTTP_NOT_MODIFIED) {
                response.notModified = true;
                return response;
            }
            if (response.status < 200 || response.status >= 300) {
                throw new IOException("HTTP " + response.status + " for " + rawUrl);
            }
            if (rejectHtml && isHtmlContentType(response.contentType)) {
                throw new IOException("Response is an HTML page, not a userscript or dependency");
            }
            int declared = connection.getContentLength();
            if (declared > maxBytes) {
                throw new IOException("Download exceeds size limit (" + maxBytes + " bytes)");
            }
            byte[] bytes = readLimited(connection.getInputStream(), maxBytes);
            String body = new String(bytes, StandardCharsets.UTF_8);
            if (body.startsWith("\uFEFF")) {
                body = body.substring(1);
            }
            if (rejectHtml && looksLikeHtml(body)) {
                throw new IOException("Response looks like an HTML error page, not a userscript");
            }
            response.body = body;
            response.size = bytes.length;
            return response;
        } finally {
            connection.disconnect();
        }
    }

    private static String safeHeader(HttpURLConnection connection, String name) {
        String value = connection.getHeaderField(name);
        return value == null ? "" : value;
    }

    public static boolean isHtmlContentType(String contentType) {
        if (contentType == null) {
            return false;
        }
        String lower = contentType.toLowerCase(Locale.ROOT);
        return lower.startsWith("text/html") || lower.startsWith("application/xhtml");
    }

    public static boolean looksLikeHtml(String body) {
        if (body == null) {
            return false;
        }
        String trimmed = body.trim().toLowerCase(Locale.ROOT);
        return trimmed.startsWith("<!doctype html") || trimmed.startsWith("<html")
                || trimmed.startsWith("<head") || trimmed.startsWith("<body");
    }

    private static byte[] readLimited(InputStream inputStream, int maxBytes) throws IOException {
        try (InputStream input = inputStream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("Download exceeds size limit (" + maxBytes + " bytes)");
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }
}
