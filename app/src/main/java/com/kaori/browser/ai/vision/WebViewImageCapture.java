package com.kaori.browser.ai.vision;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.util.Base64;
import android.webkit.WebView;

import com.kaori.browser.ai.agent.BrowserHost;

import java.io.ByteArrayOutputStream;

/** Captures and bounds the visible WebView viewport for a vision-capable model. */
public final class WebViewImageCapture {
    private static final int MAX_DIMENSION = 1280;
    private static final int MAX_JPEG_BYTES = 1_000_000;

    private WebViewImageCapture() {
    }

    /** Must be called on Android's main thread because it draws a live WebView. */
    public static Bitmap captureViewport(WebView webView) {
        if (webView == null || Looper.myLooper() != Looper.getMainLooper()) {
            return null;
        }
        int sourceWidth = webView.getWidth();
        int sourceHeight = webView.getHeight();
        if (sourceWidth <= 0 || sourceHeight <= 0) {
            return null;
        }

        float scale = Math.min(1f, MAX_DIMENSION / (float) Math.max(sourceWidth, sourceHeight));
        int outputWidth = Math.max(1, Math.round(sourceWidth * scale));
        int outputHeight = Math.max(1, Math.round(sourceHeight * scale));
        Bitmap bitmap;
        try {
            bitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(Color.WHITE);
            canvas.scale(scale, scale);
            webView.draw(canvas);
            return bitmap;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Captures on the UI thread through BrowserHost, then encodes on the caller thread. */
    public static String captureDataUrl(BrowserHost host, String expectedUrl) {
        if (host == null) {
            return null;
        }
        Bitmap bitmap = null;
        try {
            bitmap = host.captureCurrentPageBitmap(expectedUrl);
            return toDataUrl(bitmap);
        } catch (RuntimeException e) {
            return null;
        } finally {
            if (bitmap != null && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
        }
    }

    public static String toDataUrl(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) {
            return null;
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        for (int quality = 72; quality >= 48; quality -= 12) {
            output.reset();
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) {
                return null;
            }
            if (output.size() <= MAX_JPEG_BYTES) {
                return "data:image/jpeg;base64,"
                        + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP);
            }
        }
        return null;
    }
}
