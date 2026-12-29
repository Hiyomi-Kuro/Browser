package com.kaori.browser.userscript;

import com.kaori.browser.database.UserScript;
import com.kaori.browser.database.UserScriptResource;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses the ==UserScript== metadata block into runtime fields on UserScript. */
public final class UserScriptParser {
    private static final Pattern METADATA_LINE =
            Pattern.compile("^\\s*//\\s*@([A-Za-z0-9_.:-]+)(?:\\s+(.*))?$");
    private static final Set<String> KNOWN_DIRECTIVES = new HashSet<>(Arrays.asList(
            "name", "namespace", "version", "description", "author", "icon",
            "match", "include", "exclude", "run-at", "noframes",
            "grant", "require", "resource", "updateurl", "downloadurl"
    ));
    private static final Set<String> RUN_AT_VALUES = new HashSet<>(Arrays.asList(
            UserScript.DOC_START, UserScript.DOC_BODY, UserScript.DOC_END, UserScript.DOC_IDLE
    ));

    private UserScriptParser() {
    }

    public static final class Result {
        public final List<String> errors = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
        public boolean valid;

        public boolean hasProblems() {
            return !errors.isEmpty() || !warnings.isEmpty();
        }
    }

    /**
     * Parses metadata, updates script fields and returns errors/warnings.
     * Never throws on malformed input so a bad script cannot prevent startup.
     */
    public static Result parse(UserScript script) {
        Result result = new Result();
        if (script == null) {
            result.errors.add("Script is null");
            result.valid = false;
            return result;
        }
        script.clearParsedMetadata();
        if (script.getScript() == null) {
            result.errors.add("Script source is empty");
            result.valid = false;
            applyDefaults(script, result);
            return result;
        }

        String source = script.getScript();
        if (source.startsWith("\uFEFF")) {
            source = source.substring(1);
        }
        if (!source.contains("==UserScript==")) {
            result.errors.add("Missing ==UserScript== metadata header");
            result.valid = false;
            applyDefaults(script, result);
            return result;
        }

        boolean inMetadata = false;
        boolean ended = false;
        String name = "";
        String namespace = "";
        String version = "";
        String description = "";
        String author = "";
        String icon = "";
        String updateUrl = "";
        String downloadUrl = "";
        String runAt = UserScript.DOC_END;
        boolean noFrames = false;
        boolean hasRunAt = false;

        String[] lines = source.split("\\r?\\n", -1);
        for (String line : lines) {
            if (!inMetadata) {
                if (line.contains("==UserScript==")) {
                    inMetadata = true;
                }
                continue;
            }
            if (line.contains("==/UserScript==")) {
                ended = true;
                break;
            }

            Matcher matcher = METADATA_LINE.matcher(line);
            if (!matcher.matches()) {
                continue;
            }
            String key = matcher.group(1).toLowerCase(Locale.ROOT);
            String value = matcher.group(2) == null ? "" : matcher.group(2).trim();

            if (!KNOWN_DIRECTIVES.contains(key)) {
                warn(result, script, "Unsupported metadata directive @" + matcher.group(1));
                continue;
            }

            switch (key) {
                case "name":
                    if (!value.isEmpty() && name.isEmpty()) {
                        name = value;
                    }
                    break;
                case "namespace":
                    if (!value.isEmpty() && namespace.isEmpty()) {
                        namespace = value;
                    }
                    break;
                case "version":
                    if (!value.isEmpty() && version.isEmpty()) {
                        version = value;
                    }
                    break;
                case "description":
                    if (description.isEmpty()) {
                        description = value;
                    }
                    break;
                case "author":
                    if (author.isEmpty()) {
                        author = value;
                    }
                    break;
                case "icon":
                    if (!value.isEmpty() && icon.isEmpty()) {
                        if (isHttpUrl(value)) {
                            icon = value;
                        } else {
                            warn(result, script, "Invalid @icon URL: " + value);
                        }
                    }
                    break;
                case "match":
                    if (UserScriptMatcher.isValidMatchPattern(value)) {
                        script.getMatchPatterns().add(value);
                    } else {
                        warn(result, script, "Invalid @match pattern: " + value);
                    }
                    break;
                case "include":
                    if (UserScriptMatcher.isValidIncludePattern(value)) {
                        script.getIncludePatterns().add(value);
                    } else {
                        warn(result, script, "Invalid @include pattern: " + value);
                    }
                    break;
                case "exclude":
                    if (UserScriptMatcher.isValidIncludePattern(value)) {
                        script.getExcludePatterns().add(value);
                    } else {
                        warn(result, script, "Invalid @exclude pattern: " + value);
                    }
                    break;
                case "run-at":
                    if (RUN_AT_VALUES.contains(value.toLowerCase(Locale.ROOT))) {
                        runAt = value.toLowerCase(Locale.ROOT);
                        hasRunAt = true;
                    } else {
                        warn(result, script, "Invalid @run-at value '" + value
                                + "', falling back to document-end");
                    }
                    break;
                case "noframes":
                    noFrames = true;
                    break;
                case "grant":
                    if (value.isEmpty()) {
                        warn(result, script, "Empty @grant directive");
                    } else {
                        if (!script.getGrants().contains(value)) {
                            script.getGrants().add(value);
                        }
                        if (!"none".equals(value)
                                && !UserScriptPermissionManager.isSupportedGrant(value)) {
                            warn(result, script, "Unsupported @grant: " + value);
                        }
                    }
                    break;
                case "require":
                    if (isHttpUrl(value)) {
                        if (!script.getRequireUrls().contains(value)) {
                            script.getRequireUrls().add(value);
                        }
                    } else {
                        warn(result, script, "Invalid @require URL: " + value);
                    }
                    break;
                case "resource":
                    parseResource(script, result, value);
                    break;
                case "updateurl":
                    if (isHttpUrl(value)) {
                        updateUrl = value;
                    } else if (!value.isEmpty()) {
                        warn(result, script, "Invalid @updateURL: " + value);
                    }
                    break;
                case "downloadurl":
                    if (isHttpUrl(value)) {
                        downloadUrl = value;
                    } else if (!value.isEmpty()) {
                        warn(result, script, "Invalid @downloadURL: " + value);
                    }
                    break;
                default:
                    break;
            }
        }

        if (!ended) {
            result.errors.add("Missing ==/UserScript== metadata terminator");
        }
        if (name.isEmpty()) {
            warn(result, script, "Missing @name metadata");
            name = "Unnamed script";
        }
        if (script.getMatchPatterns().isEmpty() && script.getIncludePatterns().isEmpty()) {
            warn(result, script, "No @match or @include rules; script will never run");
        }
        if (!hasRunAt) {
            runAt = UserScript.DOC_END;
        }

        script.setName(name);
        script.setNameSpace(namespace);
        script.setVersion(version);
        script.setDescription(description);
        script.setAuthor(author);
        script.setIconUrl(icon);
        script.setRunAt(runAt);
        script.setNoFrames(noFrames);
        script.setUpdateUrl(updateUrl);
        script.setDownloadUrl(downloadUrl);

        script.getMetadataWarnings().addAll(result.warnings);
        script.getMetadataErrors().addAll(result.errors);
        result.valid = result.errors.isEmpty();
        return result;
    }

