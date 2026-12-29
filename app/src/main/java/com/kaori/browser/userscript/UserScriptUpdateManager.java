package com.kaori.browser.userscript;

import android.content.Context;

import com.kaori.browser.database.UserScript;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Checks for and applies userscript updates using ETag/Last-Modified. */
public final class UserScriptUpdateManager {

    public static final class CheckResult {
        public UserScript script;
        public boolean updateAvailable;
        public boolean notModified;
        public boolean error;
        public String errorMessage = "";
        public String oldVersion = "";
        public String newVersion = "";
        public UserScript candidateScript;
        public String candidateSourceUrl = "";
        public String candidateSourceKind = "url";
        public List<String> addedGrants = new ArrayList<>();
        public List<String> removedGrants = new ArrayList<>();
        public List<String> warnings = new ArrayList<>();
        public String etag = "";
        public String lastModified = "";
    }

    public static final class ApplyResult {
        public boolean success;
        public String message = "";
    }

    private UserScriptUpdateManager() {
    }

    public static CheckResult checkForUpdate(Context context, UserScript script) {
        CheckResult result = new CheckResult();
        result.script = script;
        result.oldVersion = script.getVersion();
        script.setLastUpdateCheck(System.currentTimeMillis());
        String updateUrl = !script.getUpdateUrl().isEmpty()
                ? script.getUpdateUrl() : script.getDownloadUrl();
        if (updateUrl.isEmpty()) {
            result.error = true;
            result.errorMessage = "Script has no @updateURL or @downloadURL";
            UserScriptLogManager.warn(context, script, "update", result.errorMessage);
            return result;
        }

        try {
            UserScriptHttp.Response response = UserScriptHttp.fetch(
                    updateUrl, UserScriptHttp.MAX_SCRIPT_BYTES,
                    script.getEtag(), script.getLastModified(), true);
            if (response.notModified) {
                result.notModified = true;
                result.etag = script.getEtag();
                result.lastModified = script.getLastModified();
                return result;
            }
            String source = response.body;
            String sourceUrl = response.finalUrl.isEmpty() ? updateUrl : response.finalUrl;
            boolean metaOnly = isMetaOnly(source);
            if (metaOnly) {
                String downloadUrl = !script.getDownloadUrl().isEmpty()
                        ? script.getDownloadUrl() : updateUrl;
                UserScriptHttp.Response full = UserScriptHttp.fetch(
                        downloadUrl, UserScriptHttp.MAX_SCRIPT_BYTES, "", "", true);
                source = full.body;
                if (!full.finalUrl.isEmpty()) {
                    sourceUrl = full.finalUrl;
                }
            }

            UserScript candidate = new UserScript();
            candidate.setScript(source);
            candidate.setSourceUrl(sourceUrl);
            UserScriptParser.Result parsed = UserScriptParser.parse(candidate);
            if (!parsed.valid) {
                result.error = true;
                result.errorMessage = "Downloaded update is not a valid userscript: "
                        + String.join("; ", parsed.errors);
                UserScriptLogManager.warn(context, script, "update", result.errorMessage);
                return result;
            }
            result.newVersion = candidate.getVersion();
            result.candidateScript = candidate;
            result.candidateSourceUrl = sourceUrl;
            result.warnings.addAll(parsed.warnings);
            result.etag = response.etag;
            result.lastModified = response.lastModified;

            if (!UserScriptVersion.isNewer(candidate.getVersion(), script.getVersion())) {
                result.updateAvailable = false;
                return result;
            }
            result.updateAvailable = true;
            result.addedGrants = UserScriptPermissionManager.newlyRequestedGrants(script, candidate);
            result.removedGrants = UserScriptPermissionManager.removedGrants(script, candidate);
            return result;
        } catch (IOException e) {
            result.error = true;
            result.errorMessage = "Update check failed: " + e.getMessage();
            UserScriptLogManager.warn(context, script, "update", result.errorMessage);
            return result;
        }
    }

