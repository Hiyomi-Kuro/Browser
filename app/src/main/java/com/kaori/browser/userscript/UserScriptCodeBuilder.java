package com.kaori.browser.userscript;

import com.kaori.browser.database.UserScript;
import com.kaori.browser.database.UserScriptResource;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/**
 * Builds the JavaScript injected for one userscript. It is deliberately kept
 * free of Android classes so the generated wrapper and permission gating can
 * be covered by local unit tests.
 */
public final class UserScriptCodeBuilder {

    private UserScriptCodeBuilder() {
    }

    public static String buildJavascript(UserScript script, String token,
                                         UserScriptDependencyManager.Bundle dependencies) {
        boolean wrapper = UserScriptPermissionManager.usesGrantWrapper(script);
        StringBuilder out = new StringBuilder();
        out.append("(function(){\n");
        // Capture the native bridge before any page script can replace it.
        out.append("var __US_NATIVE_BRIDGE=window.UserScriptBridge;\n");
        out.append("var __US_MATCH=").append(UserScriptMatcher.jsMatcherExpression(script)).append(";\n");
        out.append("if(!__US_MATCH(String(location.href)))return;\n");
        if (script.isNoFrames()) {
            out.append("try{if(window.top!==window)return;}catch(e){return;}\n");
        }
        out.append("var __US_STATE=null;\n");
        out.append("try{__US_STATE=window.__kaoriUsState;if(!__US_STATE){__US_STATE={injected:{}};")
                .append("Object.defineProperty(window,'__kaoriUsState',{value:__US_STATE,configurable:false,writable:false});}}")
                .append("catch(e){__US_STATE=window.__kaoriUsState||{injected:{}};}\n");
        out.append("var __US_ID=").append(script.getId()).append(";\n");
        out.append("function __US_RUN(){\n");
        out.append("  var __US_URL=String(location.href);\n");
        out.append("  if(!__US_MATCH(__US_URL))return;\n");
        out.append("  if(__US_STATE.injected[__US_ID])return;\n");
        out.append("  __US_STATE.injected[__US_ID]=1;\n");
        out.append("  var __US_BRIDGE=__US_NATIVE_BRIDGE;\n");
        out.append("  var __US_TOKEN=").append(json(token)).append(";\n");
        out.append("  var __US_NAME=").append(json(script.getName())).append(";\n");
        out.append("  function __US_REPORT(ok,msg,stack){try{if(__US_BRIDGE&&__US_TOKEN){")
                .append("__US_BRIDGE.reportRun(__US_TOKEN,ok?'ok':'error',String(msg||''),String(stack||''),__US_URL);}}catch(e){}}\n");
        out.append("  try{if(__US_BRIDGE&&__US_TOKEN)__US_BRIDGE.reportStart(__US_TOKEN,__US_URL);}catch(e){}\n");
        out.append("  try{\n");

        if (wrapper) {
            appendGrantDefinitions(out, script, dependencies);
            out.append("\n").append(requirePrelude(script, dependencies)).append("\n");
        } else {
            out.append(requirePrelude(script, dependencies)).append("\n");
        }
        out.append(script.getScript()).append("\n");
        out.append("\n  __US_REPORT(true,'','');\n");
        out.append("  }catch(e){__US_REPORT(false,(e&&e.message)||String(e),(e&&e.stack)||'');")
                .append("try{console.error('[UserScript "+ scriptIdSafe(script) + "]',e);}catch(_){}}\n");
        out.append("}\n");

        String runAt = script.getRunAt();
        if (UserScript.DOC_START.equals(runAt)) {
            out.append("__US_RUN();\n");
        } else if (UserScript.DOC_BODY.equals(runAt)) {
            out.append("if(document.body){__US_RUN();}else{")
                    .append("var __US_BODY_DONE=false;function __US_BODY_GO(){if(__US_BODY_DONE)return;")
                    .append("if(document.body||document.readyState!=='loading'){")
                    .append("if(document.body||document.readyState==='interactive'||document.readyState==='complete'){")
                    .append("__US_BODY_DONE=true;__US_RUN();}}}")
                    .append("try{var __US_OBS=new MutationObserver(function(){if(document.body)__US_BODY_GO();});")
                    .append("__US_OBS.observe(document.documentElement||document,{childList:true,subtree:true});")
                    .append("}catch(e){}")
                    .append("document.addEventListener('DOMContentLoaded',__US_BODY_GO,{once:true});")
                    .append("__US_BODY_GO();}\n");
        } else if (UserScript.DOC_IDLE.equals(runAt)) {
            out.append("function __US_IDLE_RUN(){var f=function(){__US_RUN();};")
                    .append("if(typeof requestIdleCallback==='function'){requestIdleCallback(f,{timeout:1000});}")
                    .append("else{setTimeout(f,0);}}\n");
            out.append("if(document.readyState==='complete'){__US_IDLE_RUN();}")
                    .append("else{window.addEventListener('load',__US_IDLE_RUN,{once:true});}\n");
        } else {
            // document-end (default): DOMContentLoaded if still loading.
            out.append("if(document.readyState==='loading'){")
                    .append("document.addEventListener('DOMContentLoaded',__US_RUN,{once:true});}")
                    .append("else{__US_RUN();}\n");
        }
        out.append("})();\n");
        out.append("//# sourceURL=userscript-").append(script.getId()).append(".user.js\n");
        return out.toString();
    }

