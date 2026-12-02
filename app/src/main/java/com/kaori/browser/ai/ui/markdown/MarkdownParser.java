package com.kaori.browser.ai.ui.markdown;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dependency-free Markdown parser for AI answers.
 *
 * <p>Only well-formed constructs are styled; unfinished tokens (normal while a response is
 * streaming) are kept as literal text. The output is a flat list of styled lines with no
 * Android imports, so it can be unit tested on the JVM and rendered on the main thread.</p>
 */
public final class MarkdownParser {

    public static final int STYLE_BOLD = 1;
    public static final int STYLE_ITALIC = 2;
    public static final int STYLE_STRIKE = 4;
    public static final int STYLE_CODE = 8;
    public static final int STYLE_LINK = 16;

    public enum Kind { HEADING, PARAGRAPH, LIST_ITEM, QUOTE, CODE, RULE }

    /** A run of text with style flags and an optional link target. */
    public static final class Segment {
        public final String text;
        public final int style;
        public final String link;

        public Segment(String text, int style, String link) {
            this.text = text == null ? "" : text;
            this.style = style;
            this.link = link;
        }

        public boolean hasStyle(int flag) {
            return (style & flag) != 0;
        }
    }

    /** One rendered line. {@code marker} is a bullet/number/quote prefix, if any. */
    public static final class Line {
        public final Kind kind;
        public final int level;
        public final String marker;
        public final List<Segment> segments;

        public Line(Kind kind, int level, String marker, List<Segment> segments) {
            this.kind = kind;
            this.level = level;
            this.marker = marker == null ? "" : marker;
            this.segments = segments == null ? new ArrayList<>() : segments;
        }
    }

    private static final Pattern HEADING = Pattern.compile("^ {0,3}(#{1,6})[ \\t]+(.*)$");
    private static final Pattern RULE = Pattern.compile(
            "^ {0,3}(?:\\*[ \\t]*){3,}$|^ {0,3}(?:-[ \\t]*){3,}$|^ {0,3}(?:_[ \\t]*){3,}$");
    private static final Pattern QUOTE = Pattern.compile("^ {0,3}>[ \\t]?(.*)$");
    private static final Pattern LIST = Pattern.compile("^( *)([-+*]|\\d+[.)])[ \\t]+(.*)$");
    private static final Pattern FENCE = Pattern.compile(
            "^ {0,3}(`{3,}|~{3,})[ \\t]*([A-Za-z0-9_+-]*)[ \\t]*$");

    private MarkdownParser() {
    }

    public static List<Line> parse(String markdown) {
        List<Line> out = new ArrayList<>();
        if (markdown == null || markdown.isEmpty()) {
            return out;
        }
        String[] lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        List<String> paragraph = new ArrayList<>();
        boolean inCode = false;
        char fenceChar = 0;
        int fenceLength = 0;
        List<String> code = new ArrayList<>();

        for (String raw : lines) {
            if (inCode) {
                if (isFenceClose(raw, fenceChar, fenceLength)) {
                    out.add(codeLine(code));
                    code.clear();
                    inCode = false;
                } else {
                    code.add(raw);
                }
                continue;
            }
            Matcher fence = FENCE.matcher(raw);
            if (fence.matches()) {
                flushParagraph(out, paragraph);
                String marker = fence.group(1);
                fenceChar = marker.charAt(0);
                fenceLength = marker.length();
                inCode = true;
                continue;
            }
            if (raw.trim().isEmpty()) {
                flushParagraph(out, paragraph);
                continue;
            }
            Matcher heading = HEADING.matcher(raw);
            if (heading.matches()) {
                flushParagraph(out, paragraph);
                out.add(new Line(Kind.HEADING, heading.group(1).length(), "",
                        parseInline(heading.group(2))));
                continue;
            }
            if (RULE.matcher(raw).matches()) {
                flushParagraph(out, paragraph);
                out.add(new Line(Kind.RULE, 0, "", new ArrayList<>()));
                continue;
            }
            Matcher quote = QUOTE.matcher(raw);
            if (quote.matches()) {
                flushParagraph(out, paragraph);
                out.add(new Line(Kind.QUOTE, 0, "\u2502 ", parseInline(quote.group(1))));
                continue;
            }
            Matcher list = LIST.matcher(raw);
            if (list.matches()) {
                flushParagraph(out, paragraph);
                String markerText = list.group(2);
                boolean ordered = Character.isDigit(markerText.charAt(0));
                String marker = ordered ? markerText + " " : "\u2022 ";
                out.add(new Line(Kind.LIST_ITEM, list.group(1).length() / 2, marker,
                        parseInline(list.group(3))));
                continue;
            }
            paragraph.add(raw.trim());
        }
        flushParagraph(out, paragraph);
        if (inCode) {
            out.add(codeLine(code));
        }
        return out;
    }