    /**
     * Builds the proposed updated script without touching the database so the
     * UI can show version and permission changes first.
     */
    public static UserScript proposedUpdate(UserScript existing, CheckResult result,
                                            List<String> approvedGrants) {
        UserScript proposed = new UserScript();
        UserScriptInstaller.copyMetadata(proposed, result.candidateScript);
        proposed.setId(existing.getId());
        proposed.setRank(existing.getRank());
        proposed.setActive(existing.isActive());
        proposed.setSourceUrl(existing.getSourceUrl().isEmpty()
                ? result.candidateSourceUrl : existing.getSourceUrl());
        proposed.setSourceKind(existing.getSourceKind().isEmpty()
                ? result.candidateSourceKind : existing.getSourceKind());
        proposed.setInstalledAt(existing.getInstalledAt());
        proposed.setUpdatedAt(System.currentTimeMillis());
        proposed.setOriginalScript(existing.getOriginalScript());
        proposed.setBackupScript(existing.getScript());
        proposed.setBackupVersion(existing.getVersion());
        proposed.setEtag(result.etag);
        proposed.setLastModified(result.lastModified);
        proposed.setAutoUpdate(existing.isAutoUpdate());
        proposed.setTempDisabled(existing.isTempDisabled());
        proposed.setDisabledHosts(existing.getDisabledHosts());
        proposed.setLastRunAt(existing.getLastRunAt());
        proposed.setLastRunStatus(existing.getLastRunStatus());
        proposed.setLastRunUrl(existing.getLastRunUrl());
        proposed.setLastError(existing.getLastError());
        proposed.setApprovedGrants(approvedGrants == null
                ? new ArrayList<>() : approvedGrants);
        return proposed;
    }

    /**
     * Applies a checked update. Dependencies are fetched first; if a required
     * dependency cannot be loaded the existing script is left untouched.
     */
    public static ApplyResult applyUpdate(Context context, UserScriptRepository repository,
                                          UserScript existing, CheckResult check,
                                          List<String> approvedGrants) {
        ApplyResult result = new ApplyResult();
        if (existing == null || check == null || check.candidateScript == null) {
            result.message = "No update candidate";
            return result;
        }
        UserScript proposed = proposedUpdate(existing, check, approvedGrants);
        try {
            UserScriptDependencyManager.Bundle deps =
                    UserScriptDependencyManager.ensureDependencies(context, proposed, true);
            if (deps.missingRequirement || !deps.failures.isEmpty()) {
                result.message = "Update cancelled: dependency failed to download ("
                        + String.join("; ", deps.failures) + "). Current version kept.";
                UserScriptLogManager.error(context, existing, "update", result.message, null);
                return result;
            }
            repository.updateScriptQuietly(proposed);
            UserScriptDependencyManager.cleanupUnused(context, repository.getAllScripts());
            UserScriptLogManager.info(context, proposed, "update",
                    "Updated " + existing.getVersion() + " -> " + proposed.getVersion());
            UserScriptEngine.notifyScriptsChanged();
            result.success = true;
            result.message = "Updated to " + proposed.getVersion();
            return result;
        } catch (RuntimeException e) {
            result.message = "Update failed: " + e.getMessage();
            UserScriptLogManager.error(context, existing, "update", result.message, e);
            return result;
        }
    }

    public static boolean restoreOriginal(Context context, UserScriptRepository repository,
                                          UserScript script) {
        if (script == null || script.getOriginalScript().trim().isEmpty()) {
            return false;
        }
        String current = script.getScript();
        String currentVersion = script.getVersion();
        restoreSource(context, repository, script, script.getOriginalScript());
        script.setBackupScript(current);
        script.setBackupVersion(currentVersion);
        repository.updateScript(script);
        UserScriptDependencyManager.cleanupUnused(context, repository.getAllScripts());
        UserScriptLogManager.info(context, script, "update",
                "Restored original version " + script.getVersion());
        return true;
    }

