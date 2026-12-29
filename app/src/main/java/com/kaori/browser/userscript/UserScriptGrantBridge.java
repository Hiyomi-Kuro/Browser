package com.kaori.browser.userscript;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import android.webkit.JavascriptInterface;

import androidx.core.content.ContextCompat;

import com.kaori.browser.R;
import com.kaori.browser.database.UserScript;
import com.kaori.browser.view.NinjaWebView;
import com.kaori.browser.view.NinjaToast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Native bridge for explicitly granted GM APIs.
 *
 * Security model (Android WebView has no userscript isolated world):
 * - Every script gets a random per-WebView token stored only inside the
 *   generated wrapper closure. The bridge rejects calls with unknown tokens.
 * - The owning script must still exist, be enabled, match the current page URL
 *   and have the exact capability approved by the user.
 * - No generic shell/file/system or arbitrary Java reflection interface is
 *   exposed. GM_xmlhttpRequest is restricted to HTTP(S), bounded in size/time
 *   and requires an explicit high-risk grant.
 */
public final class UserScriptGrantBridge {
    private static final String TAG = "UserScriptBridge";
    private static final String CHANNEL_ID = "userscript_notifications";
    private static final int MAX_VALUE_BYTES = 1024 * 1024;
    private static final int MAX_XHR_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_XHR_TIMEOUT_MS = 30_000;
    private static final ExecutorService XHR_EXECUTOR = Executors.newFixedThreadPool(3);

    private final Context context;
    private final NinjaWebView webView;
    private final UserScriptRepository repository;
    private final Map<String, Integer> scriptIdByToken = new ConcurrentHashMap<>();
    private final Map<Integer, String> tokenByScriptId = new ConcurrentHashMap<>();
    private final Map<String, String> channelByToken = new ConcurrentHashMap<>();
    private final Map<String, MenuCommand> menuCommands = new ConcurrentHashMap<>();
    private final Map<String, HttpURLConnection> activeRequests = new ConcurrentHashMap<>();
    private final Map<String, Boolean> cancelledRequests = new ConcurrentHashMap<>();
    private volatile String currentPageUrl = "";

    public static final class MenuCommand {
        public final String id;
        public final String name;
        public final int scriptId;
        public final String scriptName;
        public final String token;
        public final String callbackId;
        public final String channel;

        MenuCommand(String id, String name, int scriptId, String scriptName,
                    String token, String callbackId, String channel) {
            this.id = id;
            this.name = name;
            this.scriptId = scriptId;
            this.scriptName = scriptName;
            this.token = token;
            this.callbackId = callbackId;
            this.channel = channel;
        }
    }

    public UserScriptGrantBridge(Context context, NinjaWebView webView) {
        this.context = context.getApplicationContext();
        this.webView = webView;
        this.repository = new UserScriptRepository(this.context);
    }

    public void beginPage(String url) {
        String pageUrl = url == null ? "" : url;
        if (!pageUrl.equals(currentPageUrl)) {
            menuCommands.clear();
        }
        currentPageUrl = pageUrl;
    }

    public String registerScript(UserScript script) {
        int scriptId = script.getId();
        String token = tokenByScriptId.get(scriptId);
        if (token != null) {
            scriptIdByToken.putIfAbsent(token, scriptId);
            return token;
        }
        String newToken = UUID.randomUUID().toString();
        String existing = tokenByScriptId.putIfAbsent(scriptId, newToken);
        token = existing != null ? existing : newToken;
        scriptIdByToken.put(token, scriptId);
        return token;
    }

    public void clearAll() {
        scriptIdByToken.clear();
        tokenByScriptId.clear();
        channelByToken.clear();
        menuCommands.clear();
        cancelledRequests.clear();
        for (HttpURLConnection connection : activeRequests.values()) {
            try {
                connection.disconnect();
            } catch (RuntimeException ignored) {
            }
        }
        activeRequests.clear();
    }

    public List<MenuCommand> getMenuCommandsForCurrentPage() {
        List<MenuCommand> result = new ArrayList<>();
        for (MenuCommand command : menuCommands.values()) {
            UserScript script = validatedScript(command.token);
            if (script != null && script.getId() == command.scriptId) {
                result.add(command);
            }
        }
        Collections.sort(result, (a, b) -> a.name.compareToIgnoreCase(b.name));
        return result;
    }

    public boolean hasMenuCommands() {
        return !getMenuCommandsForCurrentPage().isEmpty();
    }

