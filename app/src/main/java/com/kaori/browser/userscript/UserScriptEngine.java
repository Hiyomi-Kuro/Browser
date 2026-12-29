package com.kaori.browser.userscript;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.WebView;

import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import com.kaori.browser.database.UserScript;
import com.kaori.browser.view.NinjaWebView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Userscript injection engine.
 *
 * On Android WebView, document-start execution uses AndroidX WebKit's
 * addDocumentStartJavaScript() when WebViewFeature.DOCUMENT_START_SCRIPT is
 * supported. Each script is registered with origin rules derived from its
 * @match rules and schedules itself for document-body/document-end/document-idle.
 * When the feature is unavailable the engine falls back to evaluateJavascript()
 * and explicitly logs/reports that document-start timing is degraded.
 */
public final class UserScriptEngine {
    private static final String TAG = "UserScriptEngine";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final WeakHashMap<WebView, State> STATES = new WeakHashMap<>();
    private static boolean fallbackWarningLogged = false;

    private static final class State {
        final UserScriptGrantBridge bridge;
        List<ScriptHandler> handlers = new ArrayList<>();
        long registeredRevision = Long.MIN_VALUE;
        int pageGeneration = 0;
        String currentUrl = "";
        final Set<String> fallbackInjected = new HashSet<>();
        boolean supported;

        State(UserScriptGrantBridge bridge) {
            this.bridge = bridge;
        }
    }

    private UserScriptEngine() {
    }

