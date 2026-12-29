package com.kaori.browser.userscript;

import android.content.Context;
import android.util.Log;

import com.kaori.browser.database.UserScript;
import com.kaori.browser.database.UserScriptsHelper;

import java.util.List;
import java.util.regex.Pattern;

/** Persistent, bounded runtime log with basic secret redaction. */
public final class UserScriptLogManager {
    private static final String TAG = "UserScriptLog";
    private static final Pattern SECRET_PATTERN = Pattern.compile(
            "(?i)((?:password|passwd|pwd|token|secret|cookie|authorization|api[_-]?key|session[_-]?id)"
                    + "\\s*[\"']?\\s*[:=]\\s*[\"']?)([^&\\s;\"'},]+)");
    private static final int MAX_MESSAGE = 2000;
    private static final int MAX_STACK = 4000;

    public static final String LEVEL_INFO = "INFO";
    public static final String LEVEL_WARN = "WARN";
    public static final String LEVEL_ERROR = "ERROR";

    private UserScriptLogManager() {
    }

    public static void info(Context context, UserScript script, String event, String message) {
        log(context, script == null ? -1 : script.getId(),
                script == null ? "" : script.getName(), LEVEL_INFO, event, message, null, null);
    }

    public static void warn(Context context, UserScript script, String event, String message) {
        log(context, script == null ? -1 : script.getId(),
                script == null ? "" : script.getName(), LEVEL_WARN, event, message, null, null);
    }

    public static void error(Context context, UserScript script, String event, String message, Throwable error) {
        log(context, script == null ? -1 : script.getId(),
                script == null ? "" : script.getName(), LEVEL_ERROR, event, message,
                error == null ? null : Log.getStackTraceString(error), null);
    }

    public static void log(Context context, int scriptId, String scriptName, String level,
                           String event, String message, String stack, String url) {
        try {
            UserScriptsHelper helper = new UserScriptsHelper(context.getApplicationContext());
            helper.addLog(scriptId, truncate(scriptName, 200), truncate(level, 16),
                    truncate(event, 80), truncate(redact(message), MAX_MESSAGE),
                    truncate(redact(stack), MAX_STACK), truncate(redact(url), 500),
                    System.currentTimeMillis());
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to persist userscript log", e);
        }
    }

    public static List<UserScriptsHelper.LogEntry> query(Context context, Integer scriptId, int limit) {
        UserScriptsHelper helper = new UserScriptsHelper(context.getApplicationContext());
        return helper.queryLogs(scriptId, limit);
    }

    public static void clear(Context context) {
        new UserScriptsHelper(context.getApplicationContext()).clearLogs();
    }

    public static String redact(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        return SECRET_PATTERN.matcher(value).replaceAll("$1[redacted]");
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "…";
    }
}
