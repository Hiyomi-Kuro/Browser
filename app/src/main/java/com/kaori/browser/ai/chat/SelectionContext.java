package com.kaori.browser.ai.chat;

import com.kaori.browser.ai.reader.ContentBudget;

/**
 * Adds an explicitly selected passage to a prompt without putting it in the
 * chat input or the visible conversation.
 */
public final class SelectionContext {

    public static final int MAX_CHARS = 12000;

    private SelectionContext() {
    }

    public static String append(String prompt, String selection) {
        String base = prompt == null ? "" : prompt.trim();
        String value = selection == null ? "" : selection.trim();
        if (value.isEmpty()) {
            return base;
        }
        String block = "<selected_text>\n"
                + ContentBudget.trim(value, MAX_CHARS)
                + "\n</selected_text>";
        return base.isEmpty() ? block : base + "\n\n" + block;
    }
}