    public static boolean isDocumentStartSupported() {
        try {
            return WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static String injectionModeDescription() {
        return isDocumentStartSupported()
                ? "AndroidX WebKit document-start injection"
                : "Fallback injection (document-start scripts may run after page scripts)";
    }

    public static void attach(NinjaWebView view) {
        if (view == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> attach(view));
            return;
        }
        synchronized (STATES) {
            State existing = STATES.get(view);
            if (existing != null) {
                refreshIfNeeded(view, existing);
                return;
            }
            State state = new State(view.getUserScriptGrantBridge());
            state.supported = isDocumentStartSupported();
            STATES.put(view, state);
            registerAll(view, state);
        }
    }

    private static void refreshIfNeeded(WebView view, State state) {
        long revision = UserScriptRepository.revision();
        if (state.registeredRevision != revision) {
            registerAll(view, state);
        }
    }

    private static List<UserScript> loadInjectableScripts(Context context) {
        UserScriptRepository repository = new UserScriptRepository(context);
        if (!repository.isGlobalEnabled()) {
            return Collections.emptyList();
        }
        List<UserScript> all = repository.getAllScripts();
        List<UserScript> result = new ArrayList<>();
        for (UserScript script : all) {
            if (script.isActive() && !script.isTempDisabled()) {
                result.add(script);
            }
        }
        Collections.sort(result, Comparator.comparingInt(UserScript::getRank));
        return result;
    }

    private static void registerAll(WebView view, State state) {
        removeHandlers(state);
        long revision = UserScriptRepository.revision();
        state.registeredRevision = revision;
        state.supported = isDocumentStartSupported();
        if (!state.supported) {
            state.handlers = new ArrayList<>();
            if (!fallbackWarningLogged) {
                fallbackWarningLogged = true;
                UserScriptLogManager.log(view.getContext(), -1, "", UserScriptLogManager.LEVEL_WARN,
                        "inject",
                        "WebViewFeature.DOCUMENT_START_SCRIPT is not supported on this device; "
                                + "falling back to evaluateJavascript (document-start timing is degraded)",
                        null, null);
            }
            if (UserScriptRepository.revision() != revision) {
                state.registeredRevision = Long.MIN_VALUE;
            }
            return;
        }

        Context context = view.getContext();
        List<UserScript> scripts = loadInjectableScripts(context);
        for (UserScript script : scripts) {
            try {
                UserScriptDependencyManager.Bundle deps =
                        UserScriptDependencyManager.cachedDependencies(context, script);
                if (deps.missingRequirement) {
                    UserScriptLogManager.error(context, script, "dependency",
                            "Skipped injection: " + String.join("; ", deps.failures), null);
                    continue;
                }
                if (!deps.failures.isEmpty()) {
                    UserScriptLogManager.warn(context, script, "dependency",
                            "Dependency warning: " + String.join("; ", deps.failures));
                }
                Set<String> rules = originRules(script);
                if (rules.isEmpty()) {
                    continue;
                }
                String token = state.bridge.registerScript(script);
                String js = UserScriptCodeBuilder.buildJavascript(script, token, deps);
                ScriptHandler handler = null;
                try {
                    handler = WebViewCompat.addDocumentStartJavaScript(view, js, rules);
                } catch (IllegalArgumentException e) {
                    try {
                        handler = WebViewCompat.addDocumentStartJavaScript(
                                view, js, Collections.singleton("*"));
                    } catch (RuntimeException fallbackError) {
                        state.supported = false;
                        removeHandlers(state);
                        Log.w(TAG, "Unable to register document start script " + script.getId(),
                                fallbackError);
                        break;
                    }
                } catch (UnsupportedOperationException e) {
                    state.supported = false;
                    removeHandlers(state);
                    Log.w(TAG, "Document start JavaScript unavailable", e);
                    break;
                }
                if (handler != null) {
                    state.handlers.add(handler);
                }
            } catch (RuntimeException e) {
                state.supported = false;
                removeHandlers(state);
                Log.w(TAG, "Failed to register userscript " + script.getId(), e);
                UserScriptLogManager.error(context, script, "inject",
                        "Failed to register script: " + e.getMessage(), e);
                break;
            }
        }
    }

    private static void removeHandlers(State state) {
        for (ScriptHandler handler : state.handlers) {
            try {
                handler.remove();
            } catch (RuntimeException ignored) {
            }
        }
        state.handlers = new ArrayList<>();
    }

    private static Set<String> originRules(UserScript script) {
        LinkedHashSet<String> rules = new LinkedHashSet<>();
        if (!script.getIncludePatterns().isEmpty()) {
            rules.add("*");
            return rules;
        }
        for (String pattern : script.getMatchPatterns()) {
            String p = pattern == null ? "" : pattern.trim();
            if (p.isEmpty()) {
                continue;
            }
            if ("<all_urls>".equals(p) || p.startsWith("/")) {
                rules.add("*");
                return rules;
            }
            int schemeEnd = p.indexOf("://");
            if (schemeEnd <= 0) {
                rules.add("*");
                return rules;
            }
            String scheme = p.substring(0, schemeEnd).toLowerCase(java.util.Locale.ROOT);
            String remainder = p.substring(schemeEnd + 3);
            int slash = remainder.indexOf('/');
            String host = slash >= 0 ? remainder.substring(0, slash) : remainder;
            if (host.isEmpty() || "*".equals(host) || host.contains("*") && !host.startsWith("*.")) {
                rules.add("*");
                return rules;
            }
            if (host.startsWith("*.")) {
                String base = host.substring(2);
                if (base.contains("*") || base.isEmpty()) {
                    rules.add("*");
                    return rules;
                }
                if ("*".equals(scheme)) {
                    rules.add("http://" + base);
                    rules.add("http://" + host);
                    rules.add("https://" + base);
                    rules.add("https://" + host);
                } else if ("http".equals(scheme) || "https".equals(scheme)) {
                    rules.add(scheme + "://" + base);
                    rules.add(scheme + "://" + host);
                } else {
                    rules.add("*");
                    return rules;
                }
            } else if ("*".equals(scheme)) {
                rules.add("http://" + host);
                rules.add("https://" + host);
            } else if ("http".equals(scheme) || "https".equals(scheme)) {
                rules.add(scheme + "://" + host);
            } else {
                rules.add("*");
                return rules;
            }
        }
        return rules;
    }

    public static void onPageStarted(WebView view, String url) {
        State state;
        synchronized (STATES) {
            state = STATES.get(view);
            if (state == null) {
                return;
            }
        }
        state.pageGeneration++;
        state.currentUrl = url == null ? "" : url;
        state.fallbackInjected.clear();
        state.bridge.beginPage(url == null ? "" : url);
        refreshIfNeeded(view, state);
        logMatchSummary(view.getContext(), url);

        if (!state.supported || removedByGlobalSwitch(view.getContext())) {
            if (removedByGlobalSwitch(view.getContext())) {
                return;
            }
            injectFallback(view, state, url, true);
        }
    }

    public static void onPageFinished(WebView view, String url) {
        State state;
        synchronized (STATES) {
            state = STATES.get(view);
            if (state == null) {
                return;
            }
        }
        if (removedByGlobalSwitch(view.getContext())) {
            return;
        }
        if (!state.supported) {
            injectFallback(view, state, url, false);
        }
    }

    private static boolean removedByGlobalSwitch(Context context) {
        return !new UserScriptRepository(context).isGlobalEnabled();
    }

    private static void logMatchSummary(Context context, String url) {
        try {
            List<UserScript> scripts = loadInjectableScripts(context);
            int matched = 0;
            for (UserScript script : scripts) {
                if (UserScriptMatcher.matches(script, url)) {
                    matched++;
                }
            }
            UserScriptLogManager.log(context, -1, "", UserScriptLogManager.LEVEL_INFO,
                    "match", matched == 0
                            ? "No userscript matched this page"
                            : matched + " userscript(s) matched this page",
                    null, url);
        } catch (RuntimeException ignored) {
        }
    }

    private static void injectFallback(WebView view, State state, String url, boolean documentStartPhase) {
        Context context = view.getContext();
        List<UserScript> scripts = loadInjectableScripts(context);
        List<UserScript> matched = new ArrayList<>();
        for (UserScript script : scripts) {
            if (!UserScriptMatcher.matches(script, url)) {
                continue;
            }
            boolean isDocStart = UserScript.DOC_START.equals(script.getRunAt());
            if (isDocStart != documentStartPhase) {
                continue;
            }
            matched.add(script);
        }
        if (matched.isEmpty()) {
            return;
        }
        if (documentStartPhase) {
            UserScriptLogManager.log(context, -1, "", UserScriptLogManager.LEVEL_WARN,
                    "inject",
                    "Fallback mode: document-start scripts injected via evaluateJavascript "
                            + "after page start (may run after some page scripts)",
                    null, url);
        }
        for (UserScript script : matched) {
            String key = state.pageGeneration + ":" + script.getId();
            if (state.fallbackInjected.contains(key)) {
                continue;
            }
            state.fallbackInjected.add(key);
            try {
                UserScriptDependencyManager.Bundle deps =
                        UserScriptDependencyManager.cachedDependencies(context, script);
                if (deps.missingRequirement) {
                    UserScriptLogManager.error(context, script, "dependency",
                            "Skipped injection: " + String.join("; ", deps.failures), null);
                    continue;
                }
                if (!deps.failures.isEmpty()) {
                    UserScriptLogManager.warn(context, script, "dependency",
                            "Dependency warning: " + String.join("; ", deps.failures));
                }
                String token = state.bridge.registerScript(script);
                String js = UserScriptCodeBuilder.buildJavascript(script, token, deps);
                view.evaluateJavascript(js, null);
            } catch (RuntimeException e) {
                UserScriptLogManager.error(context, script, "inject",
                        "Fallback injection failed: " + e.getMessage(), e);
            }
        }
    }

    /** Used by the compatibility facade and tests. */
    public static void injectImmediately(WebView view, String url, UserScript script) {
        if (!(view instanceof NinjaWebView) || script == null) {
            return;
        }
        NinjaWebView ninja = (NinjaWebView) view;
        UserScriptRepository repository = new UserScriptRepository(view.getContext());
        UserScript fresh = repository.getScript(script.getId());
        if (fresh == null) {
            fresh = script;
        }
        Context context = view.getContext();
        UserScriptDependencyManager.Bundle deps =
                UserScriptDependencyManager.cachedDependencies(context, fresh);
        if (deps.missingRequirement) {
            UserScriptLogManager.error(context, fresh, "dependency",
                    "Skipped injection: " + String.join("; ", deps.failures), null);
            return;
        }
        if (!deps.failures.isEmpty()) {
            UserScriptLogManager.warn(context, fresh, "dependency",
                    "Dependency warning: " + String.join("; ", deps.failures));
        }
        String token = ninja.getUserScriptGrantBridge().registerScript(fresh);
        String js = UserScriptCodeBuilder.buildJavascript(fresh, token, deps);
        view.evaluateJavascript(js, null);
    }

    /**
     * Called whenever the script repository changes so live WebViews refresh
     * their document-start registrations.
     */
    public static void notifyScriptsChanged() {
        final List<WebView> views;
        synchronized (STATES) {
            views = new ArrayList<>(STATES.keySet());
        }
        Runnable task = () -> {
            synchronized (STATES) {
                for (WebView view : views) {
                    State state = STATES.get(view);
                    if (state != null) {
                        try {
                            registerAll(view, state);
                        } catch (RuntimeException e) {
                            Log.w(TAG, "Reload userscripts failed", e);
                        }
                    }
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            MAIN.post(task);
        }
    }

    public static void detach(NinjaWebView view) {
        if (view == null) {
            return;
        }
        State state;
        synchronized (STATES) {
            state = STATES.remove(view);
        }
        if (state != null) {
            removeHandlers(state);
        }
        if (view.getUserScriptGrantBridge() != null) {
            view.getUserScriptGrantBridge().clearAll();
        }
    }
}
