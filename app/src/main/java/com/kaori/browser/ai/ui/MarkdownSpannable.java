package com.kaori.browser.ai.ui;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import android.text.style.URLSpan;

import com.kaori.browser.ai.ui.markdown.MarkdownParser;

import java.util.List;

/** Turns parsed Markdown into a {@link Spanned} for the AI message rows. */
public final class MarkdownSpannable {

    private static final int FLAGS = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;

    private MarkdownSpannable() {
    }

    public static Spanned render(String markdown, int textColor, int mutedColor,
                                 int accentColor, int codeColor, int codeBackground) {
        List<MarkdownParser.Line> lines = MarkdownParser.parse(markdown);
        SpannableStringBuilder builder = new SpannableStringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                builder.append('\n');
            }
            MarkdownParser.Line line = lines.get(i);
            if (line.kind == MarkdownParser.Kind.RULE) {
                int start = builder.length();
                builder.append("\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500");
                builder.setSpan(new ForegroundColorSpan(mutedColor), start, builder.length(), FLAGS);
                continue;
            }
            for (int depth = 0; depth < line.level; depth++) {
                builder.append("  ");
            }
            if (!line.marker.isEmpty()) {
                int start = builder.length();
                builder.append(line.marker);
                builder.setSpan(new ForegroundColorSpan(mutedColor), start, builder.length(), FLAGS);
            }
            int contentStart = builder.length();
            for (MarkdownParser.Segment segment : line.segments) {
                int start = builder.length();
                builder.append(segment.text);
                int end = builder.length();
                if (segment.hasStyle(MarkdownParser.STYLE_BOLD)) {
                    builder.setSpan(new StyleSpan(Typeface.BOLD), start, end, FLAGS);
                }
                if (segment.hasStyle(MarkdownParser.STYLE_ITALIC)) {
                    builder.setSpan(new StyleSpan(Typeface.ITALIC), start, end, FLAGS);
                }
                if (segment.hasStyle(MarkdownParser.STYLE_STRIKE)) {
                    builder.setSpan(new StrikethroughSpan(), start, end, FLAGS);
                }
                if (segment.hasStyle(MarkdownParser.STYLE_CODE)) {
                    builder.setSpan(new TypefaceSpan("monospace"), start, end, FLAGS);
                    builder.setSpan(new ForegroundColorSpan(codeColor), start, end, FLAGS);
                    builder.setSpan(new BackgroundColorSpan(codeBackground), start, end, FLAGS);
                }
                if (segment.hasStyle(MarkdownParser.STYLE_LINK)) {
                    builder.setSpan(new ForegroundColorSpan(accentColor), start, end, FLAGS);
                    if (segment.link != null && end > start) {
                        builder.setSpan(new URLSpan(segment.link), start, end, FLAGS);
                    }
                    builder.setSpan(new UnderlineSpan(), start, end, FLAGS);
                }
            }
            int contentEnd = builder.length();
            if (line.kind == MarkdownParser.Kind.HEADING && contentEnd > contentStart) {
                float size = 1f + (7 - line.level) * 0.05f;
                builder.setSpan(new RelativeSizeSpan(size), contentStart, contentEnd, FLAGS);
                builder.setSpan(new StyleSpan(Typeface.BOLD), contentStart, contentEnd, FLAGS);
                builder.setSpan(new ForegroundColorSpan(textColor), contentStart, contentEnd, FLAGS);
            } else if (line.kind == MarkdownParser.Kind.QUOTE && contentEnd > contentStart) {
                builder.setSpan(new StyleSpan(Typeface.ITALIC), contentStart, contentEnd, FLAGS);
            }
        }
        return builder;
    }
}