    private static Line codeLine(List<String> code) {
        return new Line(Kind.CODE, 0, "",
                oneSegment(new Segment(String.join("\n", code), STYLE_CODE, null)));
    }

    private static void flushParagraph(List<Line> out, List<String> paragraph) {
        if (paragraph.isEmpty()) {
            return;
        }
        List<Segment> segments = parseInline(String.join("\n", paragraph));
        out.add(new Line(Kind.PARAGRAPH, 0, "", segments));
        paragraph.clear();
    }

    private static List<Segment> oneSegment(Segment segment) {
        List<Segment> list = new ArrayList<>();
        list.add(segment);
        return list;
    }

    private static boolean isFenceClose(String raw, char fenceChar, int fenceLength) {
        String trimmed = raw.trim();
        if (trimmed.length() < fenceLength) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            if (trimmed.charAt(i) != fenceChar) {
                return false;
            }
        }
        return true;
    }

    /** Parse emphasis, inline code, links and escapes inside a single line. */
    static List<Segment> parseInline(String text) {
        List<Segment> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        StringBuilder plain = new StringBuilder();
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < n && isEscapable(text.charAt(i + 1))) {
                plain.append(text.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c == '`') {
                int close = text.indexOf('`', i + 1);
                if (close > i + 1) {
                    flush(out, plain);
                    out.add(new Segment(text.substring(i + 1, close), STYLE_CODE, null));
                    i = close + 1;
                    continue;
                }
            }
            if (c == '!' && i + 1 < n && text.charAt(i + 1) == '[') {
                Link image = readLink(text, i + 1);
                if (image != null) {
                    flush(out, plain);
                    addStyled(out, parseInline(image.label), STYLE_LINK, image.url);
                    i = image.end;
                    continue;
                }
            }
            if (c == '[') {
                Link link = readLink(text, i);
                if (link != null) {
                    flush(out, plain);
                    addStyled(out, parseInline(link.label), STYLE_LINK, link.url);
                    i = link.end;
                    continue;
                }
            }
            Delim delim = delimAt(text, i);
            if (delim != null) {
                int close = text.indexOf(delim.token, i + delim.token.length());
                if (close > i + delim.token.length()) {
                    String inner = text.substring(i + delim.token.length(), close);
                    flush(out, plain);
                    addStyled(out, parseInline(inner), delim.style, null);
                    i = close + delim.token.length();
                    continue;
                }
                if (delim.token.length() == 2) {
                    plain.append(delim.token);
                    i += 2;
                    continue;
                }
            }
            plain.append(c);
            i++;
        }
        flush(out, plain);
        return out;
    }

    private static Link readLink(String text, int open) {
        int mid = text.indexOf("](", open + 1);
        if (mid < 0) {
            return null;
        }
        int close = text.indexOf(')', mid + 2);
        if (close < 0) {
            return null;
        }
        String label = text.substring(open + 1, mid);
        if (label.isEmpty()) {
            return null;
        }
        return new Link(label, text.substring(mid + 2, close), close + 1);
    }

    private static Delim delimAt(String text, int i) {
        if (startsWith(text, i, "**")) {
            return new Delim("**", STYLE_BOLD);
        }
        if (startsWith(text, i, "__")) {
            return new Delim("__", STYLE_BOLD);
        }
        if (startsWith(text, i, "~~")) {
            return new Delim("~~", STYLE_STRIKE);
        }
        if (text.charAt(i) == '*') {
            return new Delim("*", STYLE_ITALIC);
        }
        if (text.charAt(i) == '_') {
            return new Delim("_", STYLE_ITALIC);
        }
        return null;
    }

    private static boolean startsWith(String text, int i, String token) {
        return i + token.length() <= text.length()
                && text.regionMatches(i, token, 0, token.length());
    }

    private static boolean isEscapable(char c) {
        return "\\`*_~[]()#>-+!.|".indexOf(c) >= 0;
    }

    private static void flush(List<Segment> out, StringBuilder plain) {
        if (plain.length() > 0) {
            out.add(new Segment(plain.toString(), 0, null));
            plain.setLength(0);
        }
    }

    private static void addStyled(List<Segment> out, List<Segment> source,
                                  int style, String link) {
        for (Segment segment : source) {
            out.add(new Segment(segment.text, segment.style | style,
                    link != null ? link : segment.link));
        }
    }

    private static final class Delim {
        final String token;
        final int style;

        Delim(String token, int style) {
            this.token = token;
            this.style = style;
        }
    }

    private static final class Link {
        final String label;
        final String url;
        final int end;

        Link(String label, String url, int end) {
            this.label = label;
            this.url = url;
            this.end = end;
        }
    }
}
