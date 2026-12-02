package com.kaori.browser.browser;

import android.net.Uri;

import java.util.Locale;

/** Resolves Xiaohongshu app links to their same-site web fallback URLs. */
public final class XiaohongshuLinkResolver {
    private static final String APP_SCHEME = "xhsdiscover";
    private static final String WEB_ORIGIN = "https://www.xiaohongshu.com";
    private static final String WEB_DOMAIN = "xiaohongshu.com";

    private XiaohongshuLinkResolver() {
    }

    public static boolean isAppLink(Uri uri) {
        return uri != null && APP_SCHEME.equalsIgnoreCase(uri.getScheme());
    }

    /** Returns whether the URI points to a Xiaohongshu web host. */
    public static boolean isXiaohongshuWebUrl(Uri uri) {
        return uri != null && isXiaohongshuHost(uri.getHost());
    }

    /**
     * Extracts the open_url fallback carried by an app link, restricted to the
     * Xiaohongshu site so arbitrary external schemes or hosts are never followed.
     */
    public static String resolve(Uri uri) {
        if (!isAppLink(uri)) {
            return null;
        }
        String openUrl = uri.getQueryParameter("open_url");
        if (openUrl == null || openUrl.trim().isEmpty()) {
            return null;
        }
        openUrl = openUrl.trim();

        Uri target = Uri.parse(openUrl);
        String scheme = target.getScheme();
        if (scheme == null) {
            if (target.getAuthority() != null) {
                target = Uri.parse("https:" + openUrl);
            } else {
                String path = openUrl.startsWith("/") ? openUrl : "/" + openUrl;
                target = Uri.parse(WEB_ORIGIN + path);
            }
        } else if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
            if (!isXiaohongshuHost(target.getHost())) {
                return null;
            }
            if ("http".equalsIgnoreCase(scheme)) {
                target = target.buildUpon().scheme("https").build();
            }
        } else {
            return null;
        }

        if (target.getUserInfo() != null || !isXiaohongshuHost(target.getHost())) {
            return null;
        }
        return target.toString();
    }

    private static boolean isXiaohongshuHost(String host) {
        if (host == null) {
            return false;
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        return WEB_DOMAIN.equals(normalizedHost)
                || normalizedHost.endsWith("." + WEB_DOMAIN);
    }
}
