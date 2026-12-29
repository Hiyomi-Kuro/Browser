package com.kaori.browser.userscript;

import android.content.Context;
import android.content.SharedPreferences;

import com.kaori.browser.database.UserScript;
import com.kaori.browser.database.UserScriptsHelper;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Persistence facade for scripts, per-script GM storage, global switches and
 * change notifications. Legacy SharedPreferences keys (script_<id>\u001f<key>)
 * are kept so data written by older builds remains readable.
 */
public final class UserScriptRepository {
    private static final String PREFS_VALUES = "userscript_values";
    private static final String PREFS_SETTINGS = "userscript_settings";
    private static final String KEY_SEPARATOR = "\u001f";
    private static final String KEY_GLOBAL_ENABLED = "global_enabled";
    private static final String KEY_LAST_AUTO_CHECK = "last_auto_check";

    private static final AtomicLong REVISION = new AtomicLong(0);
    private static boolean tempDisabledCleared = false;

    private final Context context;
    private final UserScriptsHelper helper;
    private final SharedPreferences values;
    private final SharedPreferences settings;

    public UserScriptRepository(Context context) {
        this.context = context.getApplicationContext();
        this.helper = new UserScriptsHelper(this.context);
        this.values = this.context.getSharedPreferences(PREFS_VALUES, Context.MODE_PRIVATE);
        this.settings = this.context.getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE);
    }

    public static long revision() {
        return REVISION.get();
    }

    private static void notifyChanged() {
        REVISION.incrementAndGet();
        try {
            UserScriptEngine.notifyScriptsChanged();
        } catch (RuntimeException ignored) {
            // Engine may not be initialised in unit tests or headless contexts.
        }
    }

    public List<UserScript> getAllScripts() {
        List<UserScript> scripts = helper.getAllScripts();
        if (!isGlobalEnabled()) {
            // Callers decide what to do with global state; matching still sees
            // individual script flags so the manager can list them.
        }
        return scripts;
    }

    public UserScript getScript(int id) {
        return helper.getScriptById(id);
    }

    public int getMaxRank() {
        return helper.getMaxRank();
    }

    public int addScript(UserScript script) {
        long now = System.currentTimeMillis();
        if (script.getInstalledAt() <= 0) {
            script.setInstalledAt(now);
        }
        if (script.getUpdatedAt() <= 0) {
            script.setUpdatedAt(now);
        }
        if (script.getOriginalScript().isEmpty()) {
            script.setOriginalScript(script.getScript());
        }
        int id = helper.addScript(script);
        script.setId(id);
        notifyChanged();
        return id;
    }

    public void updateScript(UserScript script) {
        script.setUpdatedAt(System.currentTimeMillis());
        helper.updateScript(script);
        notifyChanged();
    }

    /** Saves without touching updatedAt (used for run status/ordering updates). */
    public void updateScriptQuietly(UserScript script) {
        helper.updateScript(script);
        notifyChanged();
    }

    public void deleteScript(int id) {
        helper.deleteScript(id);
        deleteScriptValues(id);
        helper.deleteLogsForScript(id);
        UserScriptDependencyManager.cleanupUnused(context, getAllScripts());
        notifyChanged();
    }

    public void setActive(UserScript script, boolean active) {
        script.setActive(active);
        updateScriptQuietly(script);
    }

    public void setTempDisabled(UserScript script, boolean disabled) {
        script.setTempDisabled(disabled);
        updateScriptQuietly(script);
    }

    public void clearTemporaryDisablesOnce() {
        synchronized (UserScriptRepository.class) {
            if (tempDisabledCleared) {
                return;
            }
            tempDisabledCleared = true;
        }
        boolean changed = false;
        for (UserScript script : helper.getAllScripts()) {
            if (script.isTempDisabled()) {
                script.setTempDisabled(false);
                helper.updateScript(script);
                changed = true;
            }
        }
        if (changed) {
            notifyChanged();
        }
    }

    public void setApprovedGrants(UserScript script, List<String> grants) {
        script.setApprovedGrants(grants);
        updateScriptQuietly(script);
    }

    public void setDisabledHosts(UserScript script, List<String> hosts) {
        script.setDisabledHosts(hosts);
        updateScriptQuietly(script);
    }

    public void setAutoUpdate(UserScript script, boolean enabled) {
        script.setAutoUpdate(enabled);
        updateScriptQuietly(script);
    }

    public void updateRunStatus(UserScript script, long time, String status, String url, String error) {
        script.setLastRunAt(time);
        script.setLastRunStatus(status);
        script.setLastRunUrl(url == null ? "" : url);
        script.setLastError(error == null ? "" : error);
        helper.updateScript(script);
    }

    public void updateRunStatusById(int scriptId, long time, String status, String url, String error) {
        UserScript script = helper.getScriptById(scriptId);
        if (script == null) {
            return;
        }
        script.setLastRunAt(time);
        script.setLastRunStatus(status);
        script.setLastRunUrl(url == null ? "" : url);
        script.setLastError(error == null ? "" : error);
        helper.updateScript(script);
    }

    public void setRanks(List<UserScript> orderedScripts) {
        for (int i = 0; i < orderedScripts.size(); i++) {
            UserScript script = orderedScripts.get(i);
            if (script.getRank() != i) {
                script.setRank(i);
                helper.updateScript(script);
            }
        }
        notifyChanged();
    }

    public void setAllActive(boolean active) {
        for (UserScript script : helper.getAllScripts()) {
            if (script.isActive() != active) {
                script.setActive(active);
                helper.updateScript(script);
            }
        }
        notifyChanged();
    }

    public boolean isGlobalEnabled() {
        return settings.getBoolean(KEY_GLOBAL_ENABLED, true);
    }

    public void setGlobalEnabled(boolean enabled) {
        settings.edit().putBoolean(KEY_GLOBAL_ENABLED, enabled).apply();
        notifyChanged();
    }

    public long getLastAutoCheck() {
        return settings.getLong(KEY_LAST_AUTO_CHECK, 0);
    }

    public void setLastAutoCheck(long time) {
        settings.edit().putLong(KEY_LAST_AUTO_CHECK, time).apply();
    }

    // ------------------------------------------------------------------
    // Per-script GM storage (legacy-compatible key layout)
    // ------------------------------------------------------------------

    private static String storagePrefix(int scriptId) {
        return "script_" + scriptId;
    }

    public String getValue(int scriptId, String key) {
        if (key == null) {
            return null;
        }
        return values.getString(storagePrefix(scriptId) + KEY_SEPARATOR + key, null);
    }

    public void setValue(int scriptId, String key, String jsonValue) {
        if (key == null || jsonValue == null) {
            return;
        }
        values.edit().putString(storagePrefix(scriptId) + KEY_SEPARATOR + key, jsonValue).apply();
    }

    public void deleteValue(int scriptId, String key) {
        if (key == null) {
            return;
        }
        values.edit().remove(storagePrefix(scriptId) + KEY_SEPARATOR + key).apply();
    }

    public List<String> listValues(int scriptId) {
        String prefix = storagePrefix(scriptId) + KEY_SEPARATOR;
        List<String> keys = new ArrayList<>();
        for (String key : values.getAll().keySet()) {
            if (key.startsWith(prefix)) {
                keys.add(key.substring(prefix.length()));
            }
        }
        return keys;
    }

    public void deleteScriptValues(int scriptId) {
        String prefix = storagePrefix(scriptId) + KEY_SEPARATOR;
        SharedPreferences.Editor editor = values.edit();
        for (String key : values.getAll().keySet()) {
            if (key.startsWith(prefix)) {
                editor.remove(key);
            }
        }
        editor.apply();
    }

    public SharedPreferences rawValues() {
        return values;
    }

    public String dumpValuesJson(int scriptId) {
        JSONArray array = new JSONArray();
        for (String key : listValues(scriptId)) {
            array.put(key);
        }
        return array.toString();
    }
}
