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

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import com.kaori.browser.userscript.UserScriptParser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

public class UserScriptsHelper extends SQLiteOpenHelper {
    private static final String TAG = "UserScriptsHelper";

    // Database Version: 1 = legacy scripts only, 2 = full manager schema.
    private static final int DATABASE_VERSION = 2;

    // Database Name
    private static final String DATABASE_NAME = "scripts.db";

    // Table Name
    private static final String TABLE_SCRIPTS = "Scripts";
    public static final String TABLE_DEPENDENCIES = "Dependencies";
    public static final String TABLE_LOGS = "ScriptLogs";

    // Legacy column names (kept stable for migration compatibility)
    private static final String SCRIPT = "script";
    private static final String TYPE = "type";
    private static final String RANK = "rank";
    private static final String ID = "id";
    private static final String ACTIVE = "active";

    // Schema v2 columns
    private static final String NAME = "name";
    private static final String NAMESPACE = "namespace";
    private static final String VERSION = "version";
    private static final String DESCRIPTION = "description";
    private static final String AUTHOR = "author";
    private static final String ICON_URL = "icon_url";
    private static final String RUN_AT = "run_at";
    private static final String NOFRAMES = "noframes";
    private static final String SOURCE_URL = "source_url";
    private static final String UPDATE_URL = "update_url";
    private static final String DOWNLOAD_URL = "download_url";
    private static final String SOURCE_KIND = "source_kind";
    private static final String APPROVED_GRANTS = "approved_grants";
    private static final String DISABLED_HOSTS = "disabled_hosts";
    private static final String INSTALLED_AT = "installed_at";
    private static final String UPDATED_AT = "updated_at";
    private static final String LAST_RUN_AT = "last_run_at";
    private static final String LAST_RUN_STATUS = "last_run_status";
    private static final String LAST_RUN_URL = "last_run_url";
    private static final String LAST_ERROR = "last_error";
    private static final String LAST_UPDATE_CHECK = "last_update_check";
    private static final String AUTO_UPDATE = "auto_update";
    private static final String TEMP_DISABLED = "temp_disabled";
    private static final String ORIGINAL_SCRIPT = "original_script";
    private static final String BACKUP_SCRIPT = "backup_script";
    private static final String BACKUP_VERSION = "backup_version";
    private static final String ETAG = "etag";
    private static final String LAST_MODIFIED = "last_modified";

    private static final String[] COLUMNS_V2 = {
            NAME, NAMESPACE, VERSION, DESCRIPTION, AUTHOR, ICON_URL, RUN_AT, NOFRAMES,
            SOURCE_URL, UPDATE_URL, DOWNLOAD_URL, SOURCE_KIND, APPROVED_GRANTS, DISABLED_HOSTS,
            INSTALLED_AT, UPDATED_AT, LAST_RUN_AT, LAST_RUN_STATUS, LAST_RUN_URL, LAST_ERROR,
            LAST_UPDATE_CHECK, AUTO_UPDATE, TEMP_DISABLED, ORIGINAL_SCRIPT, BACKUP_SCRIPT,
            BACKUP_VERSION, ETAG, LAST_MODIFIED
    };

    // Dependencies table columns
    private static final String DEP_URL = "url";
    private static final String DEP_CONTENT = "content";
    private static final String DEP_CONTENT_TYPE = "content_type";
    private static final String DEP_SIZE = "size";
    private static final String DEP_FETCHED_AT = "fetched_at";
    private static final String DEP_ETAG = "etag";
    private static final String DEP_LAST_MODIFIED = "last_modified";

    // Logs table columns
    private static final String LOG_ID = "id";
    private static final String LOG_SCRIPT_ID = "script_id";
    private static final String LOG_SCRIPT_NAME = "script_name";
    private static final String LOG_LEVEL = "level";
    private static final String LOG_EVENT = "event";
    private static final String LOG_MESSAGE = "message";
    private static final String LOG_STACK = "stack";
    private static final String LOG_URL = "url";
    private static final String LOG_TIME = "time";

    public static final int MAX_LOG_ROWS = 500;

