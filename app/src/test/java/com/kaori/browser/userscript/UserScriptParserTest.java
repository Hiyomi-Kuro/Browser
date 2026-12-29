package com.kaori.browser.userscript;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.kaori.browser.database.UserScript;

import org.junit.Test;

public class UserScriptParserTest {

    @Test
    public void parsesCompleteMetadata() {
        UserScript script = new UserScript();
        script.setScript("// ==UserScript==\n"
                + "// @name         Example Script\n"
                + "// @namespace    https://example.com/\n"
                + "// @version      1.2.3\n"
                + "// @description  Example userscript\n"
                + "// @author       Author\n"
                + "// @icon         https://example.com/icon.png\n"
                + "// @match        https://example.com/*\n"
                + "// @match        https://*.example.org/path/*\n"
                + "// @include      /https?://test\\.example/.*/\n"
                + "// @exclude      https://example.com/private/*\n"
                + "// @run-at       document-start\n"
                + "// @noframes\n"
                + "// @grant        GM_getValue\n"
                + "// @grant        GM_xmlhttpRequest\n"
                + "// @require      https://example.com/library.js\n"
                + "// @resource     styles https://example.com/style.css\n"
                + "// @updateURL    https://example.com/script.meta.js\n"
                + "// @downloadURL  https://example.com/script.user.js\n"
                + "// ==/UserScript==\n"
                + "console.log('hi');\n");

        UserScriptParser.Result result = UserScriptParser.parse(script);

        assertTrue(result.valid);
        assertTrue(result.errors.isEmpty());
        assertTrue(result.warnings.isEmpty());
        assertEquals("Example Script", script.getName());
        assertEquals("https://example.com/", script.getNameSpace());
        assertEquals("1.2.3", script.getVersion());
        assertEquals("Example userscript", script.getDescription());
        assertEquals("Author", script.getAuthor());
        assertEquals("https://example.com/icon.png", script.getIconUrl());
        assertEquals(2, script.getMatchPatterns().size());
        assertEquals(1, script.getIncludePatterns().size());
        assertEquals(1, script.getExcludePatterns().size());
        assertEquals(UserScript.DOC_START, script.getRunAt());
        assertTrue(script.isNoFrames());
        assertEquals(2, script.getGrants().size());
        assertEquals(1, script.getRequireUrls().size());
        assertEquals(1, script.getResources().size());
        assertEquals("styles", script.getResources().get(0).name);
        assertEquals("https://example.com/style.css", script.getResources().get(0).url);
        assertEquals("https://example.com/script.meta.js", script.getUpdateUrl());
        assertEquals("https://example.com/script.user.js", script.getDownloadUrl());
        assertTrue(script.getMetadataWarnings().isEmpty());
    }

    @Test
    public void reportsUnknownAndInvalidMetadataWithoutThrowing() {
        UserScript script = new UserScript();
        script.setScript("// ==UserScript==\n"
                + "// @name Weird\n"
                + "// @match not-a-pattern\n"
                + "// @include https://ok.example/*\n"
                + "// @exclude /[invalid/\n"
                + "// @run-at impossible\n"
                + "// @grant GM_doesNotExist\n"
                + "// @require file:///sdcard/evil.js\n"
                + "// @resource broken\n"
                + "// @icon javascript:alert(1)\n"
                + "// @updateURL ftp://bad.example/x\n"
                + "// @homepageURL https://example.com\n"
                + "// ==/UserScript==\n"
                + "console.log('x');\n");

        UserScriptParser.Result result = UserScriptParser.parse(script);

        assertTrue(result.valid);
        assertFalse(result.warnings.isEmpty());
        assertTrue(contains(result.warnings, "Invalid @match"));
        assertTrue(contains(result.warnings, "Unsupported metadata directive @homepageURL"));
        assertTrue(contains(result.warnings, "Unsupported @grant: GM_doesNotExist"));
        assertTrue(contains(result.warnings, "Invalid @run-at"));
        assertTrue(contains(result.warnings, "Invalid @require URL"));
        assertTrue(contains(result.warnings, "Invalid @resource"));
        assertTrue(contains(result.warnings, "Invalid @icon URL"));
        assertTrue(contains(result.warnings, "Invalid @updateURL"));
        assertEquals(0, script.getMatchPatterns().size());
        assertEquals(1, script.getIncludePatterns().size());
        assertEquals(0, script.getExcludePatterns().size());
        assertEquals(UserScript.DOC_END, script.getRunAt());
        assertEquals(1, script.getGrants().size());
        assertEquals(0, script.getRequireUrls().size());
    }

    @Test
    public void missingHeaderIsInvalid() {
        UserScript script = new UserScript();
        script.setScript("alert('not a userscript');");
        UserScriptParser.Result result = UserScriptParser.parse(script);
        assertFalse(result.valid);
        assertTrue(contains(result.errors, "Missing ==UserScript== metadata header"));
    }

    @Test
    public void missingTerminatorAndRulesProduceWarnings() {
        UserScript script = new UserScript();
        script.setScript("// ==UserScript==\n"
                + "// @name OnlyName\n"
                + "console.log('x');\n");
        UserScriptParser.Result result = UserScriptParser.parse(script);
        assertFalse(result.valid);
        assertTrue(contains(result.errors, "Missing ==/UserScript== metadata terminator"));
        assertTrue(contains(result.warnings, "No @match or @include rules"));
    }

    @Test
    public void parsesModernGrantAliasesAndDefaultRunAt() {
        UserScript script = new UserScript();
        script.setScript("// ==UserScript==\n"
                + "// @name Modern\n"
                + "// @match https://example.com/*\n"
                + "// @grant GM.getValue\n"
                + "// @grant GM.setValue\n"
                + "// ==/UserScript==\n"
                + "GM.getValue('k');\n");
        UserScriptParser.Result result = UserScriptParser.parse(script);
        assertTrue(result.valid);
        assertTrue(result.warnings.isEmpty());
        assertEquals(UserScript.DOC_END, script.getRunAt());
        assertEquals(2, script.getGrants().size());
        assertTrue(UserScriptPermissionManager.isSupportedGrant("GM.getValue"));
    }

    private static boolean contains(java.util.List<String> values, String needle) {
        for (String value : values) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
