package com.kaori.browser.userscript;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.kaori.browser.database.UserScript;

import org.junit.Test;

import java.util.Arrays;

public class UserScriptCodeBuilderTest {

    private static UserScript script(String metadata, String body) {
        UserScript s = new UserScript();
        s.setId(11);
        s.setName("Builder Test");
        s.setScript("// ==UserScript==\n// @name Builder Test\n"
                + "// @match https://example.com/*\n" + metadata
                + "// ==/UserScript==\n" + body + "\n");
        UserScriptParser.parse(s);
        return s;
    }

    @Test
    public void onlyEmitsDeclaredAndApprovedApis() {
        UserScript s = script("// @grant GM_getValue\n// @grant GM_setValue\n", "GM_getValue('a');");
        s.setApprovedGrants(Arrays.asList("GM_getValue", "GM_setValue"));
        String js = UserScriptCodeBuilder.buildJavascript(s, "tok-1",
                new UserScriptDependencyManager.Bundle());
        assertTrue(js.contains("GM_getValue=function"));
        assertTrue(js.contains("GM_setValue=function"));
        assertFalse(js.contains("GM_deleteValue=function"));
        assertFalse(js.contains("GM_xmlhttpRequest=function"));
        assertFalse(js.contains("__US_BRIDGE.xhr"));
        assertTrue(js.contains("reportStart"));
        assertTrue(js.contains("reportRun"));

        s.setApprovedGrants(Arrays.asList("GM_getValue"));
        String js2 = UserScriptCodeBuilder.buildJavascript(s, "tok-2",
                new UserScriptDependencyManager.Bundle());
        assertTrue(js2.contains("GM_getValue=function"));
        assertFalse(js2.contains("GM_setValue=function"));
    }

    @Test
    public void deniedHighRiskApiIsNotExposed() {
        UserScript s = script("// @grant GM_xmlhttpRequest\n", "console.log('x');");
        s.setApprovedGrants(Arrays.asList());
        String js = UserScriptCodeBuilder.buildJavascript(s, "tok", new UserScriptDependencyManager.Bundle());
        assertFalse(js.contains("GM_xmlhttpRequest=function"));
        assertFalse(js.contains("__US_BRIDGE.xhr"));
        assertFalse(js.contains("__US_CALLBACKS"));

        s.setApprovedGrants(Arrays.asList("GM_xmlhttpRequest"));
        String granted = UserScriptCodeBuilder.buildJavascript(s, "tok",
                new UserScriptDependencyManager.Bundle());
        assertTrue(granted.contains("GM_xmlhttpRequest=function"));
        assertTrue(granted.contains("__US_BRIDGE.xhr"));
        assertTrue(granted.contains("abortXhr"));
    }

    @Test
    public void grantNoneUsesPageContextWithoutGmDefinitions() {
        UserScript s = script("// @grant none\n", "window.pageValue = 1;");
        s.setApprovedGrants(Arrays.asList("none"));
        String js = UserScriptCodeBuilder.buildJavascript(s, "tok", new UserScriptDependencyManager.Bundle());
        assertFalse(js.contains("__US_BRIDGE.getValue"));
        assertFalse(js.contains("GM_getValue"));
        assertTrue(js.contains("window.pageValue = 1;"));
        assertTrue(js.contains("if(!__US_MATCH(String(location.href)))return;"));
    }

    @Test
    public void modernPromiseApisAndMenuCommands() {
        UserScript s = script("// @grant GM.getValue\n// @grant GM.setValue\n"
                + "// @grant GM.registerMenuCommand\n", "GM.getValue('k');");
        s.setApprovedGrants(Arrays.asList("GM.getValue", "GM.setValue", "GM.registerMenuCommand"));
        String js = UserScriptCodeBuilder.buildJavascript(s, "tok", new UserScriptDependencyManager.Bundle());
        assertTrue(js.contains("GM.getValue=function"));
        assertTrue(js.contains("Promise.resolve"));
        assertTrue(js.contains("GM.registerMenuCommand=function"));
        assertTrue(js.contains("registerMenuCommand"));
    }

    @Test
    public void includesScheduleNoframesDependenciesAndResources() {
        UserScript s = script("// @run-at document-body\n// @noframes\n"
                + "// @grant GM_getResourceText\n"
                + "// @require https://cdn.example/a.js\n"
                + "// @require https://cdn.example/b.js\n"
                + "// @resource style https://cdn.example/style.css\n", "run();");
        s.setApprovedGrants(Arrays.asList("GM_getResourceText"));
        UserScriptDependencyManager.Bundle bundle = new UserScriptDependencyManager.Bundle();
        bundle.requires.put("https://cdn.example/a.js", "var A=1;");
        bundle.requires.put("https://cdn.example/b.js", "var B=2;");
        bundle.resourceText.put("style", "body{color:red}");
        bundle.resourceType.put("style", "text/css");
        String js = UserScriptCodeBuilder.buildJavascript(s, "tok", bundle);

        assertTrue(js.contains("window.top!==window"));
        assertTrue(js.contains("MutationObserver"));
        assertTrue(js.contains("document.body"));
        assertTrue(js.indexOf("var A=1;") < js.indexOf("var B=2;"));
        assertTrue(js.contains("\"style\""));
        assertTrue(js.contains("data:text/css;charset=utf-8;base64,"));
        assertTrue(js.contains("GM_getResourceText=function"));
    }

    @Test
    public void schedulesDocumentEndAndIdle() {
        UserScript end = script("// @run-at document-end\n", "x();");
        String endJs = UserScriptCodeBuilder.buildJavascript(end, "t",
                new UserScriptDependencyManager.Bundle());
        assertTrue(endJs.contains("DOMContentLoaded"));

        UserScript idle = script("// @run-at document-idle\n", "x();");
        String idleJs = UserScriptCodeBuilder.buildJavascript(idle, "t",
                new UserScriptDependencyManager.Bundle());
        assertTrue(idleJs.contains("requestIdleCallback"));
        assertTrue(idleJs.contains("addEventListener('load'"));
    }
}