    private static String scriptIdSafe(UserScript script) {
        return String.valueOf(script.getId());
    }

    private static String requirePrelude(UserScript script,
                                         UserScriptDependencyManager.Bundle dependencies) {
        StringBuilder out = new StringBuilder();
        if (dependencies != null) {
            for (String url : script.getRequireUrls()) {
                String source = dependencies.requires.get(url);
                if (source == null) {
                    continue;
                }
                out.append("\n/* @require ").append(url.replace("*/", "* /")).append(" */\n")
                        .append(source).append("\n");
            }
        }
        return out.toString();
    }

    private static void appendGrantDefinitions(StringBuilder js, UserScript script,
                                               UserScriptDependencyManager.Bundle dependencies) {
        js.append("  var __US_CALLBACKS={};\n");
        js.append("  var __US_MENU_IDS={};\n");
        js.append("  var __US_SEQ=0;\n");
        js.append("  function __US_PARSE(raw,fallback){if(raw===null||typeof raw==='undefined')return fallback;")
                .append("try{return JSON.parse(raw);}catch(e){return fallback;}}\n");
        js.append("  function __US_ENCODE(value){var raw=JSON.stringify(value);")
                .append("if(typeof raw==='undefined')throw new TypeError('Unsupported userscript value');return raw;}\n");
        js.append("  var __US_CHANNEL=null;try{if(__US_BRIDGE)__US_CHANNEL=__US_BRIDGE.registerChannel(__US_TOKEN);}catch(e){}\n");
        js.append("  if(__US_CHANNEL){window[__US_CHANNEL]=function(id,payload){var cb=__US_CALLBACKS[id];")
                .append("if(cb){delete __US_CALLBACKS[id];try{cb(payload);}catch(e){")
                .append("try{if(window.console)console.error('[UserScript callback]',e);}catch(_){}}}}};\n");

        if (granted(script, "unsafeWindow")) {
            js.append("  var unsafeWindow=window;\n");
        }
        if (granted(script, "GM_getValue")) {
            js.append("  var GM_getValue=function(key,defaultValue){return __US_PARSE(__US_BRIDGE.getValue(__US_TOKEN,String(key)),defaultValue);};\n");
        }
        if (granted(script, "GM_setValue")) {
            js.append("  var GM_setValue=function(key,value){return __US_BRIDGE.setValue(__US_TOKEN,String(key),__US_ENCODE(value));};\n");
        }
        if (granted(script, "GM_deleteValue")) {
            js.append("  var GM_deleteValue=function(key){return __US_BRIDGE.deleteValue(__US_TOKEN,String(key));};\n");
        }
        if (granted(script, "GM_listValues")) {
            js.append("  var GM_listValues=function(){return __US_PARSE(__US_BRIDGE.listValues(__US_TOKEN),[]);};\n");
        }
        if (granted(script, "GM_addStyle")) {
            js.append("  var GM_addStyle=").append(addStyleFunction()).append(";\n");
        }
        if (granted(script, "GM_log")) {
            js.append("  var GM_log=function(){var a=Array.prototype.slice.call(arguments);")
                    .append("try{console.log.apply(console,a);}catch(e){}")
                    .append("try{__US_BRIDGE.log(__US_TOKEN,__US_NAME,a.map(function(x){try{return String(x);}catch(e){return '[object]';}}).join(' '));}catch(e){}")
                    .append("return undefined;};\n");
        }
        if (granted(script, "GM_openInTab")) {
            js.append("  var GM_openInTab=function(url,options){var active=!(options&&options.active===false);")
                    .append("__US_BRIDGE.openInTab(__US_TOKEN,String(url),active);return null;};\n");
        }
        if (granted(script, "GM_setClipboard")) {
            js.append("  var GM_setClipboard=function(text,info){__US_BRIDGE.setClipboard(__US_TOKEN,String(text));};\n");
        }
        if (granted(script, "GM_info")) {
            js.append("  var GM_info=").append(gmInfo(script)).append(";\n");
        }
        if (granted(script, "GM_registerMenuCommand")) {
            js.append("  var GM_registerMenuCommand=function(name,callback,accessKey){")
                    .append("var cb='m'+(++__US_SEQ);__US_CALLBACKS[cb]=callback;")
                    .append("var id=__US_BRIDGE.registerMenuCommand(__US_TOKEN,String(name),cb);")
                    .append("__US_MENU_IDS[id]=cb;return id;};\n");
        }
        if (granted(script, "GM_unregisterMenuCommand")) {
            js.append("  var GM_unregisterMenuCommand=function(id){var key=String(id);")
                    .append("if(__US_MENU_IDS[key])delete __US_CALLBACKS[__US_MENU_IDS[key]];")
                    .append("delete __US_MENU_IDS[key];return __US_BRIDGE.unregisterMenuCommand(__US_TOKEN,key);};\n");
        }
        if (granted(script, "GM_xmlhttpRequest")) {
            js.append("  var GM_xmlhttpRequest=").append(legacyXhrFunction()).append(";\n");
        }
        if (granted(script, "GM_notification")) {
            js.append("  var GM_notification=function(details,ondone){")
                    .append("var opts=(typeof details==='string')?{text:details}:details||{};")
                    .append("var id='n'+(++__US_SEQ);")
                    .append("__US_BRIDGE.notification(__US_TOKEN,id,String(opts.title||''),String(opts.text||opts.message||''),String(opts.image||''));")
                    .append("return id;};\n");
        }
        if (granted(script, "GM_getResourceText") || granted(script, "GM_getResourceURL") || granted(script, "GM.getResourceUrl")) {
            js.append("  var __US_RESOURCES=").append(resourcesJson(script, dependencies)).append(";\n");
        }
        if (granted(script, "GM_getResourceText")) {
            js.append("  var GM_getResourceText=function(name){var r=__US_RESOURCES[String(name)];return r?r.text:null;};\n");
        }
        if (granted(script, "GM_getResourceURL")) {
            js.append("  var GM_getResourceURL=function(name){var r=__US_RESOURCES[String(name)];return r?r.url:null;};\n");
        }

        boolean modern = false;
        for (String grant : script.getApprovedGrants()) {
            if (grant != null && grant.startsWith("GM.")) {
                modern = true;
                break;
            }
        }
        if (modern) {
            js.append("  var GM={};\n");
            if (granted(script, "GM.getValue")) {
                js.append("  GM.getValue=function(key,defaultValue){return Promise.resolve(__US_PARSE(__US_BRIDGE.getValue(__US_TOKEN,String(key)),defaultValue));};\n");
            }
            if (granted(script, "GM.setValue")) {
                js.append("  GM.setValue=function(key,value){try{__US_BRIDGE.setValue(__US_TOKEN,String(key),__US_ENCODE(value));return Promise.resolve();}catch(e){return Promise.reject(e);}};\n");
            }
            if (granted(script, "GM.deleteValue")) {
                js.append("  GM.deleteValue=function(key){__US_BRIDGE.deleteValue(__US_TOKEN,String(key));return Promise.resolve();};\n");
            }
            if (granted(script, "GM.listValues")) {
                js.append("  GM.listValues=function(){return Promise.resolve(__US_PARSE(__US_BRIDGE.listValues(__US_TOKEN),[]));};\n");
            }
            if (granted(script, "GM.addStyle")) {
                js.append("  GM.addStyle=function(css){return Promise.resolve((").append(addStyleFunction()).append(")(css));};\n");
            }
            if (granted(script, "GM.log")) {
                js.append("  GM.log=function(){var a=Array.prototype.slice.call(arguments);")
                        .append("try{console.log.apply(console,a);}catch(e){}")
                        .append("try{__US_BRIDGE.log(__US_TOKEN,__US_NAME,a.map(function(x){return String(x);}).join(' '));}catch(e){}")
                        .append("return Promise.resolve();};\n");
            }
            if (granted(script, "GM.openInTab")) {
                js.append("  GM.openInTab=function(url,options){var active=!(options&&options.active===false);")
                        .append("__US_BRIDGE.openInTab(__US_TOKEN,String(url),active);return Promise.resolve(null);};\n");
            }
            if (granted(script, "GM.setClipboard")) {
                js.append("  GM.setClipboard=function(text,info){__US_BRIDGE.setClipboard(__US_TOKEN,String(text));return Promise.resolve();};\n");
            }
            if (granted(script, "GM.info")) {
                js.append("  GM.info=").append(gmInfo(script)).append(";\n");
            }
            if (granted(script, "GM.registerMenuCommand")) {
                if (!granted(script, "GM_registerMenuCommand")) {
                    // menu callback id map is already emitted only with legacy register;
                    // define here to keep modern APIs independent.
                }
                js.append("  GM.registerMenuCommand=function(name,callback,accessKey){")
                        .append("var cb='m'+(++__US_SEQ);__US_CALLBACKS[cb]=callback;")
                        .append("var id=__US_BRIDGE.registerMenuCommand(__US_TOKEN,String(name),cb);")
                        .append("if(typeof __US_MENU_IDS!=='undefined')__US_MENU_IDS[id]=cb;")
                        .append("return Promise.resolve(id);};\n");
            }
            if (granted(script, "GM.unregisterMenuCommand")) {
                js.append("  GM.unregisterMenuCommand=function(id){var key=String(id);")
                        .append("if(typeof __US_MENU_IDS!=='undefined'&&__US_MENU_IDS[key]){delete __US_CALLBACKS[__US_MENU_IDS[key]];delete __US_MENU_IDS[key];}")
                        .append("__US_BRIDGE.unregisterMenuCommand(__US_TOKEN,key);return Promise.resolve();};\n");
            }
            if (granted(script, "GM.xmlHttpRequest")) {
                js.append("  GM.xmlHttpRequest=function(details){return new Promise(function(resolve,reject){")
                        .append("var d=Object.assign({},details||{});")
                        .append("var id='x'+(++__US_SEQ);")
                        .append("__US_CALLBACKS[id]=function(resp){"
                                + "if(resp&&d.responseType==='json'&&typeof resp.responseText==='string'){"
                                + "try{resp.response=JSON.parse(resp.responseText);}catch(e){}}"
                                + "if(resp&&resp.error){reject(resp);}else{resolve(resp);}};")
                        .append("var payload={method:d.method||'GET',url:d.url,headers:d.headers||{},data:d.data,timeout:d.timeout,responseType:d.responseType};")
                        .append("try{__US_BRIDGE.xhr(__US_TOKEN,id,JSON.stringify(payload));}catch(e){delete __US_CALLBACKS[id];reject(e);}")
                        .append("});};\n");
            }
            if (granted(script, "GM.notification")) {
                js.append("  GM.notification=function(details){var opts=(typeof details==='string')?{text:details}:details||{};")
                        .append("var id='n'+(++__US_SEQ);")
                        .append("__US_BRIDGE.notification(__US_TOKEN,id,String(opts.title||''),String(opts.text||opts.message||''),String(opts.image||''));")
                        .append("return Promise.resolve(id);};\n");
            }
            if (granted(script, "GM.getResourceUrl")) {
                js.append("  GM.getResourceUrl=function(name){var r=__US_RESOURCES[String(name)];return Promise.resolve(r?r.url:null);};\n");
            }
        }
    }

