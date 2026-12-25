package com.kaori.browser.ai.reader;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Local offline copies of pages saved for later reading. */
public final class ReadLaterStore {
    private static final String DIRECTORY = "read_later";

    public static final class Entry {
        public final String id;
        public final String title;
        public final String url;
        public final String markdown;
        public final String note;
        public final long savedAt;
        public final int progress;

        Entry(String id, String title, String url, String markdown, String note,
              long savedAt, int progress) {
            this.id = id;
            this.title = title;
            this.url = url;
            this.markdown = markdown;
            this.note = note;
            this.savedAt = savedAt;
            this.progress = Math.max(0, Math.min(100, progress));
        }

        JSONObject toJson() throws Exception {
            return new JSONObject().put("id", id).put("title", title).put("url", url)
                    .put("markdown", markdown).put("note", note).put("savedAt", savedAt)
                    .put("progress", progress);
        }

        static Entry fromJson(JSONObject json) {
            return new Entry(json.optString("id"), json.optString("title"),
                    json.optString("url"), json.optString("markdown"),
                    json.optString("note"), json.optLong("savedAt"), json.optInt("progress"));
        }
    }

    private ReadLaterStore() {
    }

    public static synchronized Entry save(Context context, PageSnapshot page) throws Exception {
        if (page == null || page.getUrl().isEmpty() || page.getMarkdown().isEmpty()) {
            throw new IllegalArgumentException("No page content to save");
        }
        String id = digest(page.getUrl());
        Entry previous = load(context, id);
        Entry entry = new Entry(id,
                page.getTitle().isEmpty() ? page.getUrl() : page.getTitle(),
                page.getUrl(), page.getMarkdown(), previous == null ? "" : previous.note,
                previous == null ? System.currentTimeMillis() : previous.savedAt,
                previous == null ? 0 : previous.progress);
        write(context, entry);
        return entry;
    }

    public static synchronized List<Entry> list(Context context, String query) {
        File[] files = directory(context).listFiles();
        List<Entry> entries = new ArrayList<>();
        if (files == null) return entries;
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        for (File file : files) {
            if (!file.getName().endsWith(".json")) continue;
            Entry entry = read(file);
            if (entry == null) continue;
            if (needle.isEmpty() || (entry.title + "\n" + entry.url + "\n" + entry.markdown
                    + "\n" + entry.note).toLowerCase(Locale.ROOT).contains(needle)) {
                entries.add(entry);
            }
        }
        Collections.sort(entries, new Comparator<Entry>() {
            @Override public int compare(Entry left, Entry right) {
                return Long.compare(right.savedAt, left.savedAt);
            }
        });
        return entries;
    }

    public static synchronized Entry update(Context context, String id, int progress, String note) {
        Entry old = load(context, id);
        if (old == null) return null;
        Entry updated = new Entry(old.id, old.title, old.url, old.markdown,
                note == null ? old.note : note, old.savedAt, progress < 0 ? old.progress : progress);
        try { write(context, updated); } catch (Exception ignored) { return old; }
        return updated;
    }

    public static synchronized void delete(Context context, String id) {
        if (id != null) new File(directory(context), id + ".json").delete();
    }

    private static Entry load(Context context, String id) {
        return read(new File(directory(context), id + ".json"));
    }

    private static void write(Context context, Entry entry) throws Exception {
        File file = new File(directory(context), entry.id + ".json");
        File temporary = new File(directory(context), entry.id + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(entry.toJson().toString().getBytes(StandardCharsets.UTF_8));
            output.flush();
            output.getFD().sync();
        }
        if (!temporary.renameTo(file)) {
            try (FileOutputStream output = new FileOutputStream(file)) {
                output.write(entry.toJson().toString().getBytes(StandardCharsets.UTF_8));
            }
            temporary.delete();
        }
    }

    private static Entry read(File file) {
        if (!file.exists()) return null;
        try (FileInputStream input = new FileInputStream(file);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return Entry.fromJson(new JSONObject(output.toString("UTF-8")));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static File directory(Context context) {
        File folder = new File(context.getApplicationContext().getFilesDir(), DIRECTORY);
        if (!folder.exists()) folder.mkdirs();
        return folder;
    }

    private static String digest(String value) throws Exception {
        byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte item : bytes) result.append(String.format(Locale.ROOT, "%02x", item));
        return result.toString();
    }
}
