package com.kaori.browser.userscript;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.kaori.browser.database.UserScript;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Local loopback HTTP server tests for download validation and limits. */
public class UserScriptHttpTest {
    private ServerSocket serverSocket;
    private Thread serverThread;
    private volatile boolean running;
    private String baseUrl;

    @Before
    public void setUp() throws Exception {
        serverSocket = new ServerSocket();
        serverSocket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
        running = true;
        serverThread = new Thread(this::serve, "userscript-http-test");
        serverThread.setDaemon(true);
        serverThread.start();
        baseUrl = "http://127.0.0.1:" + serverSocket.getLocalPort();
    }

    @After
    public void tearDown() throws Exception {
        running = false;
        if (serverSocket != null) {
            serverSocket.close();
        }
    }

    private void serve() {
        while (running) {
            try (Socket socket = serverSocket.accept()) {
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
                String requestLine = reader.readLine();
                if (requestLine == null) {
                    continue;
                }
                Map<String, String> headers = new HashMap<>();
                String line;
                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                    int colon = line.indexOf(':');
                    if (colon > 0) {
                        headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                                line.substring(colon + 1).trim());
                    }
                }
                String[] parts = requestLine.split(" ");
                String path = parts.length > 1 ? parts[1] : "/";
                handle(socket, path, headers);
            } catch (IOException ignored) {
                if (!running) {
                    return;
                }
            }
        }
    }

    private void handle(Socket socket, String path, Map<String, String> headers) throws IOException {
        if ("/script.user.js".equals(path)) {
            respond(socket, 200, "text/plain; charset=utf-8",
                    "// ==UserScript==\n// @name Remote Demo\n// @version 1.3.0\n"
                            + "// @match https://example.com/*\n// @run-at document-start\n"
                            + "// @grant GM_getValue\n// ==/UserScript==\nconsole.log('ok');\n",
                    null, null);
        } else if ("/html-error".equals(path)) {
            respond(socket, 200, "text/html; charset=utf-8",
                    "<!DOCTYPE html><html><body>not a script</body></html>", null, null);
        } else if ("/html-masquerade".equals(path)) {
            respond(socket, 200, "text/plain",
                    "<!DOCTYPE html><html><body>login required</body></html>", null, null);
        } else if ("/etag".equals(path)) {
            if ("\"v1\"".equals(headers.get("if-none-match"))) {
                respond(socket, 304, null, "", "\"v1\"", null);
            } else {
                respond(socket, 200, "application/javascript", "console.log('etag');",
                        "\"v1\"", null);
            }
        } else if ("/large".equals(path)) {
            respond(socket, 200, "text/plain", "0123456789ABCDEF", null, null);
        } else if ("/missing".equals(path)) {
            respond(socket, 404, "text/plain", "missing", null, null);
        } else if ("/redirect".equals(path)) {
            respond(socket, 302, null, "", null, baseUrl + "/script.user.js");
        } else {
            respond(socket, 404, "text/plain", "unknown", null, null);
        }
    }

    private static void respond(Socket socket, int status, String contentType, String body,
                                String etag, String location) throws IOException {
        byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        StringBuilder head = new StringBuilder();
        head.append("HTTP/1.1 ").append(status).append(" Status\r\n");
        if (contentType != null) {
            head.append("Content-Type: ").append(contentType).append("\r\n");
        }
        if (etag != null) {
            head.append("ETag: ").append(etag).append("\r\n");
        }
        if (location != null) {
            head.append("Location: ").append(location).append("\r\n");
        }
        head.append("Content-Length: ").append(bytes.length).append("\r\n");
        head.append("Connection: close\r\n\r\n");
        OutputStream out = socket.getOutputStream();
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (status != 304) {
            out.write(bytes);
        }
        out.flush();
    }

    @Test
    public void installsFromHttpUrlAndFollowsRedirect() throws Exception {
        UserScriptInstaller.Candidate candidate =
                UserScriptInstaller.fromUrl(baseUrl + "/script.user.js");
        assertEquals("Remote Demo", candidate.script.getName());
        assertEquals("1.3.0", candidate.script.getVersion());
        assertEquals(UserScript.DOC_START, candidate.script.getRunAt());
        assertEquals("url", candidate.script.getSourceKind());

        UserScriptInstaller.Candidate redirected =
                UserScriptInstaller.fromUrl(baseUrl + "/redirect");
        assertEquals("Remote Demo", redirected.script.getName());
        assertTrue(redirected.sourceUrl.contains("/script.user.js"));
    }

    @Test
    public void rejectsHtmlErrorPagesAndNonScripts() {
        try {
            UserScriptInstaller.fromUrl(baseUrl + "/html-error");
            fail("HTML content type must be rejected");
        } catch (UserScriptInstaller.InstallException expected) {
            assertTrue(expected.getMessage().contains("HTML"));
        }
        try {
            UserScriptInstaller.fromUrl(baseUrl + "/html-masquerade");
            fail("HTML body must be rejected");
        } catch (UserScriptInstaller.InstallException expected) {
            assertTrue(expected.getMessage().contains("HTML"));
        }
        try {
            UserScriptInstaller.fromUrl(baseUrl + "/missing");
            fail("HTTP 404 must fail");
        } catch (UserScriptInstaller.InstallException expected) {
            assertTrue(expected.getMessage().contains("404"));
        }
    }

    @Test
    public void supportsEtagNotModifiedAndSizeLimits() throws Exception {
        UserScriptHttp.Response first = UserScriptHttp.fetch(baseUrl + "/etag", 1024,
                "", "", true);
        assertEquals(200, first.status);
        assertEquals("\"v1\"", first.etag);
        assertFalse(first.notModified);

        UserScriptHttp.Response second = UserScriptHttp.fetch(baseUrl + "/etag", 1024,
                "\"v1\"", "", true);
        assertTrue(second.notModified);

        try {
            UserScriptHttp.fetch(baseUrl + "/large", 8, "", "", true);
            fail("Oversized response must be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("limit"));
        }
    }

    @Test
    public void validatesUrlSchemesAndHtmlHelpers() {
        assertNotNull(UserScriptInstaller.resolveInstallUrl(
                "https://github.com/a/b/blob/main/c.user.js"));
        assertTrue(UserScriptHttp.looksLikeHtml("<html><body>x</body></html>"));
        assertFalse(UserScriptHttp.isHttpUrl("file:///tmp/x.js"));
    }
}
