package com.kaori.browser.ai.research;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns the research model's numbered source markers into links to sources the app read. */
public final class CitationFormatter {

    private static final Pattern CITATION = Pattern.compile(
            "\\[(\\d{1,3}(?:\\s*,\\s*\\d{1,3})*)\\](?!\\s*\\()"
    );

    private CitationFormatter() {
    }

    public static String linkCitations(String text, List<SourceRecord> sources) {
        if (text == null || text.isEmpty() || sources == null || sources.isEmpty()) {
            return text == null ? "" : text;
        }
        Matcher matcher = CITATION.matcher(text);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            String replacement = formatGroup(matcher.group(1), sources);
            matcher.appendReplacement(output, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(output);
        return output.toString();
    }

    public static String markdownLink(String label, String url) {
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
            return label == null ? "" : label;
        }
        String safeLabel = (label == null ? "source" : label)
                .replace("[", "\\[").replace("]", "\\]");
        String safeUrl = url.replace(" ", "%20").replace(")", "%29");
        return "[" + safeLabel + "](" + safeUrl + ")";
    }

    private static String formatGroup(String group, List<SourceRecord> sources) {
        String[] ids = group.split(",");
        List<String> links = new ArrayList<>();
        for (String raw : ids) {
            int id;
            try {
                id = Integer.parseInt(raw.trim());
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (id < 1 || id > sources.size()) {
                links.add("[" + id + "] ⚠ 未找到对应原文");
                continue;
            }
            SourceRecord source = sources.get(id - 1);
            String title = "[" + id + "]";
            String link = markdownLink(title, source.url);
            String notice = evidenceNotice(source.status);
            links.add(link + notice);
        }
        return links.isEmpty() ? "[" + group + "]" : String.join(" ", links);
    }

    private static String evidenceNotice(String status) {
        String value = status == null ? "" : status.toLowerCase(Locale.ROOT);
        if (value.contains("summary") || value.contains("snippet")
                || value.contains("abstract") || value.contains("摘要")) {
            return "（仅摘要）";
        }
        if (value.contains("truncated") || value.contains("partial")
                || value.contains("excerpt") || value.contains("节选")) {
            return "（节选内容）";
        }
        return "";
    }
}
