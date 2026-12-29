package com.kaori.browser.userscript;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.kaori.browser.database.UserScript;

import org.junit.Test;

public class UserScriptInstallerAndHttpTest {

    @Test
    public void resolvesGithubBlobAndRawUrls() {
        assertEquals("https://raw.githubusercontent.com/owner/repo/main/src/test.user.js",
                UserScriptInstaller.resolveInstallUrl(
                        "https://github.com/owner/repo/blob/main/src/test.user.js"));
        assertEquals("https://raw.githubusercontent.com/owner/repo/dev/a/b.js",
                UserScriptInstaller.resolveInstallUrl(
                        "https://github.com/owner/repo/raw/dev/a/b.js"));
        assertEquals("https://example.com/a.user.js",
                UserScriptInstaller.resolveInstallUrl("https://example.com/a.user.js"));
        assertEquals("https://raw.githubusercontent.com/o/r/main/x.js",
                UserScriptInstaller.resolveInstallUrl(
                        "https://github.com/o/r/blob/main/x.js?raw=true"));
        assertEquals("https://github.com/owner/repo",
                UserScriptInstaller.resolveInstallUrl("https://github.com/owner/repo"));
    }

    @Test
    public void rejectsHtmlAndMalformedScripts() {
        try {
            UserScriptInstaller.fromSource("<!DOCTYPE html><html>error</html>", "", "source");
            fail("HTML should be rejected");
        } catch (UserScriptInstaller.InstallException expected) {
            assertTrue(expected.getMessage().contains("HTML"));
        }
        try {
            UserScriptInstaller.fromSource("alert('no metadata');", "", "source");
            fail("Missing metadata should be rejected");
        } catch (UserScriptInstaller.InstallException expected) {
            assertTrue(expected.getMessage().contains("==UserScript=="));
        }
        try {
            UserScriptInstaller.fromSource("// ==UserScript==\n// @match https://x/*\n// ==/UserScript==",
                    "", "source");
            fail("Missing name should be rejected");
        } catch (UserScriptInstaller.InstallException expected) {
            assertTrue(expected.getMessage().contains("@name"));
        }
    }

    @Test
    public void acceptsValidSourceAndCollectsWarnings() throws Exception {
        String source = "// ==UserScript==\n"
                + "// @name Demo\n"
                + "// @version 1.0.0\n"
                + "// @match https://example.com/*\n"
                + "// @grant GM_getValue\n"
                + "// @homepage https://example.com\n"
                + "// ==/UserScript==\n"
                + "console.log(GM_getValue('x'));\n";
        UserScriptInstaller.Candidate candidate =
                UserScriptInstaller.fromSource(source, "https://example.com/demo.user.js", "url");
        assertEquals("Demo", candidate.script.getName());
        assertEquals("1.0.0", candidate.script.getVersion());
        assertEquals("url", candidate.sourceKind);
        assertFalse(candidate.warnings.isEmpty());
        assertTrue(candidate.warnings.toString().contains("Unsupported metadata"));
    }

    @Test
    public void detectsMetaOnlyUpdateFile() {
        assertTrue(UserScriptUpdateManager.isMetaOnly(
                "// ==UserScript==\n// @name A\n// @version 2\n// ==/UserScript==\n"));
        assertFalse(UserScriptUpdateManager.isMetaOnly(
                "// ==UserScript==\n// @name A\n// ==/UserScript==\nconsole.log('body');\n"));
    }

