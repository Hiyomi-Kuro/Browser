/*      Copyright (C) 2023 woheller69

        This program is free software: you can redistribute it and/or modify
        it under the terms of the GNU General Public License as published by
        the Free Software Foundation, either version 3 of the License, or
        (at your option) any later version.

        This program is distributed in the hope that it will be useful,
        but WITHOUT ANY WARRANTY; without even the implied warranty of
        MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
        GNU General Public License for more details.

        You should have received a copy of the GNU General Public License
        along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package com.kaori.browser.database;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;

public class UserScript {
    private String script;
    private String type;
    private int id;
    private int rank;
    private boolean active;

    // Parsed metadata (also persisted in dedicated columns from schema v2 onwards).
    private String name;
    private String nameSpace;
    private String version;
    private String description;
    private String author;
    private String iconUrl;
    private String runAt;
    private boolean noFrames;
    private final List<String> matchPatterns = new ArrayList<>();
    private final List<String> includePatterns = new ArrayList<>();
    private final List<String> excludePatterns = new ArrayList<>();
    private final List<String> requireUrls = new ArrayList<>();
    private final List<String> grants = new ArrayList<>();
    private final List<UserScriptResource> resources = new ArrayList<>();
    private final List<String> metadataWarnings = new ArrayList<>();
    private final List<String> metadataErrors = new ArrayList<>();

    // Management metadata.
    private String sourceUrl;
    private String updateUrl;
    private String downloadUrl;
    private String sourceKind;
    private List<String> approvedGrants = new ArrayList<>();
    private List<String> disabledHosts = new ArrayList<>();
    private long installedAt;
    private long updatedAt;
    private long lastRunAt;
    private String lastRunStatus;
    private String lastRunUrl;
    private String lastError;
    private long lastUpdateCheck;
    private boolean autoUpdate;
    private boolean tempDisabled;
    private String originalScript;
    private String backupScript;
    private String backupVersion;
    private String etag;
    private String lastModified;

    public static String META_BEGIN = "// ==UserScript==";
    public static String META_END = "// ==/UserScript==";
    public static String DOC_START = "document-start";
    public static String DOC_BODY = "document-body";
    public static String DOC_END = "document-end";
    public static String DOC_IDLE = "document-idle";

    public UserScript() {
    }

    public UserScript(int id, String script, String type, int rank, boolean active) {
        this.id = id;
        this.script = script;
        this.type = type;
        this.rank = rank;
        this.active = active;
    }

    public List<String> getMatchPatterns() {return matchPatterns;}

    public List<String> getIncludePatterns() {return includePatterns;}

    public List<String> getExcludePatterns() {return excludePatterns;}

    public List<String> getRequireUrls() {return requireUrls;}

    public List<String> getGrants() {return grants;}

    public List<UserScriptResource> getResources() {return resources;}

    public List<String> getMetadataWarnings() {return metadataWarnings;}

    public List<String> getMetadataErrors() {return metadataErrors;}

    public void clearParsedMetadata() {
        matchPatterns.clear();
        includePatterns.clear();
        excludePatterns.clear();
        requireUrls.clear();
        grants.clear();
        resources.clear();
        metadataWarnings.clear();
        metadataErrors.clear();
    }

    public String getScript() {
        return script;
    }

    public void setScript(String script) {this.script = script;}

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public int getRank() {
        return rank;
    }

    public void setRank(int rank) {
        this.rank = rank;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public boolean isEnabled() {
        return active && !tempDisabled;
    }

    public String getName() {
        if (name != null && !name.isEmpty()) {
            return name;
        }
        return legacyValue("@name", "@name");
    }

    public void setName(String name) {this.name = name;}

    public String getNameSpace() {
        if (nameSpace != null && !nameSpace.isEmpty()) {
            return nameSpace;
        }
        return legacyValue("@namespace", "@namespace");
    }

    public void setNameSpace(String nameSpace) {this.nameSpace = nameSpace;}

    public String getVersion() {
        return version == null ? "" : version;
    }

    public void setVersion(String version) {this.version = version;}

    public String getDescription() {
        return description == null ? "" : description;
    }

    public void setDescription(String description) {this.description = description;}

    public String getAuthor() {
        return author == null ? "" : author;
    }

    public void setAuthor(String author) {this.author = author;}

    public String getIconUrl() {
        return iconUrl == null ? "" : iconUrl;
    }

    public void setIconUrl(String iconUrl) {this.iconUrl = iconUrl;}

    public String getRunAt() {
        if (runAt == null || runAt.isEmpty()) {
            return type == null || type.isEmpty() ? DOC_END : type;
        }
        return runAt;
    }

    public void setRunAt(String runAt) {
        this.runAt = runAt;
        if (runAt != null) {
            this.type = runAt;
        }
    }

    public boolean isNoFrames() {
        return noFrames;
    }

    public void setNoFrames(boolean noFrames) {this.noFrames = noFrames;}

    public String getSourceUrl() {
        return sourceUrl == null ? "" : sourceUrl;
    }

    public void setSourceUrl(String sourceUrl) {this.sourceUrl = sourceUrl;}

    public String getUpdateUrl() {
        return updateUrl == null ? "" : updateUrl;
    }

    public void setUpdateUrl(String updateUrl) {this.updateUrl = updateUrl;}

    public String getDownloadUrl() {
        return downloadUrl == null ? "" : downloadUrl;
    }

    public void setDownloadUrl(String downloadUrl) {this.downloadUrl = downloadUrl;}

    public String getSourceKind() {
        return sourceKind == null ? "" : sourceKind;
    }

    public void setSourceKind(String sourceKind) {this.sourceKind = sourceKind;}

    public List<String> getApprovedGrants() {
        return approvedGrants;
    }

    public void setApprovedGrants(List<String> approvedGrants) {
        this.approvedGrants = approvedGrants == null ? new ArrayList<>() : new ArrayList<>(approvedGrants);
    }

    public List<String> getDisabledHosts() {
        return disabledHosts;
    }

    public void setDisabledHosts(List<String> disabledHosts) {
        this.disabledHosts = disabledHosts == null ? new ArrayList<>() : new ArrayList<>(disabledHosts);
    }

    public long getInstalledAt() {return installedAt;}

    public void setInstalledAt(long installedAt) {this.installedAt = installedAt;}

    public long getUpdatedAt() {return updatedAt;}

    public void setUpdatedAt(long updatedAt) {this.updatedAt = updatedAt;}

    public long getLastRunAt() {return lastRunAt;}

    public void setLastRunAt(long lastRunAt) {this.lastRunAt = lastRunAt;}

    public String getLastRunStatus() {
        return lastRunStatus == null ? "" : lastRunStatus;
    }

    public void setLastRunStatus(String lastRunStatus) {this.lastRunStatus = lastRunStatus;}

    public String getLastRunUrl() {
        return lastRunUrl == null ? "" : lastRunUrl;
    }

    public void setLastRunUrl(String lastRunUrl) {this.lastRunUrl = lastRunUrl;}

    public String getLastError() {
        return lastError == null ? "" : lastError;
    }

    public void setLastError(String lastError) {this.lastError = lastError;}

    public long getLastUpdateCheck() {return lastUpdateCheck;}

    public void setLastUpdateCheck(long lastUpdateCheck) {this.lastUpdateCheck = lastUpdateCheck;}

    public boolean isAutoUpdate() {return autoUpdate;}

    public void setAutoUpdate(boolean autoUpdate) {this.autoUpdate = autoUpdate;}

    public boolean isTempDisabled() {return tempDisabled;}

    public void setTempDisabled(boolean tempDisabled) {this.tempDisabled = tempDisabled;}

    public String getOriginalScript() {
        return originalScript == null ? "" : originalScript;
    }

    public void setOriginalScript(String originalScript) {this.originalScript = originalScript;}

    public String getBackupScript() {
        return backupScript == null ? "" : backupScript;
    }

    public void setBackupScript(String backupScript) {this.backupScript = backupScript;}

    public String getBackupVersion() {
        return backupVersion == null ? "" : backupVersion;
    }

    public void setBackupVersion(String backupVersion) {this.backupVersion = backupVersion;}

    public String getEtag() {
        return etag == null ? "" : etag;
    }

    public void setEtag(String etag) {this.etag = etag;}

    public String getLastModified() {
        return lastModified == null ? "" : lastModified;
    }

    public void setLastModified(String lastModified) {this.lastModified = lastModified;}

    private String legacyValue(String marker, String fallback) {
        if (script == null) {
            return fallback;
        }
        try (Scanner scanner = new Scanner(script)) {
            String search = marker.toLowerCase(Locale.ROOT);
            while (scanner.hasNextLine()) {
                String line = scanner.nextLine();
                String lower = line.toLowerCase(Locale.ROOT);
                int index = lower.indexOf(search + " ");
                if (index >= 0 && line.contains("//")) {
                    String value = line.substring(index + search.length()).trim();
                    if (!value.isEmpty()) {
                        return value;
                    }
                }
                if (line.contains(META_END)) {
                    break;
                }
            }
        }
        return fallback;
    }

    public static String getTypefromScript(String script) {
        if (script == null) {
            return DOC_END;
        }
        String runAt = DOC_END; // default value
        try (Scanner scanner = new Scanner(script)) {
            while (scanner.hasNextLine()) {
                String line = scanner.nextLine();
                if (line.contains("@run-at")) {
                    String[] parts = line.split("@run-at", 2);
                    if (parts.length > 1) {
                        String value = parts[1].trim().toLowerCase(Locale.ROOT);
                        if (DOC_START.equals(value) || DOC_BODY.equals(value)
                                || DOC_END.equals(value) || DOC_IDLE.equals(value)) {
                            runAt = value;
                        }
                    }
                    break;
                }
                if (line.contains(META_END)) {
                    break;
                }
            }
        } catch (RuntimeException ignored) {
            return DOC_END;
        }
        return runAt;
    }
}
