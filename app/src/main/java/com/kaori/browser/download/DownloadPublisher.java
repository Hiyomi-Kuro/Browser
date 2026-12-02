package com.kaori.browser.download;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/** Publishes a finished temporary file into {@code Download/Browser} via MediaStore. */
public final class DownloadPublisher {

    public static final String FOLDER = "Browser";

    private DownloadPublisher() {
    }

    public static String publish(Context context, DownloadTask task, File source) throws IOException {
        String fileName = withExtension(task.fileName,
                task.mimeType == null || task.mimeType.isEmpty()
                        ? DownloadNames.guessMimeType(task.fileName)
                        : task.mimeType);
        String mimeType = task.mimeType == null || task.mimeType.isEmpty()
                ? DownloadNames.guessMimeType(fileName)
                : cleanMime(task.mimeType);

        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        ContentResolver resolver = context.getContentResolver();
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("Unable to create the download file");
        }

        boolean copied = false;
        try (InputStream input = new FileInputStream(source);
             OutputStream output = resolver.openOutputStream(uri, "w")) {
            if (output == null) {
                throw new IOException("Unable to open the download file");
            }
            byte[] buffer = new byte[128 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) {
                    output.write(buffer, 0, read);
                }
            }
            output.flush();
            copied = true;
        } catch (Exception e) {
            throw new IOException("Unable to write the download file", e);
        } finally {
            if (!copied) {
                try {
                    resolver.delete(uri, null, null);
                } catch (Exception ignored) {
                    // Best effort.
                }
            }
        }

        ContentValues complete = new ContentValues();
        complete.put(MediaStore.MediaColumns.IS_PENDING, 0);
        try {
            resolver.update(uri, complete, null, null);
        } catch (Exception e) {
            try {
                resolver.delete(uri, null, null);
            } catch (Exception ignored) {
                // Best effort.
            }
            throw new IOException("Unable to finalize the download file", e);
        }

        //noinspection ResultOfMethodCallIgnored
        source.delete();
        return uri.toString();
    }

    private static String withExtension(String fileName, String mimeType) {
        String safe = DownloadNames.sanitize(fileName);
        if (!DownloadNames.extensionOf(safe).isEmpty()) {
            return safe;
        }
        String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(cleanMime(mimeType));
        if (extension == null || extension.isEmpty()) {
            return safe;
        }
        return safe + "." + extension.toLowerCase(Locale.US);
    }

    private static String cleanMime(String mime) {
        if (mime == null || mime.isEmpty()) {
            return "application/octet-stream";
        }
        int semicolon = mime.indexOf(';');
        String value = (semicolon >= 0 ? mime.substring(0, semicolon) : mime).trim().toLowerCase(Locale.US);
        return value.isEmpty() ? "application/octet-stream" : value;
    }
}