    public boolean invokeMenuCommand(String commandId) {
        MenuCommand command = menuCommands.get(commandId);
        if (command == null) {
            return false;
        }
        UserScript script = validatedScript(command.token);
        if (script == null || script.getId() != command.scriptId) {
            return false;
        }
        String channel = channelByToken.get(command.token);
        if (channel == null || channel.isEmpty()) {
            return false;
        }
        runOnMain(() -> webView.evaluateJavascript(
                "try{if(window[" + JSONObject.quote(channel) + "])window["
                        + JSONObject.quote(channel) + "]("
                        + JSONObject.quote(command.callbackId) + ",null);}catch(e){}", null));
        return true;
    }

    // ------------------------------------------------------------------
    // Token / permission validation
    // ------------------------------------------------------------------

    private UserScript scriptForToken(String token) {
        if (token == null) {
            return null;
        }
        Integer scriptId = scriptIdByToken.get(token);
        if (scriptId == null) {
            return null;
        }
        return repository.getScript(scriptId);
    }

    private UserScript validatedScript(String token) {
        UserScript script = scriptForToken(token);
        if (script == null || !repository.isGlobalEnabled()) {
            return null;
        }
        if (!script.isActive() || script.isTempDisabled()) {
            return null;
        }
        String url = currentPageUrl;
        if ((url == null || url.isEmpty()) && webView != null && webView.getUrl() != null) {
            url = webView.getUrl();
        }
        if (url != null && !url.isEmpty() && !UserScriptMatcher.matches(script, url)) {
            return null;
        }
        return script;
    }

    private UserScript validatedForCapability(String token, String capability) {
        UserScript script = validatedScript(token);
        if (script == null) {
            return null;
        }
        if (!UserScriptPermissionManager.hasCapability(script, capability)) {
            UserScriptLogManager.warn(context, script, "permission",
                    "Denied GM API capability '" + capability + "' (not declared or not approved)");
            return null;
        }
        return script;
    }

    // ------------------------------------------------------------------
    // Storage API
    // ------------------------------------------------------------------

    @JavascriptInterface
    public String getValue(String token, String key) {
        UserScript script = validatedForCapability(token, "storage.read");
        if (script == null || key == null) {
            return null;
        }
        return repository.getValue(script.getId(), key);
    }

    @JavascriptInterface
    public void setValue(String token, String key, String jsonValue) {
        UserScript script = validatedForCapability(token, "storage.write");
        if (script == null || key == null || jsonValue == null) {
            return;
        }
        if (jsonValue.length() > MAX_VALUE_BYTES) {
            UserScriptLogManager.warn(context, script, "gm",
                    "GM_setValue rejected: value exceeds " + MAX_VALUE_BYTES + " bytes");
            return;
        }
        repository.setValue(script.getId(), key, jsonValue);
    }

    @JavascriptInterface
    public void deleteValue(String token, String key) {
        UserScript script = validatedForCapability(token, "storage.delete");
        if (script == null || key == null) {
            return;
        }
        repository.deleteValue(script.getId(), key);
    }

    @JavascriptInterface
    public String listValues(String token) {
        UserScript script = validatedForCapability(token, "storage.list");
        if (script == null) {
            return "[]";
        }
        return new JSONArray(repository.listValues(script.getId())).toString();
    }

    @JavascriptInterface
    public String registerChannel(String token) {
        UserScript script = scriptForToken(token);
        if (script == null) {
            return "";
        }
        String channel = channelByToken.get(token);
        if (channel == null) {
            channel = "__kaori_cb_" + UUID.randomUUID().toString().replace("-", "");
            String existing = channelByToken.putIfAbsent(token, channel);
            if (existing != null) {
                channel = existing;
            }
        }
        return channel;
    }

    @JavascriptInterface
    public void log(String token, String scriptName, String message) {
        UserScript script = validatedForCapability(token, "log");
        if (script == null) {
            return;
        }
        Log.i(TAG, script.getName() + ": " + message);
        UserScriptLogManager.info(context, script, "gm", message);
    }

    @JavascriptInterface
    public void reportStart(String token, String url) {
        UserScript script = scriptForToken(token);
        if (script == null) {
            return;
        }
        if (url != null && !url.isEmpty() && UserScriptMatcher.matches(script, url)) {
            if (currentPageUrl == null || !url.equals(currentPageUrl)) {
                menuCommands.clear();
                currentPageUrl = url;
            }
        }
        long now = System.currentTimeMillis();
        repository.updateRunStatusById(script.getId(), now, "running", url, "");
        UserScriptLogManager.log(context, script.getId(), script.getName(),
                UserScriptLogManager.LEVEL_INFO, "start",
                "Script started at " + script.getRunAt(), null, url);
    }

