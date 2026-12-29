package com.kaori.browser.userscript;

import com.kaori.browser.database.UserScript;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Defines the GM APIs this browser actually implements and enforces explicit
 * per-script approval. A grant declared in metadata is never implicitly active
 * until the user has approved it during install or from the script detail UI.
 */
public final class UserScriptPermissionManager {

    public static final class GrantInfo {
        public final String name;
        public final String capability;
        public final boolean highRisk;
        public final String description;

        GrantInfo(String name, String capability, boolean highRisk, String description) {
            this.name = name;
            this.capability = capability;
            this.highRisk = highRisk;
            this.description = description;
        }
    }

    private static final Map<String, GrantInfo> SUPPORTED = new LinkedHashMap<>();

    static {
        add("GM_getValue", "storage.read", false, "Read this script's private values");
        add("GM.getValue", "storage.read", false, "Read this script's private values (Promise API)");
        add("GM_setValue", "storage.write", false, "Write this script's private values");
        add("GM.setValue", "storage.write", false, "Write this script's private values (Promise API)");
        add("GM_deleteValue", "storage.delete", false, "Delete this script's private values");
        add("GM.deleteValue", "storage.delete", false, "Delete this script's private values (Promise API)");
        add("GM_listValues", "storage.list", false, "List this script's stored keys");
        add("GM.listValues", "storage.list", false, "List this script's stored keys (Promise API)");
        add("GM_addStyle", "style", false, "Inject CSS into pages");
        add("GM.addStyle", "style", false, "Inject CSS into pages (Promise API)");
        add("GM_setClipboard", "clipboard", false, "Write text to the clipboard");
        add("GM.setClipboard", "clipboard", false, "Write text to the clipboard (Promise API)");
        add("GM_openInTab", "tab", false, "Open a URL in a new browser tab");
        add("GM.openInTab", "tab", false, "Open a URL in a new browser tab (Promise API)");
        add("GM_registerMenuCommand", "menu", false, "Add an entry to the userscript menu");
        add("GM.registerMenuCommand", "menu", false, "Add an entry to the userscript menu (Promise API)");
        add("GM_unregisterMenuCommand", "menu", false, "Remove an entry from the userscript menu");
        add("GM.unregisterMenuCommand", "menu", false, "Remove an entry from the userscript menu (Promise API)");
        add("GM_xmlhttpRequest", "xhr", true, "Send cross-origin HTTP requests with the browser's network access");
        add("GM.xmlHttpRequest", "xhr", true, "Send cross-origin HTTP requests with the browser's network access (Promise API)");
        add("GM_notification", "notification", false, "Show browser notifications");
        add("GM.notification", "notification", false, "Show browser notifications (Promise API)");
        add("GM_log", "log", false, "Write messages to the script log");
        add("GM.log", "log", false, "Write messages to the script log (Promise API)");
        add("GM_info", "info", false, "Read userscript manager metadata");
        add("GM.info", "info", false, "Read userscript manager metadata (Promise API)");
        add("GM_getResourceText", "resource", false, "Read bundled @resource text");
        add("GM_getResourceURL", "resource", false, "Access bundled @resource as a data URL");
        add("GM.getResourceUrl", "resource", false, "Access bundled @resource as a data URL (Promise API)");
        add("unsafeWindow", "unsafeWindow", true, "Access the page window directly");
        add("none", "none", false, "Run directly in the page context without GM APIs");
    }

    private UserScriptPermissionManager() {
    }

    private static void add(String name, String capability, boolean highRisk, String description) {
        SUPPORTED.put(name, new GrantInfo(name, capability, highRisk, description));
    }

    public static boolean isSupportedGrant(String grant) {
        return grant != null && SUPPORTED.containsKey(grant);
    }

    public static GrantInfo getGrantInfo(String grant) {
        return grant == null ? null : SUPPORTED.get(grant);
    }

    public static List<String> getSupportedGrants() {
        return Collections.unmodifiableList(new ArrayList<>(SUPPORTED.keySet()));
    }

    public static boolean isHighRisk(String grant) {
        GrantInfo info = getGrantInfo(grant);
        return info != null && info.highRisk;
    }

    public static List<String> unsupportedGrants(UserScript script) {
        List<String> result = new ArrayList<>();
        for (String grant : script.getGrants()) {
            if (!isSupportedGrant(grant)) {
                result.add(grant);
            }
        }
        return result;
    }

    /** A declared and user-approved grant, and actually implemented by this browser. */
    public static boolean isGranted(UserScript script, String grant) {
        if (script == null || grant == null) {
            return false;
        }
        if (!isSupportedGrant(grant)) {
            return false;
        }
        if (!script.getGrants().contains(grant)) {
            return false;
        }
        return script.getApprovedGrants().contains(grant);
    }

    /**
     * Capability check used by the native bridge. Either the legacy (GM_*) or
     * modern (GM.*) spelling of the same capability is accepted, but only when
     * that exact grant was both declared and approved.
     */
    public static boolean hasCapability(UserScript script, String capability) {
        if (script == null || capability == null) {
            return false;
        }
        for (String approved : script.getApprovedGrants()) {
            GrantInfo info = SUPPORTED.get(approved);
            if (info == null || !script.getGrants().contains(approved)) {
                continue;
            }
            if (capability.equals(info.capability)) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when the script should run with a GM wrapper. Scripts with no grants,
     * only @grant none, or only unsupported/unapproved grants intentionally run
     * in page context without GM APIs.
     */
    public static boolean usesGrantWrapper(UserScript script) {
        if (script == null) {
            return false;
        }
        for (String grant : script.getApprovedGrants()) {
            if ("none".equalsIgnoreCase(grant)) {
                continue;
            }
            GrantInfo info = SUPPORTED.get(grant);
            if (info != null && !"none".equals(info.capability)
                    && script.getGrants().contains(grant)) {
                return true;
            }
        }
        return false;
    }

    public static List<String> declaredCapabilities(UserScript script) {
        Set<String> capabilities = new LinkedHashSet<>();
        for (String grant : script.getGrants()) {
            GrantInfo info = SUPPORTED.get(grant);
            if (info != null) {
                capabilities.add(info.capability);
            }
        }
        return new ArrayList<>(capabilities);
    }

    public static List<String> newlyRequestedGrants(UserScript oldScript, UserScript newScript) {
        List<String> added = new ArrayList<>();
        if (newScript == null) {
            return added;
        }
        List<String> oldGrants = oldScript == null ? Collections.emptyList() : oldScript.getGrants();
        for (String grant : newScript.getGrants()) {
            if (!oldGrants.contains(grant) && !added.contains(grant)) {
                added.add(grant);
            }
        }
        return added;
    }

    public static List<String> removedGrants(UserScript oldScript, UserScript newScript) {
        List<String> removed = new ArrayList<>();
        if (oldScript == null || newScript == null) {
            return removed;
        }
        for (String grant : oldScript.getGrants()) {
            if (!newScript.getGrants().contains(grant)) {
                removed.add(grant);
            }
        }
        return removed;
    }

    public static String describeGrant(String grant) {
        GrantInfo info = getGrantInfo(grant);
        if (info == null) {
            return grant + " (unsupported by this browser)";
        }
        return grant + " - " + info.description + (info.highRisk ? " [HIGH RISK]" : "");
    }

    public static String normalize(String grant) {
        return grant == null ? "" : grant.trim().toLowerCase(Locale.ROOT);
    }
}