    private static boolean granted(UserScript script, String grant) {
        return UserScriptPermissionManager.isGranted(script, grant);
    }

    private static String addStyleFunction() {
        return "function(css){var style=document.createElement('style');style.textContent=String(css);"
                + "var target=document.head||document.documentElement;"
                + "if(target){target.appendChild(style);}else{document.addEventListener('DOMContentLoaded',"
                + "function(){var root=document.head||document.documentElement;if(root)root.appendChild(style);},{once:true});}"
                + "return style;}";
    }

    private static String legacyXhrFunction() {
        return "function(details){if(!details||typeof details!=='object')throw new TypeError('GM_xmlhttpRequest requires details');"
                + "var xhrId='x'+(++__US_SEQ);"
                + "__US_CALLBACKS[xhrId]=function(resp){try{"
                + "if(resp&&details.responseType==='json'&&typeof resp.responseText==='string'){"
                + "try{resp.response=JSON.parse(resp.responseText);}catch(e){}}"
                + "if(resp&&resp.error){if(resp.timeout&&typeof details.ontimeout==='function')details.ontimeout(resp);"
                + "else if(typeof details.onerror==='function')details.onerror(resp);}"
                + "else{if(typeof details.onload==='function')details.onload(resp);}"
                + "if(typeof details.onloadend==='function')details.onloadend(resp);}finally{}};"
                + "var payload={method:details.method||'GET',url:details.url,headers:details.headers||{},"
                + "data:details.data,timeout:details.timeout,responseType:details.responseType};"
                + "try{__US_BRIDGE.xhr(__US_TOKEN,xhrId,JSON.stringify(payload));}catch(e){"
                + "if(typeof details.onerror==='function')details.onerror({error:String(e)});}"
                + "return {abort:function(){try{__US_BRIDGE.abortXhr(__US_TOKEN,xhrId);}catch(e){}}};}";
    }

