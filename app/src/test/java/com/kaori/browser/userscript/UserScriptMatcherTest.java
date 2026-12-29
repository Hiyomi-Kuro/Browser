package com.kaori.browser.userscript;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.kaori.browser.database.UserScript;

import org.junit.Test;

public class UserScriptMatcherTest {

    private static UserScript script(String metadata) {
        UserScript script = new UserScript();
        script.setScript("// ==UserScript==\n// @name Test\n" + metadata
                + "// ==/UserScript==\n");
        UserScriptParser.parse(script);
        return script;
    }

    @Test
    public void matchesMultipleMatchPatterns() {
        UserScript s = script("// @match https://example.com/*\n"
                + "// @match https://*.example.org/app/*\n");
        assertTrue(UserScriptMatcher.matches(s, "https://example.com/"));
        assertTrue(UserScriptMatcher.matches(s, "https://example.com/a/b?x=1"));
        assertTrue(UserScriptMatcher.matches(s, "https://example.org/app/home"));
        assertTrue(UserScriptMatcher.matches(s, "https://sub.example.org/app/home"));
        assertFalse(UserScriptMatcher.matches(s, "http://example.com/"));
        assertFalse(UserScriptMatcher.matches(s, "https://notexample.org/app/"));
        assertFalse(UserScriptMatcher.matches(s, "https://example.org/other"));
    }

    @Test
    public void excludesOverrideMatchesAndIncludes() {
        UserScript s = script("// @match https://example.com/*\n"
                + "// @include https://other.example/*\n"
                + "// @exclude https://example.com/private/*\n"
                + "// @exclude /.*secret.*/\n");
        assertTrue(UserScriptMatcher.matches(s, "https://example.com/public/page"));
        assertTrue(UserScriptMatcher.matches(s, "https://other.example/page"));
        assertFalse(UserScriptMatcher.matches(s, "https://example.com/private/page"));
        assertFalse(UserScriptMatcher.matches(s, "https://example.com/secret-page"));
        assertFalse(UserScriptMatcher.matches(s, "https://other.example/secret"));
    }

    @Test
    public void supportsWildcardSchemesAllUrlsAndRegexIncludes() {
        UserScript s = script("// @match *://*.example.com/*\n");
        assertTrue(UserScriptMatcher.matches(s, "http://example.com/x"));
        assertTrue(UserScriptMatcher.matches(s, "https://sub.example.com/x"));
        assertFalse(UserScriptMatcher.matches(s, "ftp://sub.example.com/x"));

        UserScript all = script("// @match <all_urls>\n");
        assertTrue(UserScriptMatcher.matches(all, "https://anything.test/a"));
        assertTrue(UserScriptMatcher.matches(all, "file:///sdcard/a.html"));
        assertFalse(UserScriptMatcher.matches(all, "javascript:alert(1)"));

        UserScript regex = script("// @include /^https:\\/\\/foo\\.example\\/\\d+$/\n");
        assertTrue(UserScriptMatcher.matches(regex, "https://foo.example/123"));
        assertFalse(UserScriptMatcher.matches(regex, "https://foo.example/abc"));
    }

    @Test
    public void rejectsInvalidPatternsAndInvalidUrls() {
        assertFalse(UserScriptMatcher.isValidMatchPattern("not a pattern"));
        assertFalse(UserScriptMatcher.isValidMatchPattern("://example.com/*"));
        assertFalse(UserScriptMatcher.isValidIncludePattern("/[bad/"));
        assertFalse(UserScriptMatcher.matches(script("// @match https://example.com/*\n"), ""));
        assertFalse(UserScriptMatcher.matches(script("// @match https://example.com/*\n"), null));
    }

    @Test
    public void disabledHostsAndTempDisableTakeEffect() {
        UserScript s = script("// @match https://*.example.com/*\n");
        s.getDisabledHosts().add("bad.example.com");
        assertFalse(UserScriptMatcher.matches(s, "https://bad.example.com/x"));
        assertTrue(UserScriptMatcher.matches(s, "https://good.example.com/x"));

        UserScript suffix = script("// @match https://*.example.com/*\n");
        suffix.getDisabledHosts().add("*.example.com");
        assertFalse(UserScriptMatcher.matches(suffix, "https://example.com/x"));
        assertFalse(UserScriptMatcher.matches(suffix, "https://a.example.com/x"));

        UserScript temp = script("// @match https://example.com/*\n");
        temp.setTempDisabled(true);
        assertFalse(UserScriptMatcher.matches(temp, "https://example.com/"));
    }

    @Test
    public void extractsHostAndBuildsJsMatcher() {
        assertEquals("example.com", UserScriptMatcher.hostOf("https://user:pass@example.com:8443/a"));
        assertEquals("", UserScriptMatcher.hostOf("not a url"));
        UserScript s = script("// @match https://example.com/private/*\n"
                + "// @exclude https://example.com/private/skip\n");
        String js = UserScriptMatcher.jsMatcherExpression(s);
        assertTrue(js.startsWith("(function(url){"));
        assertTrue(js.contains("new RegExp"));
        assertTrue(js.contains("disabled"));
    }
}
