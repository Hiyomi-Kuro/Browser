package com.kaori.browser.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.kaori.browser.ai.chat.SelectionContext;

import org.junit.Test;

public class SelectionContextTest {

    @Test
    public void keepsPromptWhenNoSelectionExists() {
        assertEquals("Summarize", SelectionContext.append("Summarize", null));
        assertEquals("Summarize", SelectionContext.append("Summarize", "   "));
    }

    @Test
    public void appendsSelectionAsSeparateContext() {
        String prompt = SelectionContext.append("Explain this", "selected words");
        assertTrue(prompt.startsWith("Explain this"));
        assertTrue(prompt.contains("<selected_text>"));
        assertTrue(prompt.contains("selected words"));
        assertTrue(prompt.endsWith("</selected_text>"));
    }

    @Test
    public void supportsSelectionWithoutAUserPrompt() {
        String prompt = SelectionContext.append("", "selected words");
        assertTrue(prompt.startsWith("<selected_text>"));
        assertTrue(prompt.contains("selected words"));
    }
}
