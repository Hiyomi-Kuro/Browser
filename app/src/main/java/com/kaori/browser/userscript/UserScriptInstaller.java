package com.kaori.browser.userscript;

import android.content.Context;
import android.net.Uri;

import com.kaori.browser.database.UserScript;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Installs userscripts from HTTPS URLs, pasted source or local files. */
public final class UserScriptInstaller {
    private static final int MAX_LOCAL_FILE_BYTES = UserScriptHttp.MAX_SCRIPT_BYTES;

    private UserScriptInstaller() {
    }

    public static final class InstallException extends Exception {
        public InstallException(String message) {
            super(message);
        }
    }

    public static final class Candidate {
        public UserScript script;
        public String sourceUrl = "";
        public String sourceKind = "";
        public List<String> warnings = new ArrayList<>();
        public List<String> errors = new ArrayList<>();
    }

    /** Converts a regular GitHub blob page into its raw.githubusercontent.com URL. */
    public static String resolveInstallUrl(String input) {
        if (input == null) {
            return "";
        }
        String url = input.trim();
        if (url.isEmpty()) {
            return "";
        }
        String withoutFragment = url;
        int hash = withoutFragment.indexOf('#');
        if (hash >= 0) {
            withoutFragment = withoutFragment.substring(0, hash);
        }
        String lower = withoutFragment.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return url;
        }
        String query = "";
        int q = withoutFragment.indexOf('?');
        if (q >= 0) {
            query = withoutFragment.substring(q);
            withoutFragment = withoutFragment.substring(0, q);
        }
        String prefix = "https://github.com/";
        String rawPrefix = "https://raw.githubusercontent.com/";
        if (!withoutFragment.toLowerCase(Locale.ROOT).startsWith(prefix)) {
            return withoutFragment + query;
        }
        String rest = withoutFragment.substring(prefix.length());
        String[] parts = rest.split("/");
        if (parts.length < 5) {
            return withoutFragment + query;
        }
        String owner = parts[0];
        String repo = parts[1];
        String marker = parts[2];
        String branch;
        String pathStart;
        if ("blob".equals(marker) || "raw".equals(marker)) {
            branch = parts[3];
            pathStart = "4";
        } else {
            return withoutFragment + query;
        }
        StringBuilder path = new StringBuilder();
        for (int i = Integer.parseInt(pathStart); i < parts.length; i++) {
            if (i > Integer.parseInt(pathStart)) {
                path.append('/');
            }
            path.append(parts[i]);
        }
        if (path.length() == 0) {
            return withoutFragment + query;
        }
        return rawPrefix + owner + "/" + repo + "/" + branch + "/" + path;
    }

    public static Candidate fromUrl(String input) throws InstallException {
        String url = input == null ? "" : input.trim();
        if (url.isEmpty()) {
            throw new InstallException("Please enter a script URL");
        }
        String resolved = resolveInstallUrl(url);
        if (!UserScriptHttp.isHttpUrl(resolved)) {
            throw new InstallException("Only http:// and https:// script URLs are supported");
        }
        UserScriptHttp.Response response;
        try {
            response = UserScriptHttp.fetch(resolved, UserScriptHttp.MAX_SCRIPT_BYTES,
                    "", "", true);
        } catch (IOException e) {
            throw new InstallException("Download failed: " + e.getMessage());
        }
        Candidate candidate;
        try {
            candidate = fromSource(response.body, resolved, "url");
        } catch (InstallException e) {
            throw e;
        }
        candidate.sourceUrl = response.finalUrl.isEmpty() ? resolved : response.finalUrl;
        return candidate;
    }

    public static Candidate fromSource(String source, String sourceUrl, String sourceKind)
            throws InstallException {
        if (source == null || source.trim().isEmpty()) {
            throw new InstallException("Script source is empty");
        }
        if (source.length() > UserScriptHttp.MAX_SCRIPT_BYTES) {
            throw new InstallException("Script source is too large");
        }
        if (UserScriptHttp.looksLikeHtml(source)) {
            throw new InstallException("Content is an HTML page, not a userscript");
        }
        UserScript script = new UserScript();
        script.setScript(stripBom(source));
        script.setSourceUrl(sourceUrl == null ? "" : sourceUrl);
        script.setSourceKind(sourceKind == null ? "source" : sourceKind);
        script.setActive(true);
        script.setRank(0);
        long now = System.currentTimeMillis();
        script.setInstalledAt(now);
        script.setUpdatedAt(now);
        script.setOriginalScript(script.getScript());

        UserScriptParser.Result result = UserScriptParser.parse(script);
        Candidate candidate = new Candidate();
        candidate.script = script;
        candidate.sourceUrl = script.getSourceUrl();
        candidate.sourceKind = script.getSourceKind();
        candidate.warnings.addAll(result.warnings);
        candidate.warnings.addAll(result.errors);
        candidate.errors.addAll(result.errors);
        if (!result.valid) {
            throw new InstallException(String.join("; ", result.errors));
        }
        if (script.getName() == null || script.getName().trim().isEmpty()
                || "Unnamed script".equals(script.getName())) {
            throw new InstallException("Missing @name metadata");
        }
        script.setName(script.getName().trim());
        return candidate;
    }

    public static byte[] readLocalFile(Context context, Uri uri) throws IOException {
        try (InputStream input = context.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (input == null) {
                throw new IOException("Unable to open selected file");
            }
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_LOCAL_FILE_BYTES) {
                    throw new IOException("File exceeds " + MAX_LOCAL_FILE_BYTES + " byte limit");
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    public static Candidate fromLocalFile(Context context, Uri uri) throws InstallException {
        try {
            byte[] bytes = readLocalFile(context, uri);
            String source = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            String name = uri.getLastPathSegment() == null ? "local" : uri.getLastPathSegment();
            Candidate candidate = fromSource(source, "", "file");
            candidate.sourceKind = "file";
            candidate.warnings.add("Imported from local file: " + name);
            return candidate;
        } catch (IOException e) {
            throw new InstallException("Unable to read file: " + e.getMessage());
        }
    }

    /** Finds an existing script with the same identity or source URL. */
    public static UserScript findDuplicate(List<UserScript> existing, Candidate candidate) {
        if (existing == null || candidate == null || candidate.script == null) {
            return null;
        }
        UserScript fresh = candidate.script;
        for (UserScript script : existing) {
            String aName = normalized(script.getName());
            String bName = normalized(fresh.getName());
            String aNs = normalized(script.getNameSpace());
            String bNs = normalized(fresh.getNameSpace());
            if (!aName.isEmpty() && aName.equals(bName) && aNs.equals(bNs)) {
                return script;
            }
            String candidateUrl = !fresh.getDownloadUrl().isEmpty()
                    ? fresh.getDownloadUrl() : candidate.sourceUrl;
            if (!candidateUrl.isEmpty()) {
                if (candidateUrl.equals(script.getDownloadUrl())
                        || candidateUrl.equals(script.getSourceUrl())) {
                    return script;
                }
            }
        }
        return null;
    }

    public static UserScript install(Context context, UserScriptRepository repository,
                                     Candidate candidate, List<String> approvedGrants) {
        UserScript script = candidate.script;
        script.setApprovedGrants(approvedGrants == null ? new ArrayList<>() : approvedGrants);
        if (script.getRank() <= 0) {
            script.setRank(repository.getMaxRank() + 1);
        }
        long now = System.currentTimeMillis();
        script.setInstalledAt(now);
        script.setUpdatedAt(now);
        if (script.getOriginalScript().isEmpty()) {
            script.setOriginalScript(script.getScript());
        }
        int id = repository.addScript(script);
        script.setId(id);
        UserScriptDependencyManager.Bundle deps =
                UserScriptDependencyManager.ensureDependencies(context, script, false);
        UserScriptLogManager.info(context, script, "install",
                "Installed version " + script.getVersion()
                        + (script.getSourceUrl().isEmpty() ? "" : " from " + script.getSourceUrl())
                        + (deps.failures.isEmpty() ? "" : "; dependency warnings: "
                        + String.join("; ", deps.failures)));
        UserScriptEngine.notifyScriptsChanged();
        return script;
    }

    /** Overwrites an existing script's source while preserving id, storage and settings. */
    public static void overwriteExisting(Context context, UserScriptRepository repository,
                                         UserScript existing, Candidate candidate,
                                         List<String> approvedGrants) {
        String previousSource = existing.getScript();
        String previousVersion = existing.getVersion();
        if (!previousSource.isEmpty() && !previousSource.equals(candidate.script.getScript())) {
            existing.setBackupScript(previousSource);
            existing.setBackupVersion(previousVersion);
        }
        copyMetadata(existing, candidate.script);
        existing.setSourceUrl(candidate.sourceUrl);
        existing.setSourceKind(candidate.sourceKind);
        existing.setApprovedGrants(approvedGrants == null ? new ArrayList<>() : approvedGrants);
        existing.setUpdatedAt(System.currentTimeMillis());
        if (existing.getOriginalScript().isEmpty()) {
            existing.setOriginalScript(previousSource.isEmpty() ? existing.getScript() : previousSource);
        }
        repository.updateScriptQuietly(existing);
        UserScriptDependencyManager.ensureDependencies(context, existing, true);
        UserScriptDependencyManager.cleanupUnused(context, repository.getAllScripts());
        UserScriptLogManager.info(context, existing, "install",
                "Overwritten with version " + existing.getVersion());
        UserScriptEngine.notifyScriptsChanged();
    }

    public static void copyMetadata(UserScript target, UserScript source) {
        target.setScript(source.getScript());
        target.setRunAt(source.getRunAt());
        target.setType(source.getRunAt());
        target.setName(source.getName());
        target.setNameSpace(source.getNameSpace());
        target.setVersion(source.getVersion());
        target.setDescription(source.getDescription());
        target.setAuthor(source.getAuthor());
        target.setIconUrl(source.getIconUrl());
        target.setNoFrames(source.isNoFrames());
        target.setUpdateUrl(source.getUpdateUrl());
        target.setDownloadUrl(source.getDownloadUrl());

        target.getMatchPatterns().clear();
        target.getMatchPatterns().addAll(source.getMatchPatterns());
        target.getIncludePatterns().clear();
        target.getIncludePatterns().addAll(source.getIncludePatterns());
        target.getExcludePatterns().clear();
        target.getExcludePatterns().addAll(source.getExcludePatterns());
        target.getRequireUrls().clear();
        target.getRequireUrls().addAll(source.getRequireUrls());
        target.getGrants().clear();
        target.getGrants().addAll(source.getGrants());
        target.getResources().clear();
        for (com.kaori.browser.database.UserScriptResource resource : source.getResources()) {
            target.getResources().add(new com.kaori.browser.database.UserScriptResource(
                    resource.name, resource.url));
        }
        target.getMetadataWarnings().clear();
        target.getMetadataWarnings().addAll(source.getMetadataWarnings());
        target.getMetadataErrors().clear();
        target.getMetadataErrors().addAll(source.getMetadataErrors());
    }

    private static String stripBom(String value) {
        return value != null && value.startsWith("\uFEFF") ? value.substring(1) : value;
    }

    private static String normalized(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