    private static String gmInfo(UserScript script) {
        StringBuilder info = new StringBuilder("{script:{");
        info.append("name:").append(json(script.getName()))
                .append(",namespace:").append(json(script.getNameSpace()))
                .append(",version:").append(json(script.getVersion()))
                .append(",description:").append(json(script.getDescription()))
                .append(",author:").append(json(script.getAuthor()))
                .append(",matches:").append(jsonArray(script.getMatchPatterns()))
                .append("},scriptHandler:'Kaori Browser',version:'2.0'}");
        return info.toString();
    }

    private static String resourcesJson(UserScript script,
                                        UserScriptDependencyManager.Bundle dependencies) {
        StringBuilder out = new StringBuilder("{");
        boolean first = true;
        for (UserScriptResource resource : script.getResources()) {
            String text = dependencies == null ? null : dependencies.resourceText.get(resource.name);
            if (text == null) {
                continue;
            }
            String type = dependencies.resourceType.get(resource.name);
            if (type == null || type.isEmpty()) {
                type = "application/octet-stream";
            } else {
                int semicolon = type.indexOf(';');
                if (semicolon >= 0) {
                    type = type.substring(0, semicolon);
                }
            }
            String base64 = Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
            String dataUrl = "data:" + type.trim() + ";charset=utf-8;base64," + base64;
            if (!first) {
                out.append(',');
            }
            first = false;
            out.append(json(resource.name)).append(":{text:").append(json(text))
                    .append(",url:").append(json(dataUrl)).append('}');
        }
        out.append('}');
        return out.toString();
    }

    private static String json(String value) {
        return JSONObject.quote(value == null ? "" : value);
    }

    private static String jsonArray(List<String> values) {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(json(values.get(i)));
        }
        out.append(']');
        return out.toString();
    }
}