    @JavascriptInterface
    public void reportRun(String token, String status, String message, String stack, String url) {
        UserScript script = scriptForToken(token);
        if (script == null) {
            return;
        }
        boolean ok = "ok".equals(status);
        long now = System.currentTimeMillis();
        repository.updateRunStatusById(script.getId(), now, ok ? "ok" : "error",
                url, ok ? "" : message);
        if (ok) {
            UserScriptLogManager.log(context, script.getId(), script.getName(),
                    UserScriptLogManager.LEVEL_INFO, "run",
                    "Executed successfully", null, url);
        } else {
            UserScriptLogManager.log(context, script.getId(), script.getName(),
                    UserScriptLogManager.LEVEL_ERROR, "error", message, stack, url);
        }
    }

    // ------------------------------------------------------------------
    // Style / clipboard / tabs
    // ------------------------------------------------------------------

    @JavascriptInterface
    public void setClipboard(String token, String text) {
        UserScript script = validatedForCapability(token, "clipboard");
        if (script == null || text == null || text.length() > 200_000) {
            return;
        }
        runOnMain(() -> {
            try {
                ClipboardManager clipboard =
                        (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("userscript", text));
                }
            } catch (RuntimeException e) {
                UserScriptLogManager.warn(context, script, "gm",
                        "Clipboard write failed: " + e.getMessage());
            }
        });
    }

    @JavascriptInterface
    public void openInTab(String token, String url, boolean active) {
        UserScript script = validatedForCapability(token, "tab");
        if (script == null || url == null) {
            return;
        }
        if (!UserScriptHttp.isHttpUrl(url)) {
            UserScriptLogManager.warn(context, script, "gm",
                    "GM_openInTab rejected non-http(s) URL");
            return;
        }
        Uri uri = Uri.parse(url);
        runOnMain(() -> {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                intent.setPackage(context.getPackageName());
                if (!(context instanceof Activity)) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                }
                context.startActivity(intent);
            } catch (RuntimeException e) {
                UserScriptLogManager.warn(context, script, "gm",
                        "GM_openInTab failed: " + e.getMessage());
            }
        });
    }

    // ------------------------------------------------------------------
    // Menu commands
    // ------------------------------------------------------------------

    @JavascriptInterface
    public String registerMenuCommand(String token, String name, String callbackId) {
        UserScript script = validatedForCapability(token, "menu");
        if (script == null || name == null || callbackId == null) {
            return "";
        }
        String id = "cmd_" + UUID.randomUUID().toString().replace("-", "");
        String channel = channelByToken.get(token);
        if (channel == null) {
            channel = registerChannel(token);
        }
        // Reloads of the same URL keep the same token/callback numbering; replace
        // an older registration with the same script+name instead of duplicating it.
        List<String> staleIds = new ArrayList<>();
        for (Map.Entry<String, MenuCommand> entry : menuCommands.entrySet()) {
            MenuCommand existing = entry.getValue();
            if (existing.scriptId == script.getId() && existing.name.equals(name)) {
                staleIds.add(entry.getKey());
            }
        }
        for (String staleId : staleIds) {
            menuCommands.remove(staleId);
        }
        menuCommands.put(id, new MenuCommand(id, name, script.getId(), script.getName(),
                token, callbackId, channel));
        UserScriptLogManager.info(context, script, "gm",
                "Registered menu command: " + name);
        return id;
    }

    @JavascriptInterface
    public void unregisterMenuCommand(String token, String id) {
        if (validatedForCapability(token, "menu") == null || id == null) {
            return;
        }
        MenuCommand command = menuCommands.get(id);
        if (command != null && token.equals(command.token)) {
            menuCommands.remove(id);
        }
    }

    // ------------------------------------------------------------------
    // Notifications
    // ------------------------------------------------------------------

    @JavascriptInterface
    public void notification(String token, String id, String title, String text, String image) {
        UserScript script = validatedForCapability(token, "notification");
        if (script == null) {
            return;
        }
        String safeTitle = title == null || title.isEmpty() ? script.getName() : title;
        String safeText = text == null ? "" : text;
        runOnMain(() -> {
            try {
                NotificationManager manager = (NotificationManager)
                        context.getSystemService(Context.NOTIFICATION_SERVICE);
                if (manager == null) {
                    return;
                }
                if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                        context, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    NinjaToast.show(context, safeTitle + ": " + safeText);
                    return;
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                            "Userscript notifications", NotificationManager.IMPORTANCE_DEFAULT);
                    manager.createNotificationChannel(channel);
                }
                Intent launch = context.getPackageManager()
                        .getLaunchIntentForPackage(context.getPackageName());
                PendingIntent pendingIntent = null;
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                    if (Build.VERSION.SDK_INT >= 23) {
                        flags |= PendingIntent.FLAG_IMMUTABLE;
                    }
                    pendingIntent = PendingIntent.getActivity(context, 0, launch, flags);
                }
                Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? new Notification.Builder(context, CHANNEL_ID)
                        : new Notification.Builder(context);
                builder.setSmallIcon(R.drawable.ic_launcher_monochrome)
                        .setContentTitle(safeTitle)
                        .setContentText(safeText)
                        .setAutoCancel(true);
                if (pendingIntent != null) {
                    builder.setContentIntent(pendingIntent);
                }
                int notificationId = id == null ? 0 : id.hashCode();
                manager.notify(notificationId, builder.build());
            } catch (RuntimeException e) {
                UserScriptLogManager.warn(context, script, "gm",
                        "GM_notification failed: " + e.getMessage());
                NinjaToast.show(context, safeTitle + ": " + safeText);
            }
        });
    }

    // ------------------------------------------------------------------
    // GM_xmlhttpRequest
    // ------------------------------------------------------------------

    @JavascriptInterface
    public void xhr(String token, String requestId, String requestJson) {
        UserScript script = validatedForCapability(token, "xhr");
        if (script == null) {
            dispatchXhr(token, requestId, errorResponse("Permission denied for GM_xmlhttpRequest", false));
            return;
        }
        if (requestId == null || requestJson == null) {
            return;
        }
        JSONObject request;
        try {
            request = new JSONObject(requestJson);
        } catch (Exception e) {
            dispatchXhr(token, requestId, errorResponse("Invalid request payload", false));
            return;
        }
        String url = request.optString("url", "");
        if (!UserScriptHttp.isHttpUrl(url)) {
            UserScriptLogManager.warn(context, script, "gm",
                    "GM_xmlhttpRequest rejected non-http(s) URL");
            dispatchXhr(token, requestId, errorResponse("Only http:// and https:// URLs are allowed", false));
            return;
        }
        String method = request.optString("method", "GET").toUpperCase(Locale.ROOT);
        if (!method.matches("GET|POST|PUT|DELETE|PATCH|HEAD")) {
            dispatchXhr(token, requestId, errorResponse("Unsupported HTTP method", false));
            return;
        }
        int timeout = request.optInt("timeout", 20_000);
        if (timeout <= 0) {
            timeout = 20_000;
        }
        timeout = Math.min(timeout, MAX_XHR_TIMEOUT_MS);
        final int effectiveTimeout = timeout;
        final String finalMethod = method;
        final String finalUrl = url;
        String key = requestKey(token, requestId);
        cancelledRequests.put(key, false);
        UserScriptLogManager.info(context, script, "gm", "GM_xmlhttpRequest " + method + " "
                + UserScriptLogManager.redact(url));

        XHR_EXECUTOR.execute(() -> {
            HttpURLConnection connection = null;
            try {
                if (Boolean.TRUE.equals(cancelledRequests.get(key))) {
                    return;
                }
                URL parsed = new URL(finalUrl);
                connection = (HttpURLConnection) parsed.openConnection();
                activeRequests.put(key, connection);
                connection.setConnectTimeout(Math.min(effectiveTimeout, 15_000));
                connection.setReadTimeout(effectiveTimeout);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestMethod(finalMethod);
                connection.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Linux; Android) KaoriBrowser-UserScript/2.0");
                JSONObject headers = request.optJSONObject("headers");
                if (headers != null) {
                    Iterator<String> keys = headers.keys();
                    while (keys.hasNext()) {
                        String headerName = keys.next();
                        String lower = headerName.toLowerCase(Locale.ROOT);
                        if (lower.equals("host") || lower.equals("content-length")
                                || lower.equals("connection") || lower.equals("transfer-encoding")) {
                            continue;
                        }
                        connection.setRequestProperty(headerName, headers.optString(headerName));
                    }
                }
                String data = request.optString("data", "");
                if (data != null && !data.isEmpty()
                        && !"GET".equals(finalMethod) && !"HEAD".equals(finalMethod)) {
                    connection.setDoOutput(true);
                    byte[] bytes = data.getBytes(StandardCharsets.UTF_8);
                    connection.setFixedLengthStreamingMode(bytes.length);
                    try (OutputStream out = connection.getOutputStream()) {
                        out.write(bytes);
                    }
                }
                if (Boolean.TRUE.equals(cancelledRequests.get(key))) {
                    return;
                }
                int status = connection.getResponseCode();
                InputStream stream = status >= 400 ? connection.getErrorStream()
                        : connection.getInputStream();
                String responseText = readLimited(stream, MAX_XHR_RESPONSE_BYTES);
                if (Boolean.TRUE.equals(cancelledRequests.get(key))) {
                    return;
                }
                JSONObject payload = new JSONObject();
                payload.put("status", status);
                payload.put("statusText", connection.getResponseMessage() == null
                        ? "" : connection.getResponseMessage());
                payload.put("responseText", responseText);
                payload.put("finalUrl", connection.getURL() == null
                        ? finalUrl : connection.getURL().toString());
                StringBuilder headersText = new StringBuilder();
                Map<String, List<String>> headerFields = connection.getHeaderFields();
                for (Map.Entry<String, List<String>> entry : headerFields.entrySet()) {
                    if (entry.getKey() == null) {
                        continue;
                    }
                    for (String value : entry.getValue()) {
                        headersText.append(entry.getKey()).append(": ")
                                .append(value).append("\r\n");
                    }
                }
                payload.put("responseHeaders", headersText.toString());
                payload.put("responseType", request.optString("responseType", "text"));
                dispatchXhr(token, requestId, payload);
            } catch (SocketTimeoutException e) {
                UserScriptLogManager.error(context, script, "gm",
                        "GM_xmlhttpRequest timed out: " + LogManagerRedaction.safe(finalUrl), e);
                dispatchXhr(token, requestId, errorResponse("Request timed out", true));
            } catch (IOException | RuntimeException e) {
                UserScriptLogManager.error(context, script, "gm",
                        "GM_xmlhttpRequest failed: " + LogManagerRedaction.safe(finalUrl), e);
                dispatchXhr(token, requestId, errorResponse(
                        e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), false));
            } catch (Exception e) {
                UserScriptLogManager.error(context, script, "gm",
                        "GM_xmlhttpRequest failed: " + LogManagerRedaction.safe(finalUrl), e);
                dispatchXhr(token, requestId, errorResponse(
                        e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), false));
            } finally {
                if (connection != null) {
                    try {
                        connection.disconnect();
                    } catch (RuntimeException ignored) {
                    }
                }
                activeRequests.remove(key);
                cancelledRequests.remove(key);
            }
        });
    }

    @JavascriptInterface
    public void abortXhr(String token, String requestId) {
        if (scriptForToken(token) == null || requestId == null) {
            return;
        }
        String key = requestKey(token, requestId);
        cancelledRequests.put(key, true);
        HttpURLConnection connection = activeRequests.get(key);
        if (connection != null) {
            try {
                connection.disconnect();
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static String requestKey(String token, String requestId) {
        return token + "\u001f" + requestId;
    }

    private JSONObject errorResponse(String message, boolean timeout) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("error", message == null ? "Request failed" : message);
            payload.put("timeout", timeout);
            payload.put("status", 0);
        } catch (Exception ignored) {
        }
        return payload;
    }

    private void dispatchXhr(String token, String requestId, JSONObject payload) {
        if (token == null || requestId == null) {
            return;
        }
        String channel = channelByToken.get(token);
        if (channel == null) {
            return;
        }
        String script = "try{if(window[" + JSONObject.quote(channel) + "])window["
                + JSONObject.quote(channel) + "](" + JSONObject.quote(requestId)
                + ",JSON.parse(" + JSONObject.quote(payload.toString()) + "));}catch(e){}";
        runOnMain(() -> {
            if (webView != null) {
                webView.evaluateJavascript(script, null);
            }
        });
    }

    private static String readLimited(InputStream inputStream, int maxBytes) throws IOException {
        if (inputStream == null) {
            return "";
        }
        try (InputStream input = inputStream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("Response exceeds " + maxBytes + " byte limit");
                }
                output.write(buffer, 0, read);
            }
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    private void runOnMain(Runnable runnable) {
        if (webView == null) {
            return;
        }
        webView.post(runnable);
    }

    private static final class LogManagerRedaction {
        static String safe(String value) {
            return UserScriptLogManager.redact(value == null ? "" : value);
        }
    }
}
