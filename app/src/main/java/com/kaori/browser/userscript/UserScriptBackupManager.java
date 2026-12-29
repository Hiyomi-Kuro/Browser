package com.kaori.browser.userscript;

import android.content.Context;

import com.kaori.browser.database.UserScript;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Reserved backup/restore interface for the userscript subsystem. The normal
 * browser database backup already captures scripts.db; this JSON snapshot also
 * captures per-script GM storage so it can be embedded in future backup flows.
 */
public final class UserScriptBackupManager {
    private UserScriptBackupManager() {
    }

    public static String exportSnapshot(Context context) throws Exception {
        UserScriptRepository repository = new UserScriptRepository(context);
        JSONObject root = new JSONObject();
        root.put("format", "kaori-userscript-backup");
        root.put("version", 1);
        root.put("exportedAt", System.currentTimeMillis());
        root.put("globalEnabled", repository.isGlobalEnabled());
        JSONArray scripts = new JSONArray();
        for (UserScript script : repository.getAllScripts()) {
            JSONObject item = new JSONObject();
            item.put("script", script.getScript());
            item.put("sourceUrl", script.getSourceUrl());
            item.put("sourceKind", script.getSourceKind());
            item.put("active", script.isActive());
            item.put("rank", script.getRank());
            item.put("autoUpdate", script.isAutoUpdate());
            item.put("installedAt", script.getInstalledAt());
            item.put("updatedAt", script.getUpdatedAt());
            item.put("originalScript", script.getOriginalScript());
            item.put("backupScript", script.getBackupScript());
            item.put("backupVersion", script.getBackupVersion());
            item.put("approvedGrants", new JSONArray(script.getApprovedGrants()));
            item.put("disabledHosts", new JSONArray(script.getDisabledHosts()));
            JSONObject values = new JSONObject();
            for (String key : repository.listValues(script.getId())) {
                String value = repository.getValue(script.getId(), key);
                if (value != null) {
                    values.put(key, value);
                }
            }
            item.put("values", values);
            scripts.put(item);
        }
        root.put("scripts", scripts);
        return root.toString();
    }

    public static int restoreSnapshot(Context context, String json) throws Exception {
        JSONObject root = new JSONObject(json);
        if (!"kaori-userscript-backup".equals(root.optString("format"))) {
            throw new IllegalArgumentException("Not a userscript backup");
        }
        UserScriptRepository repository = new UserScriptRepository(context);
        if (root.has("globalEnabled")) {
            repository.setGlobalEnabled(root.optBoolean("globalEnabled", true));
        }
        JSONArray scripts = root.optJSONArray("scripts");
        if (scripts == null) {
            return 0;
        }
        int restored = 0;
        for (int i = 0; i < scripts.length(); i++) {
            JSONObject item = scripts.getJSONObject(i);
            String source = item.optString("script", "");
            UserScriptInstaller.Candidate candidate;
            try {
                candidate = UserScriptInstaller.fromSource(source,
                        item.optString("sourceUrl", ""),
                        item.optString("sourceKind", "backup"));
            } catch (UserScriptInstaller.InstallException e) {
                continue;
            }
            List<String> approved = toStringList(item.optJSONArray("approvedGrants"));
            List<String> disabledHosts = toStringList(item.optJSONArray("disabledHosts"));
            UserScript existing = UserScriptInstaller.findDuplicate(
                    repository.getAllScripts(), candidate);
            UserScript target;
            if (existing != null) {
                UserScriptInstaller.overwriteExisting(context, repository, existing,
                        candidate, approved);
                target = repository.getScript(existing.getId());
                if (target == null) {
                    continue;
                }
            } else {
                target = UserScriptInstaller.install(context, repository, candidate, approved);
            }
            target.setActive(item.optBoolean("active", true));
            target.setRank(item.optInt("rank", target.getRank()));
            target.setAutoUpdate(item.optBoolean("autoUpdate", false));
            target.setDisabledHosts(disabledHosts);
            if (item.has("originalScript")) {
                target.setOriginalScript(item.optString("originalScript"));
            }
            if (item.has("backupScript")) {
                target.setBackupScript(item.optString("backupScript"));
                target.setBackupVersion(item.optString("backupVersion", ""));
            }
            repository.updateScriptQuietly(target);
            JSONObject values = item.optJSONObject("values");
            if (values != null) {
                java.util.Iterator<String> keys = values.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    repository.setValue(target.getId(), key, values.optString(key));
                }
            }
            UserScriptDependencyManager.ensureDependencies(context, target, false);
            restored++;
        }
        UserScriptDependencyManager.cleanupUnused(context, repository.getAllScripts());
        UserScriptEngine.notifyScriptsChanged();
        return restored;
    }

    private static List<String> toStringList(JSONArray array) {
        List<String> result = new ArrayList<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                result.add(array.optString(i));
            }
        }
        return result;
    }
}