    // create Table statement
    private static final String CREATE_TABLE_SCRIPTS = "CREATE TABLE " + TABLE_SCRIPTS + "("
            + ID + " INTEGER PRIMARY KEY AUTOINCREMENT,"
            + SCRIPT + " TEXT,"
            + TYPE + " TEXT,"
            + RANK + " INTEGER,"
            + ACTIVE + " BIT,"
            + NAME + " TEXT,"
            + NAMESPACE + " TEXT,"
            + VERSION + " TEXT,"
            + DESCRIPTION + " TEXT,"
            + AUTHOR + " TEXT,"
            + ICON_URL + " TEXT,"
            + RUN_AT + " TEXT,"
            + NOFRAMES + " INTEGER DEFAULT 0,"
            + SOURCE_URL + " TEXT,"
            + UPDATE_URL + " TEXT,"
            + DOWNLOAD_URL + " TEXT,"
            + SOURCE_KIND + " TEXT,"
            + APPROVED_GRANTS + " TEXT,"
            + DISABLED_HOSTS + " TEXT,"
            + INSTALLED_AT + " INTEGER DEFAULT 0,"
            + UPDATED_AT + " INTEGER DEFAULT 0,"
            + LAST_RUN_AT + " INTEGER DEFAULT 0,"
            + LAST_RUN_STATUS + " TEXT,"
            + LAST_RUN_URL + " TEXT,"
            + LAST_ERROR + " TEXT,"
            + LAST_UPDATE_CHECK + " INTEGER DEFAULT 0,"
            + AUTO_UPDATE + " INTEGER DEFAULT 0,"
            + TEMP_DISABLED + " INTEGER DEFAULT 0,"
            + ORIGINAL_SCRIPT + " TEXT,"
            + BACKUP_SCRIPT + " TEXT,"
            + BACKUP_VERSION + " TEXT,"
            + ETAG + " TEXT,"
            + LAST_MODIFIED + " TEXT);";

    private static final String CREATE_TABLE_DEPENDENCIES = "CREATE TABLE " + TABLE_DEPENDENCIES + "("
            + DEP_URL + " TEXT PRIMARY KEY,"
            + DEP_CONTENT + " TEXT,"
            + DEP_CONTENT_TYPE + " TEXT,"
            + DEP_SIZE + " INTEGER,"
            + DEP_FETCHED_AT + " INTEGER,"
            + DEP_ETAG + " TEXT,"
            + DEP_LAST_MODIFIED + " TEXT);";

    private static final String CREATE_TABLE_LOGS = "CREATE TABLE " + TABLE_LOGS + "("
            + LOG_ID + " INTEGER PRIMARY KEY AUTOINCREMENT,"
            + LOG_SCRIPT_ID + " INTEGER,"
            + LOG_SCRIPT_NAME + " TEXT,"
            + LOG_LEVEL + " TEXT,"
            + LOG_EVENT + " TEXT,"
            + LOG_MESSAGE + " TEXT,"
            + LOG_STACK + " TEXT,"
            + LOG_URL + " TEXT,"
            + LOG_TIME + " INTEGER);";

