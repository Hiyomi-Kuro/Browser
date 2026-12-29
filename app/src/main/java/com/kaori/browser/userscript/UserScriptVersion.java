package com.kaori.browser.userscript;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/** Lightweight, dependency-free userscript version comparison. */
public final class UserScriptVersion {
    private UserScriptVersion() {
    }

    public static int compare(String left, String right) {
        String a = normalize(left);
        String b = normalize(right);
        if (a.equals(b)) {
            return 0;
        }

        String[] aParts = split(a);
        String[] bParts = split(b);
        String aMain = aParts[0];
        String bMain = bParts[0];
        String aPre = aParts.length > 1 ? aParts[1] : "";
        String bPre = bParts.length > 1 ? bParts[1] : "";

        int main = compareNumericParts(aMain, bMain);
        if (main != 0) {
            return main;
        }

        if (aPre.isEmpty() && bPre.isEmpty()) {
            return 0;
        }
        // A release version is newer than a pre-release of the same main version.
        if (aPre.isEmpty()) {
            return 1;
        }
        if (bPre.isEmpty()) {
            return -1;
        }
        return comparePreRelease(aPre, bPre);
    }

    public static boolean isNewer(String candidate, String current) {
        return compare(candidate, current) > 0;
    }

    private static String normalize(String version) {
        if (version == null) {
            return "";
        }
        String value = version.trim();
        if (value.startsWith("v") || value.startsWith("V")) {
            value = value.substring(1);
        }
        return value;
    }

    private static String[] split(String version) {
        String main = version;
        String pre = "";
        int plus = version.indexOf('+');
        if (plus >= 0) {
            main = version.substring(0, plus);
        }
        int dash = main.indexOf('-');
        if (dash >= 0) {
            pre = main.substring(dash + 1);
            main = main.substring(0, dash);
        }
        return new String[]{main, pre};
    }

    private static int compareNumericParts(String left, String right) {
        String[] a = left.isEmpty() ? new String[0] : left.split("\\.");
        String[] b = right.isEmpty() ? new String[0] : right.split("\\.");
        int count = Math.max(a.length, b.length);
        for (int i = 0; i < count; i++) {
            String partA = i < a.length ? a[i] : "0";
            String partB = i < b.length ? b[i] : "0";
            int cmp = compareSegment(partA, partB);
            if (cmp != 0) {
                return cmp;
            }
        }
        return 0;
    }

    private static int comparePreRelease(String left, String right) {
        String[] a = left.split("[.]");
        String[] b = right.split("[.]");
        int count = Math.max(a.length, b.length);
        for (int i = 0; i < count; i++) {
            if (i >= a.length) {
                return -1;
            }
            if (i >= b.length) {
                return 1;
            }
            int cmp = compareSegment(a[i], b[i]);
            if (cmp != 0) {
                return cmp;
            }
        }
        return 0;
    }

    private static int compareSegment(String left, String right) {
        boolean aNumeric = isNumeric(left);
        boolean bNumeric = isNumeric(right);
        if (aNumeric && bNumeric) {
            try {
                return new BigInteger(left).compareTo(new BigInteger(right));
            } catch (NumberFormatException ignored) {
                // Fall through to length/string comparison for extremely long values.
            }
        }
        if (aNumeric) {
            return -1;
        }
        if (bNumeric) {
            return 1;
        }
        return left.compareToIgnoreCase(right);
    }

    private static boolean isNumeric(String value) {
        if (value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public static List<String> tokenize(String version) {
        List<String> result = new ArrayList<>();
        String normalized = normalize(version);
        if (normalized.isEmpty()) {
            return result;
        }
        for (String part : normalized.split("[.\\-+]")) {
            if (!part.isEmpty()) {
                result.add(part);
            }
        }
        return result;
    }
}
