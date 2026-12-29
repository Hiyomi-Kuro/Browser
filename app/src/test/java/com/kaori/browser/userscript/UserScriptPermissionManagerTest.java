package com.kaori.browser.userscript;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.kaori.browser.database.UserScript;

import org.junit.Test;

import java.util.Arrays;

public class UserScriptPermissionManagerTest {

    private static UserScript parse(String grants) {
        UserScript script = new UserScript();
        script.setId(7);
        script.setScript("// ==UserScript==\n// @name Test\n"
                + "// @match https://example.com/*\n" + grants
                + "// ==/UserScript==\nconsole.log('x');\n");
        UserScriptParser.parse(script);
        return script;
    }

    @Test
    public void detectsSupportedAndHighRiskGrants() {
        assertTrue(UserScriptPermissionManager.isSupportedGrant("GM_getValue"));
        assertTrue(UserScriptPermissionManager.isSupportedGrant("GM.getValue"));
        assertTrue(UserScriptPermissionManager.isSupportedGrant("GM_xmlhttpRequest"));
        assertTrue(UserScriptPermissionManager.isSupportedGrant("GM.xmlHttpRequest"));
        assertFalse(UserScriptPermissionManager.isSupportedGrant("GM_fakeApi"));
        assertTrue(UserScriptPermissionManager.isHighRisk("GM_xmlhttpRequest"));
        assertTrue(UserScriptPermissionManager.isHighRisk("GM.xmlHttpRequest"));
        assertTrue(UserScriptPermissionManager.isHighRisk("unsafeWindow"));
        assertFalse(UserScriptPermissionManager.isHighRisk("GM_getValue"));
    }

    @Test
    public void declaredButUnapprovedGrantsAreDenied() {
        UserScript script = parse("// @grant GM_getValue\n// @grant GM_xmlhttpRequest\n");
        assertFalse(UserScriptPermissionManager.usesGrantWrapper(script));
        assertFalse(UserScriptPermissionManager.isGranted(script, "GM_getValue"));
        assertFalse(UserScriptPermissionManager.hasCapability(script, "storage.read"));
        assertFalse(UserScriptPermissionManager.hasCapability(script, "xhr"));

        script.setApprovedGrants(Arrays.asList("GM_getValue"));
        assertTrue(UserScriptPermissionManager.usesGrantWrapper(script));
        assertTrue(UserScriptPermissionManager.isGranted(script, "GM_getValue"));
        assertTrue(UserScriptPermissionManager.hasCapability(script, "storage.read"));
        assertFalse(UserScriptPermissionManager.hasCapability(script, "xhr"));
    }

    @Test
    public void grantNoneRunsWithoutWrapperAndUnknownGrantsWarn() {
        UserScript script = parse("// @grant none\n");
        assertFalse(UserScriptPermissionManager.usesGrantWrapper(script));
        script.setApprovedGrants(Arrays.asList("none"));
        assertTrue(UserScriptPermissionManager.isGranted(script, "none"));
        assertFalse(UserScriptPermissionManager.usesGrantWrapper(script));

        UserScript unknown = parse("// @grant GM_unknown\n");
        unknown.setApprovedGrants(Arrays.asList("GM_unknown"));
        assertFalse(UserScriptPermissionManager.usesGrantWrapper(unknown));
        assertFalse(UserScriptPermissionManager.hasCapability(unknown, "xhr"));
        assertEquals(1, UserScriptPermissionManager.unsupportedGrants(unknown).size());
        assertTrue(unknown.getMetadataWarnings().toString().contains("Unsupported @grant"));
    }

    @Test
    public void modernAliasSharesCapabilityButRequiresOwnGrant() {
        UserScript script = parse("// @grant GM.getValue\n");
        script.setApprovedGrants(Arrays.asList("GM.getValue"));
        assertTrue(UserScriptPermissionManager.hasCapability(script, "storage.read"));
        assertTrue(UserScriptPermissionManager.isGranted(script, "GM.getValue"));
        assertFalse(UserScriptPermissionManager.isGranted(script, "GM_getValue"));
    }

    @Test
    public void computesPermissionDiffForUpdates() {
        UserScript oldScript = parse("// @grant GM_getValue\n// @grant GM_addStyle\n");
        UserScript newScript = parse("// @grant GM_getValue\n// @grant GM_xmlhttpRequest\n");
        assertEquals(Arrays.asList("GM_xmlhttpRequest"),
                UserScriptPermissionManager.newlyRequestedGrants(oldScript, newScript));
        assertEquals(Arrays.asList("GM_addStyle"),
                UserScriptPermissionManager.removedGrants(oldScript, newScript));
    }
}
