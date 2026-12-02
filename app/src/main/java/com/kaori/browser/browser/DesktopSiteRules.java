package com.kaori.browser.browser;

import android.content.SharedPreferences;

import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** Matches hosts configured to request the desktop website layout. */
public final class DesktopSiteRules {
    public static final String PREFERENCE_KEY = "sp_desktop_sites";
    private static final String DEFAULT_SITE = "xiaohongshu.com";

    private DesktopSiteRules() {
    }

    public static Set<String> getConfiguredSites(SharedPreferences preferences) {
        Set<String> configuredSites;
        try {
            configuredSites = preferences.getStringSet(PREFERENCE_KEY, null);
        } catch (ClassCastException ignored) {
            configuredSites = null;
        }
        if (configuredSites == null) {
            configuredSites = Collections.singleton(DEFAULT_SITE);
        }
        return normalizeSites(configuredSites);
    }

    public static void saveConfiguredSites(SharedPreferences preferences, Iterable<String> sites) {
        preferences.edit()
                .putStringSet(PREFERENCE_KEY, normalizeSites(sites))
                .apply();
    }

    public static boolean matches(String url, Iterable<String> configuredSites) {
        String host = normalizeSite(url);
        if (host == null || configuredSites == null) {
            return false;
        }
        for (String configuredSite : configuredSites) {
            String site = normalizeSite(configuredSite);
            if (site != null && (host.equals(site) || host.endsWith("." + site))) {
                return true;
            }
        }
        return false;
    }

    /** Returns a canonical host from a domain or URL, or null when the input is invalid. */
    public static String normalizeSite(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        String candidate = value.trim();
        if (candidate.startsWith("*.")) {
            candidate = candidate.substring(2);
        }
        int schemeEnd = candidate.indexOf("://");
        if (schemeEnd >= 0 && candidate.regionMatches(true, schemeEnd + 3, "*.", 0, 2)) {
            candidate = candidate.substring(0, schemeEnd + 3)
                    + candidate.substring(schemeEnd + 5);
        }
        if (candidate.indexOf("://") < 0) {
            candidate = "https://" + candidate;
        }

        try {
            URI uri = new URI(candidate);
            if (uri.getUserInfo() != null || uri.getHost() == null) {
                return null;
            }
            String host = IDN.toASCII(uri.getHost()).toLowerCase(Locale.ROOT);
            if (host.endsWith(".")) {
                host = host.substring(0, host.length() - 1);
            }
            if (host.startsWith("www.")) {
                host = host.substring(4);
            }
            return isValidHost(host) ? host : null;
        } catch (URISyntaxException | IllegalArgumentException ignored) {
            return null;
        }
    }

    private static Set<String> normalizeSites(Iterable<String> sites) {
        TreeSet<String> sortedSites = new TreeSet<>();
        if (sites != null) {
            for (String site : sites) {
                String normalized = normalizeSite(site);
                if (normalized != null) {
                    sortedSites.add(normalized);
                }
            }
        }
        return new LinkedHashSet<>(sortedSites);
    }

    private static boolean isValidHost(String host) {
        if (host.isEmpty() || host.length() > 253) {
            return false;
        }
        String[] labels = host.split("\\.", -1);
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63
                    || !isAsciiLetterOrDigit(label.charAt(0))
                    || !isAsciiLetterOrDigit(label.charAt(label.length() - 1))) {
                return false;
            }
            for (int i = 1; i < label.length() - 1; i++) {
                char character = label.charAt(i);
                if (!isAsciiLetterOrDigit(character) && character != '-') {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isAsciiLetterOrDigit(char character) {
        return (character >= 'a' && character <= 'z')
                || (character >= '0' && character <= '9');
    }
}
