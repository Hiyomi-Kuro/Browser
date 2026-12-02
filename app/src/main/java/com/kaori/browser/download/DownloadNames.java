package com.kaori.browser.download;

import java.util.Locale;

/** Safe file-name helpers shared by the download engine and the UI. */
public final class DownloadNames {

    private static final int MAX_LENGTH = 120;

    private DownloadNames() {
    }

    public static String sanitize(String name) {
        String value = name == null ? "" : name.trim();
        if (value.isEmpty()) {
            value = "download.bin";
        }
        StringBuilder builder = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f || c == '/' || c == '\\' || c == ':' || c == '*'
                    || c == '?' || c == '"' || c == '<' || c == '>' || c == '|') {
                builder.append('_');
            } else {
                builder.append(c);
            }
        }
        String cleaned = builder.toString().trim();
        while (cleaned.startsWith(".")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.isEmpty()) {
            cleaned = "download.bin";
        }
        if (cleaned.length() > MAX_LENGTH) {
            int dot = cleaned.lastIndexOf('.');
            String extension = dot > 0 && cleaned.length() - dot <= 12
                    ? cleaned.substring(dot) : "";
            int keep = Math.max(1, MAX_LENGTH - extension.length());
            cleaned = cleaned.substring(0, keep) + extension;
        }
        return cleaned;
    }

    public static String extensionOf(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.US);
    }

    public static String guessMimeType(String fileName) {
        String extension = extensionOf(fileName);
        switch (extension) {
            case "html":
            case "htm":
                return "text/html";
            case "pdf":
                return "application/pdf";
            case "txt":
                return "text/plain";
            case "json":
                return "application/json";
            case "xml":
                return "application/xml";
            case "zip":
                return "application/zip";
            case "apk":
                return "application/vnd.android.package-archive";
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "png":
                return "image/png";
            case "gif":
                return "image/gif";
            case "webp":
                return "image/webp";
            case "svg":
                return "image/svg+xml";
            case "mp3":
                return "audio/mpeg";
            case "m4a":
                return "audio/mp4";
            case "wav":
                return "audio/wav";
            case "mp4":
                return "video/mp4";
            case "webm":
                return "video/webm";
            case "mkv":
                return "video/x-matroska";
            case "epub":
                return "application/epub+zip";
            case "csv":
                return "text/csv";
            case "md":
                return "text/markdown";
            default:
                return "application/octet-stream";
        }
    }
}
