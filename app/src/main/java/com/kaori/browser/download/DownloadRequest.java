package com.kaori.browser.download;

/** Immutable description of a download requested by the browser UI. */
public final class DownloadRequest {

    public final String url;
    public final String fileName;
    public final String mimeType;
    public final String userAgent;
    public final String cookie;
    public final String referer;

    public DownloadRequest(String url, String fileName, String mimeType,
                           String userAgent, String cookie, String referer) {
        this.url = url;
        this.fileName = DownloadNames.sanitize(fileName);
        this.mimeType = mimeType == null ? "" : mimeType;
        this.userAgent = userAgent == null ? "" : userAgent;
        this.cookie = cookie == null ? "" : cookie;
        this.referer = referer == null ? "" : referer;
    }
}