    public UserScriptsHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(CREATE_TABLE_SCRIPTS);
        db.execSQL(CREATE_TABLE_DEPENDENCIES);
        db.execSQL(CREATE_TABLE_LOGS);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            for (String column : COLUMNS_V2) {
                addColumnIfMissing(db, TABLE_SCRIPTS, column, columnSqlType(column));
            }
            db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_DEPENDENCIES + "("
                    + DEP_URL + " TEXT PRIMARY KEY,"
                    + DEP_CONTENT + " TEXT,"
                    + DEP_CONTENT_TYPE + " TEXT,"
                    + DEP_SIZE + " INTEGER,"
                    + DEP_FETCHED_AT + " INTEGER,"
                    + DEP_ETAG + " TEXT,"
                    + DEP_LAST_MODIFIED + " TEXT);");
            db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_LOGS + "("
                    + LOG_ID + " INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + LOG_SCRIPT_ID + " INTEGER,"
                    + LOG_SCRIPT_NAME + " TEXT,"
                    + LOG_LEVEL + " TEXT,"
                    + LOG_EVENT + " TEXT,"
                    + LOG_MESSAGE + " TEXT,"
                    + LOG_STACK + " TEXT,"
                    + LOG_URL + " TEXT,"
                    + LOG_TIME + " INTEGER);");
        }
    }

    private static String columnSqlType(String column) {
        switch (column) {
            case NOFRAMES:
            case INSTALLED_AT:
            case UPDATED_AT:
            case LAST_RUN_AT:
            case LAST_UPDATE_CHECK:
            case AUTO_UPDATE:
            case TEMP_DISABLED:
                return "INTEGER DEFAULT 0";
            default:
                return "TEXT";
        }
    }

    private static void addColumnIfMissing(SQLiteDatabase db, String table, String column, String sqlType) {
        if (hasColumn(db, table, column)) {
            return;
        }
        try {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + sqlType);
        } catch (SQLiteException e) {
            Log.w(TAG, "Unable to add column " + column + ": " + e.getMessage());
        }
    }

    private static boolean hasColumn(SQLiteDatabase db, String table, String column) {
        try (Cursor cursor = db.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            int nameIndex = cursor.getColumnIndex("name");
            while (cursor.moveToNext()) {
                if (nameIndex >= 0 && column.equalsIgnoreCase(cursor.getString(nameIndex))) {
                    return true;
                }
            }
        }
        return false;
    }

    public synchronized int addScript(UserScript userScript) throws SQLiteException {
        SQLiteDatabase database = this.getWritableDatabase();
        ContentValues values = toValues(userScript);
        int id = (int) database.insert(TABLE_SCRIPTS, null, values);
        database.close();
        return id;
    }

    public synchronized void updateScript(UserScript userScript) {
        SQLiteDatabase database = this.getWritableDatabase();
        ContentValues values = toValues(userScript);
        values.put(ID, userScript.getId());
        database.update(TABLE_SCRIPTS, values, ID + " = ?",
                new String[]{String.valueOf(userScript.getId())});
        database.close();
    }

    private ContentValues toValues(UserScript script) {
        ContentValues values = new ContentValues();
        values.put(SCRIPT, script.getScript());
        values.put(TYPE, script.getRunAt());
        values.put(RUN_AT, script.getRunAt());
        values.put(RANK, script.getRank());
        values.put(ACTIVE, script.isActive());
        values.put(NAME, script.getName());
        values.put(NAMESPACE, script.getNameSpace());
        values.put(VERSION, script.getVersion());
        values.put(DESCRIPTION, script.getDescription());
        values.put(AUTHOR, script.getAuthor());
        values.put(ICON_URL, script.getIconUrl());
        values.put(NOFRAMES, script.isNoFrames() ? 1 : 0);
        values.put(SOURCE_URL, script.getSourceUrl());
        values.put(UPDATE_URL, script.getUpdateUrl());
        values.put(DOWNLOAD_URL, script.getDownloadUrl());
        values.put(SOURCE_KIND, script.getSourceKind());
        values.put(APPROVED_GRANTS, stringListToJson(script.getApprovedGrants()));
        values.put(DISABLED_HOSTS, stringListToJson(script.getDisabledHosts()));
        values.put(INSTALLED_AT, script.getInstalledAt());
        values.put(UPDATED_AT, script.getUpdatedAt());
        values.put(LAST_RUN_AT, script.getLastRunAt());
        values.put(LAST_RUN_STATUS, script.getLastRunStatus());
        values.put(LAST_RUN_URL, script.getLastRunUrl());
        values.put(LAST_ERROR, script.getLastError());
        values.put(LAST_UPDATE_CHECK, script.getLastUpdateCheck());
        values.put(AUTO_UPDATE, script.isAutoUpdate() ? 1 : 0);
        values.put(TEMP_DISABLED, script.isTempDisabled() ? 1 : 0);
        values.put(ORIGINAL_SCRIPT, script.getOriginalScript());
        values.put(BACKUP_SCRIPT, script.getBackupScript());
        values.put(BACKUP_VERSION, script.getBackupVersion());
        values.put(ETAG, script.getEtag());
        values.put(LAST_MODIFIED, script.getLastModified());
        return values;
    }

    public synchronized void deleteScript(int id) throws SQLiteException {
        SQLiteDatabase database = this.getWritableDatabase();
        database.delete(TABLE_SCRIPTS, ID + " = ?", new String[]{Integer.toString(id)});
        database.close();
    }

    public synchronized void deleteAllScripts() throws SQLiteException {
        SQLiteDatabase database = this.getWritableDatabase();
        database.delete(TABLE_SCRIPTS, null, null);
        database.close();
    }

    public synchronized List<UserScript> getAllScripts() {
        SQLiteDatabase database = this.getReadableDatabase();
        List<UserScript> result = new ArrayList<>();
        Cursor cursor = null;
        try {
            cursor = database.query(TABLE_SCRIPTS, null, null, null, null, null, RANK);
            while (cursor.moveToNext()) {
                result.add(readScript(cursor));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
            database.close();
        }
        return result;
    }

    public synchronized UserScript getScriptById(int id) {
        SQLiteDatabase database = this.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = database.query(TABLE_SCRIPTS, null, ID + " = ?",
                    new String[]{String.valueOf(id)}, null, null, null, null);
            if (cursor.moveToFirst()) {
                return readScript(cursor);
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
            database.close();
        }
        return null;
    }

    public synchronized List<UserScript> getActiveScriptsByType(String type) {
        List<UserScript> result = new ArrayList<>();
        for (UserScript script : getAllScripts()) {
            if (script.isActive() && type != null && type.equals(script.getRunAt())) {
                result.add(script);
            }
        }
        return result;
    }

    public synchronized int getNumScripts() {
        SQLiteDatabase database = this.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = database.rawQuery("SELECT COUNT(*) FROM " + TABLE_SCRIPTS, null);
            if (cursor.moveToFirst()) {
                return cursor.getInt(0);
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
            database.close();
        }
        return 0;
    }

    public int getMaxRank() {
        int maxRank = 0;
        for (UserScript script : getAllScripts()) {
            if (script.getRank() > maxRank) {
                maxRank = script.getRank();
            }
        }
        return maxRank;
    }

    private UserScript readScript(Cursor cursor) {
        UserScript userScript = new UserScript();
        userScript.setId(getInt(cursor, ID, 0));
        userScript.setScript(getString(cursor, SCRIPT, ""));
        userScript.setType(getString(cursor, TYPE, UserScript.DOC_END));
        userScript.setRank(getInt(cursor, RANK, 0));
        userScript.setActive(getInt(cursor, ACTIVE, 1) == 1);

        String storedName = getString(cursor, NAME, "");
        String storedNamespace = getString(cursor, NAMESPACE, "");
        String storedVersion = getString(cursor, VERSION, "");
        String storedDescription = getString(cursor, DESCRIPTION, "");
        String storedAuthor = getString(cursor, AUTHOR, "");
        String storedIcon = getString(cursor, ICON_URL, "");
        userScript.setName(storedName);
        userScript.setNameSpace(storedNamespace);
        userScript.setVersion(storedVersion);
        userScript.setDescription(storedDescription);
        userScript.setAuthor(storedAuthor);
        userScript.setIconUrl(storedIcon);
        userScript.setRunAt(getString(cursor, RUN_AT, userScript.getType()));
        userScript.setNoFrames(getInt(cursor, NOFRAMES, 0) == 1);
        userScript.setSourceUrl(getString(cursor, SOURCE_URL, ""));
        userScript.setUpdateUrl(getString(cursor, UPDATE_URL, ""));
        userScript.setDownloadUrl(getString(cursor, DOWNLOAD_URL, ""));
        userScript.setSourceKind(getString(cursor, SOURCE_KIND, ""));

        int approvedIndex = cursor.getColumnIndex(APPROVED_GRANTS);
        boolean approvedLegacy = approvedIndex < 0 || cursor.isNull(approvedIndex);
        String approvedJson = getString(cursor, APPROVED_GRANTS, null);
        userScript.setApprovedGrants(jsonToStringList(approvedJson));
        userScript.setDisabledHosts(jsonToStringList(getString(cursor, DISABLED_HOSTS, null)));

        userScript.setInstalledAt(getLong(cursor, INSTALLED_AT, 0));
        userScript.setUpdatedAt(getLong(cursor, UPDATED_AT, 0));
        userScript.setLastRunAt(getLong(cursor, LAST_RUN_AT, 0));
        userScript.setLastRunStatus(getString(cursor, LAST_RUN_STATUS, ""));
        userScript.setLastRunUrl(getString(cursor, LAST_RUN_URL, ""));
        userScript.setLastError(getString(cursor, LAST_ERROR, ""));
        userScript.setLastUpdateCheck(getLong(cursor, LAST_UPDATE_CHECK, 0));
        userScript.setAutoUpdate(getInt(cursor, AUTO_UPDATE, 0) == 1);
        userScript.setTempDisabled(getInt(cursor, TEMP_DISABLED, 0) == 1);
        userScript.setOriginalScript(getString(cursor, ORIGINAL_SCRIPT, ""));
        userScript.setBackupScript(getString(cursor, BACKUP_SCRIPT, ""));
        userScript.setBackupVersion(getString(cursor, BACKUP_VERSION, ""));
        userScript.setEtag(getString(cursor, ETAG, ""));
        userScript.setLastModified(getString(cursor, LAST_MODIFIED, ""));

        // Reparse source for match/include/exclude/require/resource/grants and
        // warnings. Parse failures are caught by the parser itself.
        try {
            UserScriptParser.Result parsed = UserScriptParser.parse(userScript);
            if (!parsed.errors.isEmpty()) {
                if (storedName != null && !storedName.isEmpty()) {
                    userScript.setName(storedName);
                }
                if (storedNamespace != null && !storedNamespace.isEmpty()) {
                    userScript.setNameSpace(storedNamespace);
                }
                userScript.setVersion(storedVersion);
                userScript.setDescription(storedDescription);
                userScript.setAuthor(storedAuthor);
                userScript.setIconUrl(storedIcon);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to parse script " + userScript.getId(), e);
            userScript.getMetadataErrors().add("Parser failure: " + e.getMessage());
        }

        // Legacy scripts (schema v1 / migrated rows) keep their previously
        // declared grants as approved so existing behaviour is preserved.
        if (approvedLegacy) {
            userScript.setApprovedGrants(new ArrayList<>(userScript.getGrants()));
        }
        if (userScript.getOriginalScript().isEmpty()) {
            userScript.setOriginalScript(userScript.getScript());
        }
        return userScript;
    }

    private static int getInt(Cursor cursor, String column, int fallback) {
        int index = cursor.getColumnIndex(column);
        if (index < 0 || cursor.isNull(index)) {
            return fallback;
        }
        try {
            return cursor.getInt(index);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static long getLong(Cursor cursor, String column, long fallback) {
        int index = cursor.getColumnIndex(column);
        if (index < 0 || cursor.isNull(index)) {
            return fallback;
        }
        try {
            return cursor.getLong(index);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static String getString(Cursor cursor, String column, String fallback) {
        int index = cursor.getColumnIndex(column);
        if (index < 0 || cursor.isNull(index)) {
            return fallback;
        }
        try {
            return cursor.getString(index);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    public static String stringListToJson(List<String> values) {
        JSONArray array = new JSONArray();
        if (values != null) {
            for (String value : values) {
                array.put(value == null ? "" : value);
            }
        }
        return array.toString();
    }

    public static List<String> jsonToStringList(String json) {
        List<String> result = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) {
            return result;
        }
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                result.add(array.optString(i));
            }
        } catch (Exception ignored) {
            // Corrupt JSON is treated as empty rather than breaking the list.
        }
        return result;
    }

    // ---------------------------------------------------------------------
    // Dependency cache
    // ---------------------------------------------------------------------

    public static final class DependencyEntry {
        public final String url;
        public final String content;
        public final String contentType;
        public final long size;
        public final long fetchedAt;
        public final String etag;
        public final String lastModified;

        public DependencyEntry(String url, String content, String contentType, long size,
                               long fetchedAt, String etag, String lastModified) {
            this.url = url;
            this.content = content;
            this.contentType = contentType;
            this.size = size;
            this.fetchedAt = fetchedAt;
            this.etag = etag;
            this.lastModified = lastModified;
        }
    }

    public synchronized DependencyEntry getDependency(String url) {
        if (url == null) {
            return null;
        }
        SQLiteDatabase database = this.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = database.query(TABLE_DEPENDENCIES, null, DEP_URL + " = ?",
                    new String[]{url}, null, null, null, null);
            if (cursor.moveToFirst()) {
                return new DependencyEntry(
                        url,
                        getString(cursor, DEP_CONTENT, ""),
                        getString(cursor, DEP_CONTENT_TYPE, ""),
                        getLong(cursor, DEP_SIZE, 0),
                        getLong(cursor, DEP_FETCHED_AT, 0),
                        getString(cursor, DEP_ETAG, ""),
                        getString(cursor, DEP_LAST_MODIFIED, ""));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
            database.close();
        }
        return null;
    }

    public synchronized void saveDependency(DependencyEntry entry) {
        if (entry == null || entry.url == null) {
            return;
        }
        SQLiteDatabase database = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(DEP_URL, entry.url);
        values.put(DEP_CONTENT, entry.content);
        values.put(DEP_CONTENT_TYPE, entry.contentType);
        values.put(DEP_SIZE, entry.size);
        values.put(DEP_FETCHED_AT, entry.fetchedAt);
        values.put(DEP_ETAG, entry.etag);
        values.put(DEP_LAST_MODIFIED, entry.lastModified);
        database.insertWithOnConflict(TABLE_DEPENDENCIES, null, values, SQLiteDatabase.CONFLICT_REPLACE);
        database.close();
    }

    public synchronized void deleteDependenciesNotIn(Collection<String> usedUrls) {
        SQLiteDatabase database = this.getWritableDatabase();
        try {
            List<String> existing = new ArrayList<>();
            try (Cursor cursor = database.query(TABLE_DEPENDENCIES, new String[]{DEP_URL},
                    null, null, null, null, null)) {
                while (cursor.moveToNext()) {
                    existing.add(cursor.getString(0));
                }
            }
            for (String url : existing) {
                if (usedUrls == null || !usedUrls.contains(url)) {
                    database.delete(TABLE_DEPENDENCIES, DEP_URL + " = ?", new String[]{url});
                }
            }
        } finally {
            database.close();
        }
    }

    public synchronized void clearDependencies() {
        SQLiteDatabase database = this.getWritableDatabase();
        database.delete(TABLE_DEPENDENCIES, null, null);
        database.close();
    }

    // ---------------------------------------------------------------------
    // Runtime logs
    // ---------------------------------------------------------------------

    public static final class LogEntry {
        public long id;
        public int scriptId;
        public String scriptName;
        public String level;
        public String event;
        public String message;
        public String stack;
        public String url;
        public long time;
    }

    public synchronized void addLog(int scriptId, String scriptName, String level,
                                    String event, String message, String stack, String url,
                                    long time) {
        SQLiteDatabase database = this.getWritableDatabase();
        try {
            ContentValues values = new ContentValues();
            values.put(LOG_SCRIPT_ID, scriptId);
            values.put(LOG_SCRIPT_NAME, scriptName);
            values.put(LOG_LEVEL, level);
            values.put(LOG_EVENT, event);
            values.put(LOG_MESSAGE, message);
            values.put(LOG_STACK, stack);
            values.put(LOG_URL, url);
            values.put(LOG_TIME, time);
            database.insert(TABLE_LOGS, null, values);
            pruneLogs(database);
        } finally {
            database.close();
        }
    }

    private void pruneLogs(SQLiteDatabase database) {
        try {
            database.execSQL("DELETE FROM " + TABLE_LOGS + " WHERE " + LOG_ID + " NOT IN ("
                    + "SELECT " + LOG_ID + " FROM " + TABLE_LOGS
                    + " ORDER BY " + LOG_ID + " DESC LIMIT " + MAX_LOG_ROWS + ")");
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to prune script logs", e);
        }
    }

    public synchronized List<LogEntry> queryLogs(Integer scriptId, int limit) {
        SQLiteDatabase database = this.getReadableDatabase();
        List<LogEntry> result = new ArrayList<>();
        Cursor cursor = null;
        try {
            String selection = scriptId == null ? null : LOG_SCRIPT_ID + " = ?";
            String[] args = scriptId == null ? null : new String[]{String.valueOf(scriptId)};
            cursor = database.query(TABLE_LOGS, null, selection, args, null, null,
                    LOG_ID + " DESC", String.valueOf(Math.max(1, Math.min(limit, MAX_LOG_ROWS))));
            while (cursor.moveToNext()) {
                LogEntry entry = new LogEntry();
                entry.id = getLong(cursor, LOG_ID, 0);
                entry.scriptId = getInt(cursor, LOG_SCRIPT_ID, -1);
                entry.scriptName = getString(cursor, LOG_SCRIPT_NAME, "");
                entry.level = getString(cursor, LOG_LEVEL, "INFO");
                entry.event = getString(cursor, LOG_EVENT, "");
                entry.message = getString(cursor, LOG_MESSAGE, "");
                entry.stack = getString(cursor, LOG_STACK, "");
                entry.url = getString(cursor, LOG_URL, "");
                entry.time = getLong(cursor, LOG_TIME, 0);
                result.add(entry);
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
            database.close();
        }
        return result;
    }

    public synchronized void clearLogs() {
        SQLiteDatabase database = this.getWritableDatabase();
        database.delete(TABLE_LOGS, null, null);
        database.close();
    }

    public synchronized void deleteLogsForScript(int scriptId) {
        SQLiteDatabase database = this.getWritableDatabase();
        database.delete(TABLE_LOGS, LOG_SCRIPT_ID + " = ?", new String[]{String.valueOf(scriptId)});
        database.close();
    }
}