    @Test
    public void validatesHttpHelpersAndRedaction() {
        assertTrue(UserScriptHttp.isHttpUrl("https://example.com/a"));
        assertTrue(UserScriptHttp.isHttpUrl("http://example.com/a"));
        assertFalse(UserScriptHttp.isHttpUrl("file:///sdcard/a.js"));
        assertFalse(UserScriptHttp.isHttpUrl("javascript:alert(1)"));
        assertFalse(UserScriptHttp.isHttpUrl(""));
        assertTrue(UserScriptHttp.isHtmlContentType("text/html; charset=utf-8"));
        assertFalse(UserScriptHttp.isHtmlContentType("application/javascript"));
        assertTrue(UserScriptHttp.looksLikeHtml("  <!doctype html><html>"));
        assertFalse(UserScriptHttp.looksLikeHtml("// ==UserScript=="));

        String redacted = UserScriptLogManager.redact(
                "token=abc123 password: hunter2 Cookie: SESSION=xyz normal=ok");
        assertFalse(redacted.contains("abc123"));
        assertFalse(redacted.contains("hunter2"));
        assertFalse(redacted.contains("SESSION=xyz"));
        assertTrue(redacted.contains("normal=ok"));
    }

    @Test
    public void detectsDuplicateScriptsByIdentityOrUrl() throws Exception {
        UserScript existing = new UserScript();
        existing.setScript("// ==UserScript==\n// @name Same\n// @namespace ns\n"
                + "// @version 1.0\n// @match https://example.com/*\n// ==/UserScript==\n");
        UserScriptParser.parse(existing);
        existing.setSourceUrl("https://example.com/a.user.js");
        UserScriptInstaller.Candidate candidate = UserScriptInstaller.fromSource(
                "// ==UserScript==\n// @name Same\n// @namespace ns\n// @version 2.0\n"
                        + "// @match https://example.com/*\n// ==/UserScript==\n",
                "https://other.example/a.user.js", "url");
        assertEquals(existing, UserScriptInstaller.findDuplicate(
                java.util.Collections.singletonList(existing), candidate));

        UserScriptInstaller.Candidate byUrl = UserScriptInstaller.fromSource(
                "// ==UserScript==\n// @name Different\n// @namespace other\n// @version 1\n"
                        + "// @match https://example.com/*\n// ==/UserScript==\n",
                "https://example.com/a.user.js", "url");
        assertEquals(existing, UserScriptInstaller.findDuplicate(
                java.util.Collections.singletonList(existing), byUrl));
    }

    @Test
    public void proposedUpdatePreservesIdentityAndBackup() throws Exception {
        UserScript existing = new UserScript();
        existing.setId(42);
        existing.setRank(3);
        existing.setActive(true);
        existing.setScript("// ==UserScript==\n// @name A\n// @version 1.0\n"
                + "// @match https://example.com/*\n// @grant GM_getValue\n// ==/UserScript==\nold();\n");
        existing.setInstalledAt(1000);
        existing.setOriginalScript(existing.getScript());
        existing.setApprovedGrants(java.util.Arrays.asList("GM_getValue"));
        UserScriptParser.parse(existing);

        UserScriptUpdateManager.CheckResult result = new UserScriptUpdateManager.CheckResult();
        result.oldVersion = "1.0";
        result.newVersion = "2.0";
        result.etag = "etag-new";
        result.lastModified = "lm-new";
        result.candidateScript = new UserScript();
        result.candidateScript.setScript("// ==UserScript==\n// @name A\n// @version 2.0\n"
                + "// @match https://example.com/*\n// @grant GM_getValue\n// ==/UserScript==\nnew();\n");
        UserScriptParser.parse(result.candidateScript);

        UserScript proposed = UserScriptUpdateManager.proposedUpdate(existing, result,
                java.util.Arrays.asList("GM_getValue"));
        assertEquals(42, proposed.getId());
        assertEquals(3, proposed.getRank());
        assertTrue(proposed.isActive());
        assertEquals(1000, proposed.getInstalledAt());
        assertEquals("2.0", proposed.getVersion());
        assertTrue(proposed.getBackupScript().contains("old();"));
        assertEquals("1.0", proposed.getBackupVersion());
        assertEquals(existing.getOriginalScript(), proposed.getOriginalScript());
        assertEquals("etag-new", proposed.getEtag());
        assertEquals(java.util.Arrays.asList("GM_getValue"), proposed.getApprovedGrants());
    }
}
