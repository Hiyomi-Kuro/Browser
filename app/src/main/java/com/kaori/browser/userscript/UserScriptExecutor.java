package com.kaori.browser.userscript;

import android.content.Context;
import android.webkit.WebView;

import com.kaori.browser.database.UserScript;

import java.util.List;

/**
 * Compatibility facade retained for older call sites. New code should use the
 * lifecycle-aware UserScriptEngine; this class delegates to it and never keeps
 * an unbounded static dependency cache.
 */
public final class UserScriptExecutor {
    private UserScriptExecutor() {
    }

    public static void prefetchRequirements(List<UserScript> scripts) {
        // Dependencies are downloaded and cached at install/update time. This
        // method is kept as a no-op for source compatibility with callers.
    }

    public static void prefetchRequirements(Context context, List<UserScript> scripts) {
        if (context == null || scripts == null) {
            return;
        }
        for (UserScript script : scripts) {
            if (!script.getRequireUrls().isEmpty() || !script.getResources().isEmpty()) {
                UserScriptDependencyManager.ensureDependencies(context, script, false);
            }
        }
    }

    public static void execute(WebView view, String url, UserScript script) {
        UserScriptEngine.injectImmediately(view, url, script);
    }
}