    private static void parseResource(UserScript script, Result result, String value) {
        if (value.isEmpty()) {
            warn(result, script, "Empty @resource directive");
            return;
        }
        int space = -1;
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) {
                space = i;
                break;
            }
        }
        if (space <= 0) {
            warn(result, script, "Invalid @resource (expected 'name url'): " + value);
            return;
        }
        String resourceName = value.substring(0, space).trim();
        String resourceUrl = value.substring(space).trim();
        if (resourceName.isEmpty() || !isHttpUrl(resourceUrl)) {
            warn(result, script, "Invalid @resource URL: " + value);
            return;
        }
        for (UserScriptResource existing : script.getResources()) {
            if (existing.name.equals(resourceName)) {
                warn(result, script, "Duplicate @resource name: " + resourceName);
                return;
            }
        }
        script.getResources().add(new UserScriptResource(resourceName, resourceUrl));
    }

    private static void warn(Result result, UserScript script, String message) {
        if (!result.warnings.contains(message)) {
            result.warnings.add(message);
            script.getMetadataWarnings().add(message);
        }
    }

    private static void applyDefaults(UserScript script, Result result) {
        if (script == null) {
            return;
        }
        if (script.getName() == null || script.getName().isEmpty()
                || "@name".equals(script.getName())) {
            script.setName("Unnamed script");
        }
        if (script.getRunAt() == null || script.getRunAt().isEmpty()) {
            script.setRunAt(UserScript.DOC_END);
        }
        script.getMetadataErrors().addAll(result.errors);
        script.getMetadataWarnings().addAll(result.warnings);
    }

    public static boolean isHttpUrl(String value) {
        if (value == null || value.trim().isEmpty()) {
            return false;
        }
        try {
            URL url = new URL(value.trim());
            String protocol = url.getProtocol();
            return ("http".equalsIgnoreCase(protocol) || "https".equalsIgnoreCase(protocol))
                    && url.getHost() != null && !url.getHost().isEmpty();
        } catch (MalformedURLException e) {
            return false;
        }
    }
}
