package com.kaori.browser.userscript;

import android.content.Context;

import com.kaori.browser.database.UserScript;
import com.kaori.browser.database.UserScriptResource;
import com.kaori.browser.database.UserScriptsHelper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Downloads and caches @require/@resource payloads in the scripts database so
 * pages never trigger network requests for dependencies at injection time.
 */
public final class UserScriptDependencyManager {

    public static final class Bundle {
        public final Map<String, String> requires = new LinkedHashMap<>();
        public final Map<String, String> resourceText = new LinkedHashMap<>();
        public final Map<String, String> resourceType = new LinkedHashMap<>();
        public final List<String> failures = new ArrayList<>();
        public boolean missingRequirement;
    }

    private UserScriptDependencyManager() {
    }

    /**
     * Fetches missing dependencies (or all when force=true). Failures are logged
     * and collected; cached copies are kept when a forced refresh fails.
     */
    public static Bundle ensureDependencies(Context context, UserScript script, boolean force) {
        Bundle bundle = new Bundle();
        UserScriptsHelper helper = new UserScriptsHelper(context.getApplicationContext());

        for (String url : script.getRequireUrls()) {
            UserScriptsHelper.DependencyEntry cached = helper.getDependency(url);
            if (cached != null && !force) {
                bundle.requires.put(url, cached.content);
                continue;
            }
            try {
                UserScriptHttp.Response response = UserScriptHttp.fetch(
                        url, UserScriptHttp.MAX_REQUIRE_BYTES,
                        force && cached != null ? cached.etag : "",
                        force && cached != null ? cached.lastModified : "",
                        true);
                if (response.notModified && cached != null) {
                    bundle.requires.put(url, cached.content);
                    continue;
                }
                helper.saveDependency(new UserScriptsHelper.DependencyEntry(
                        url, response.body, response.contentType, response.size,
                        System.currentTimeMillis(), response.etag, response.lastModified));
                bundle.requires.put(url, response.body);
                if (force) {
                    UserScriptLogManager.info(context, script, "dependency",
                            "Updated @require " + url);
                }
            } catch (IOException e) {
                bundle.failures.add("require " + url + ": " + e.getMessage());
                if (cached != null) {
                    bundle.requires.put(url, cached.content);
                    UserScriptLogManager.warn(context, script, "dependency",
                            "Failed to refresh @require " + url + " (" + e.getMessage()
                                    + "); keeping cached copy");
                } else {
                    bundle.missingRequirement = true;
                    UserScriptLogManager.error(context, script, "dependency",
                            "Failed to download @require " + url, e);
                }
            }
        }

        for (UserScriptResource resource : script.getResources()) {
            String url = resource.url;
            UserScriptsHelper.DependencyEntry cached = helper.getDependency(url);
            if (cached != null && !force) {
                bundle.resourceText.put(resource.name, cached.content);
                bundle.resourceType.put(resource.name, cached.contentType);
                continue;
            }
            try {
                UserScriptHttp.Response response = UserScriptHttp.fetch(
                        url, UserScriptHttp.MAX_RESOURCE_BYTES,
                        force && cached != null ? cached.etag : "",
                        force && cached != null ? cached.lastModified : "",
                        true);
                if (response.notModified && cached != null) {
                    bundle.resourceText.put(resource.name, cached.content);
                    bundle.resourceType.put(resource.name, cached.contentType);
                    continue;
                }
                helper.saveDependency(new UserScriptsHelper.DependencyEntry(
                        url, response.body, response.contentType, response.size,
                        System.currentTimeMillis(), response.etag, response.lastModified));
                bundle.resourceText.put(resource.name, response.body);
                bundle.resourceType.put(resource.name, response.contentType);
            } catch (IOException e) {
                bundle.failures.add("resource " + resource.name + " (" + url + "): " + e.getMessage());
                if (cached != null) {
                    bundle.resourceText.put(resource.name, cached.content);
                    bundle.resourceType.put(resource.name, cached.contentType);
                }
                UserScriptLogManager.error(context, script, "dependency",
                        "Failed to download @resource " + resource.name + " (" + url + ")", e);
            }
        }
        return bundle;
    }

    /** Reads only cached dependencies, never performs network I/O. */
    public static Bundle cachedDependencies(Context context, UserScript script) {
        Bundle bundle = new Bundle();
        UserScriptsHelper helper = new UserScriptsHelper(context.getApplicationContext());
        for (String url : script.getRequireUrls()) {
            UserScriptsHelper.DependencyEntry entry = helper.getDependency(url);
            if (entry == null) {
                bundle.missingRequirement = true;
                bundle.failures.add("Missing cached @require: " + url);
            } else {
                bundle.requires.put(url, entry.content);
            }
        }
        for (UserScriptResource resource : script.getResources()) {
            UserScriptsHelper.DependencyEntry entry = helper.getDependency(resource.url);
            if (entry == null) {
                bundle.failures.add("Missing cached @resource: " + resource.name);
            } else {
                bundle.resourceText.put(resource.name, entry.content);
                bundle.resourceType.put(resource.name, entry.contentType);
            }
        }
        return bundle;
    }

    public static boolean isCached(Context context, String url) {
        return new UserScriptsHelper(context.getApplicationContext()).getDependency(url) != null;
    }

    public static void cleanupUnused(Context context, List<UserScript> remainingScripts) {
        Set<String> used = new HashSet<>();
        if (remainingScripts != null) {
            for (UserScript script : remainingScripts) {
                used.addAll(script.getRequireUrls());
                for (UserScriptResource resource : script.getResources()) {
                    used.add(resource.url);
                }
            }
        }
        new UserScriptsHelper(context.getApplicationContext()).deleteDependenciesNotIn(used);
    }
}
