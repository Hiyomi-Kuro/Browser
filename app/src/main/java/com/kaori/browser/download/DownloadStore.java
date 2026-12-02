package com.kaori.browser.download;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Persists download metadata in app-private storage.
 *
 * <p>Cookies are deliberately never written here; they are short-lived and
 * re-read from {@code CookieManager} when a download is resumed.</p>
 */
public final class DownloadStore {

    private static final String TAG = "DownloadStore";
    private static final String FILE_NAME = "tasks.json";

    private final File file;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "download-store");
        thread.setDaemon(true);
        return thread;
    });

    public DownloadStore(Context context) {
        File directory = new File(context.getFilesDir(), "downloads");
        if (!directory.exists()) {
            //noinspection ResultOfMethodCallIgnored
            directory.mkdirs();
        }
        this.file = new File(directory, FILE_NAME);
    }

    public List<DownloadTask> load() {
        if (!file.exists()) {
            return new ArrayList<>();
        }
        try {
            String payload = readFile(file);
            return decode(payload);
        } catch (Exception e) {
            Log.w(TAG, "Unable to read download state", e);
            return new ArrayList<>();
        }
    }

    public void saveAsync(List<DownloadTask> tasks) {
        final String payload = encode(tasks);
        writer.execute(() -> writeAtomically(payload));
    }

    public void saveNow(List<DownloadTask> tasks) {
        writeAtomically(encode(tasks));
    }

    public static String encode(List<DownloadTask> tasks) {
        JSONArray array = new JSONArray();
        for (DownloadTask task : tasks) {
            array.put(task.toJson());
        }
        JSONObject root = new JSONObject();
        try {
            root.put("version", 1);
            root.put("tasks", array);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to encode downloads", e);
        }
        return root.toString();
    }

    public static List<DownloadTask> decode(String payload) {
        List<DownloadTask> tasks = new ArrayList<>();
        if (payload == null || payload.isEmpty()) {
            return tasks;
        }
        try {
            JSONObject root = new JSONObject(payload);
            JSONArray array = root.optJSONArray("tasks");
            if (array == null) {
                return tasks;
            }
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item != null) {
                    DownloadTask task = DownloadTask.fromJson(item);
                    if (task.url != null && !task.url.isEmpty()) {
                        tasks.add(task);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to decode download state", e);
        }
        return tasks;
    }

    private void writeAtomically(String payload) {
        File temporary = new File(file.getParentFile(), FILE_NAME + ".tmp");
        try (FileOutputStream stream = new FileOutputStream(temporary);
             OutputStreamWriter out = new OutputStreamWriter(stream, StandardCharsets.UTF_8)) {
            out.write(payload);
            out.flush();
            stream.getFD().sync();
        } catch (Exception e) {
            Log.w(TAG, "Unable to save download state", e);
            return;
        }
        if (!temporary.renameTo(file)) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            if (!temporary.renameTo(file)) {
                Log.w(TAG, "Unable to replace download state file");
            }
        }
    }

    private static String readFile(File source) throws Exception {
        byte[] buffer = new byte[(int) Math.max(1L, source.length())];
        try (java.io.FileInputStream in = new java.io.FileInputStream(source)) {
            int offset = 0;
            while (offset < buffer.length) {
                int read = in.read(buffer, offset, buffer.length - offset);
                if (read < 0) {
                    break;
                }
                offset += read;
            }
            return new String(buffer, 0, offset, StandardCharsets.UTF_8);
        }
    }
}