    public static boolean restoreBackup(Context context, UserScriptRepository repository,
                                        UserScript script) {
        if (script == null || script.getBackupScript().trim().isEmpty()) {
            return false;
        }
        String current = script.getScript();
        String currentVersion = script.getVersion();
        String backup = script.getBackupScript();
        String backupVersion = script.getBackupVersion();
        restoreSource(context, repository, script, backup);
        script.setBackupScript(current);
        script.setBackupVersion(currentVersion);
        if (!backupVersion.isEmpty()) {
            // Keep metadata parsed from backup; version comes from source.
        }
        repository.updateScript(script);
        UserScriptDependencyManager.cleanupUnused(context, repository.getAllScripts());
        UserScriptLogManager.info(context, script, "update",
                "Restored backup version " + script.getVersion());
        return true;
    }

    private static void restoreSource(Context context, UserScriptRepository repository,
                                      UserScript script, String source) {
        script.setScript(source);
        UserScriptParser.parse(script);
        List<String> keep = new ArrayList<>();
        for (String grant : script.getApprovedGrants()) {
            if (script.getGrants().contains(grant)) {
                keep.add(grant);
            }
        }
        script.setApprovedGrants(keep);
        script.setUpdatedAt(System.currentTimeMillis());
        UserScriptDependencyManager.ensureDependencies(context, script, false);
    }

    public static boolean isMetaOnly(String source) {
        if (source == null) {
            return true;
        }
        int start = source.indexOf(UserScript.META_BEGIN);
        if (start < 0) {
            return false;
        }
        int end = source.indexOf(UserScript.META_END, start);
        if (end < 0) {
            return false;
        }
        String rest = source.substring(end + UserScript.META_END.length()).trim();
        if (rest.isEmpty()) {
            return true;
        }
        String normalized = rest.replaceAll("(?m)^\\s*//.*$", "").trim();
        return normalized.isEmpty();
    }

    public static void recordCheckTime(UserScriptRepository repository, UserScript script) {
        script.setLastUpdateCheck(System.currentTimeMillis());
        repository.updateScriptQuietly(script);
    }

    private static volatile boolean autoCheckRunning = false;
    private static final long AUTO_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000;

    /**
     * Opt-in background update check (default off for every script). Updates
     * are only auto-applied when no new permissions are requested; anything
     * that expands permissions is left for the user to review manually.
     */
    public static void scheduleAutoUpdate(final Context context) {
        if (autoCheckRunning) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        final UserScriptRepository repository = new UserScriptRepository(appContext);
        boolean anyOptIn = false;
        for (UserScript script : repository.getAllScripts()) {
            if (script.isAutoUpdate()) {
                anyOptIn = true;
                break;
            }
        }
        if (!anyOptIn) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - repository.getLastAutoCheck() < AUTO_CHECK_INTERVAL_MS) {
            return;
        }
        autoCheckRunning = true;
        Thread thread = new Thread(() -> {
            try {
                repository.setLastAutoCheck(now);
                for (UserScript script : repository.getAllScripts()) {
                    if (!script.isAutoUpdate()) {
                        continue;
                    }
                    CheckResult result = checkForUpdate(appContext, script);
                    if (!result.updateAvailable || result.error) {
                        continue;
                    }
                    if (!result.addedGrants.isEmpty()) {
                        UserScriptLogManager.warn(appContext, script, "update",
                                "Auto-update skipped: version " + result.newVersion
                                        + " requests new permissions " + result.addedGrants
                                        + "; manual review required");
                        continue;
                    }
                    List<String> approved = new ArrayList<>();
                    for (String grant : script.getApprovedGrants()) {
                        if (result.candidateScript.getGrants().contains(grant)) {
                            approved.add(grant);
                        }
                    }
                    ApplyResult applied = applyUpdate(appContext, repository, script,
                            result, approved);
                    if (applied.success) {
                        UserScriptLogManager.info(appContext, script, "update",
                                "Auto-updated to " + result.newVersion);
                    }
                }
            } catch (RuntimeException ignored) {
            } finally {
                autoCheckRunning = false;
            }
        }, "userscript-auto-update");
        thread.setDaemon(true);
        thread.start();
    }
}
