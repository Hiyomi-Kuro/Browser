package com.kaori.browser.ai.ui.markdown;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.kaori.browser.ai.ui.markdown.MarkdownParser.Kind;
import com.kaori.browser.ai.ui.markdown.MarkdownParser.Line;
import com.kaori.browser.ai.ui.markdown.MarkdownParser.Segment;

import org.junit.Test;

import java.util.List;

/** The Markdown layer used by every AI mode must stay predictable during streaming. */
public class MarkdownParserTest {

    private static String textOf(Line line) {
        StringBuilder builder = new StringBuilder(line.marker);
        for (Segment segment : line.segments) {
            builder.append(segment.text);
        }
        return builder.toString();
    }

    private static Segment styled(Line line, String text, int style) {
        for (Segment segment : line.segments) {
            if (segment.text.equals(text) && segment.hasStyle(style)) {
                return segment;
            }
        }
        return null;
    }

    @Test
    public void parsesInlineEmphasisAndCode() {
        List<Line> lines = MarkdownParser.parse("Use **bold**, *italic*, `code` and ~~old~~.");
        assertEquals(1, lines.size());
        Line line = lines.get(0);
        assertEquals(Kind.PARAGRAPH, line.kind);
        assertNotNull(styled(line, "bold", MarkdownParser.STYLE_BOLD));
        assertNotNull(styled(line, "italic", MarkdownParser.STYLE_ITALIC));
        assertNotNull(styled(line, "code", MarkdownParser.STYLE_CODE));
        assertNotNull(styled(line, "old", MarkdownParser.STYLE_STRIKE));
    }

    @Test
    public void parsesHeadingsListsQuotesAndRules() {
        String markdown = "## Title\n\n- first\n- **second**\n1. numbered\n\n> quoted\n\n---\n";
        List<Line> lines = MarkdownParser.parse(markdown);
        assertEquals(6, lines.size());
        assertEquals(Kind.HEADING, lines.get(0).kind);
        assertEquals(2, lines.get(0).level);
        assertEquals("Title", textOf(lines.get(0)));
        assertEquals(Kind.LIST_ITEM, lines.get(1).kind);
        assertEquals("\u2022 ", lines.get(1).marker);
        assertEquals(Kind.LIST_ITEM, lines.get(2).kind);
        assertNotNull(styled(lines.get(2), "second", MarkdownParser.STYLE_BOLD));
        assertEquals(Kind.LIST_ITEM, lines.get(3).kind);
        assertEquals("1. ", lines.get(3).marker);
        assertEquals(Kind.QUOTE, lines.get(4).kind);
        assertEquals("│ quoted", textOf(lines.get(4)));
        assertEquals(Kind.RULE, lines.get(5).kind);
    }

    @Test
    public void parsesLinksWithTarget() {
        List<Line> lines = MarkdownParser.parse("See [docs](https://example.com/a) now");
        assertEquals(1, lines.size());
        Segment link = styled(lines.get(0), "docs", MarkdownParser.STYLE_LINK);
        assertNotNull(link);
        assertEquals("https://example.com/a", link.link);
        assertTrue(textOf(lines.get(0)).contains("See docs now"));
    }

    @Test
    public void unfinishedTokensStayLiteralWhileStreaming() {
        List<Line> partial = MarkdownParser.parse("Still **writing");
        assertEquals(1, partial.size());
        assertEquals("Still **writing", textOf(partial.get(0)));
        for (Segment segment : partial.get(0).segments) {
            assertFalse(segment.hasStyle(MarkdownParser.STYLE_BOLD));
        }

        List<Line> fence = MarkdownParser.parse("```java\nint x = 1;\nunclosed");
        assertEquals(1, fence.size());
        assertEquals(Kind.CODE, fence.get(0).kind);
        assertEquals("int x = 1;\nunclosed", textOf(fence.get(0)));
    }

    @Test
    public void escapesAreNotInterpreted() {
        List<Line> lines = MarkdownParser.parse("\\*literal\\*");
        assertEquals(1, lines.size());
        assertEquals("*literal*", textOf(lines.get(0)));
        for (Segment segment : lines.get(0).segments) {
            assertFalse(segment.hasStyle(MarkdownParser.STYLE_ITALIC));
        }
    }

    @Test
    public void joinsConsecutiveParagraphLines() {
        List<Line> lines = MarkdownParser.parse("first line\nsecond line");
        assertEquals(1, lines.size());
        assertEquals("first line\nsecond line", textOf(lines.get(0)));
        assertTrue(MarkdownParser.parse(null).isEmpty());
        assertTrue(MarkdownParser.parse("").isEmpty());
    }
}
