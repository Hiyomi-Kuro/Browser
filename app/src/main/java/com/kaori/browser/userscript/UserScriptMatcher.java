package com.kaori.browser.userscript;

import com.kaori.browser.database.UserScript;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** URL matching for @match, @include, @exclude and per-site script disabling. */
public final class UserScriptMatcher {
    private UserScriptMatcher() {
    }

    public static boolean matches(UserScript script, String url) {
        if (script == null || url == null || url.isEmpty()) {
            return false;
        }
        if (script.isTempDisabled()) {
            return false;
        }
        if (isHostDisabled(script, url)) {
            return false;
        }

        for (String pattern : script.getExcludePatterns()) {
            if (matchesIncludePattern(url, pattern)) {
                return false;
            }
        }

        return matchesAnyMatch(url, script.getMatchPatterns())
                || matchesAnyInclude(url, script.getIncludePatterns());
    }

    public static boolean isHostDisabled(UserScript script, String url) {
        if (script == null || script.getDisabledHosts().isEmpty()) {
            return false;
        }
        String host = hostOf(url);
        if (host.isEmpty()) {
            return false;
        }
        for (String entry : script.getDisabledHosts()) {
            if (entry == null) {
                continue;
            }
            String rule = entry.trim().toLowerCase(Locale.ROOT);
            if (rule.isEmpty()) {
                continue;
            }
            if (rule.startsWith("*.")) {
                rule = rule.substring(2);
            } else if (rule.startsWith(".")) {
                rule = rule.substring(1);
            }
            if (host.equals(rule) || host.endsWith("." + rule)) {
                return true;
            }
        }
        return false;
    }

    public static String hostOf(String url) {
        if (url == null) {
            return "";
        }
        try {
            int scheme = url.indexOf("://");
            if (scheme < 0) {
                return "";
            }
            String rest = url.substring(scheme + 3);
            int slash = rest.indexOf('/');
            String authority = slash >= 0 ? rest.substring(0, slash) : rest;
            int at = authority.lastIndexOf('@');
            if (at >= 0) {
                authority = authority.substring(at + 1);
            }
            if (authority.startsWith("[")) {
                int end = authority.indexOf(']');
                if (end >= 0) {
                    authority = authority.substring(0, end + 1);
                }
            } else {
                int colon = authority.indexOf(':');
                if (colon >= 0) {
                    authority = authority.substring(0, colon);
                }
            }
            return authority.toLowerCase(Locale.ROOT);
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private static boolean matchesAnyMatch(String url, List<String> patterns) {
        for (String pattern : patterns) {
            if (matchesMatchPattern(url, pattern)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesAnyInclude(String url, List<String> patterns) {
        for (String pattern : patterns) {
            if (matchesIncludePattern(url, pattern)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isValidMatchPattern(String rawPattern) {
        return matchPatternToRegex(rawPattern) != null;
    }

    public static boolean isValidIncludePattern(String rawPattern) {
        if (rawPattern == null || rawPattern.trim().isEmpty()) {
            return false;
        }
        String pattern = rawPattern.trim();
        if ("*".equals(pattern)) {
            return true;
        }
        RegexSpec spec = parseRegexLiteral(pattern);
        if (spec != null) {
            try {
                Pattern.compile(spec.source, spec.flags);
                return true;
            } catch (PatternSyntaxException ignored) {
                return false;
            }
        }
        return true;
    }

    public static boolean matchesMatchPattern(String url, String rawPattern) {
        String regex = matchPatternToRegex(rawPattern);
        return regex != null && matchesRegex(url, regex, true);
    }

    public static boolean matchesIncludePattern(String url, String rawPattern) {
        if (rawPattern == null) {
            return false;
        }
        String pattern = rawPattern.trim();
        if (pattern.isEmpty()) {
            return false;
        }
        if ("*".equals(pattern)) {
            return true;
        }
        RegexSpec literal = parseRegexLiteral(pattern);
        if (literal != null) {
            return matchesRegex(url, literal.source, literal.flags, false);
        }
        return matchesRegex(url, "^" + globToRegexBody(pattern) + "$", 0, true);
    }

    private static String matchPatternToRegex(String rawPattern) {
        if (rawPattern == null) {
            return null;
        }
        String pattern = rawPattern.trim();
        if (pattern.isEmpty()) {
            return null;
        }
        if ("<all_urls>".equals(pattern)) {
            return "^(?:https?|file|ftp|wss?)://.*$";
        }
        RegexSpec literal = parseRegexLiteral(pattern);
        if (literal != null) {
            try {
                Pattern.compile(literal.source, literal.flags);
                return literal.source;
            } catch (PatternSyntaxException ignored) {
                return null;
            }
        }

        int schemeEnd = pattern.indexOf("://");
        if (schemeEnd <= 0) {
            return null;
        }
        String scheme = pattern.substring(0, schemeEnd).toLowerCase(Locale.ROOT);
        String remainder = pattern.substring(schemeEnd + 3);
        int pathStart = remainder.indexOf('/');
        String host = pathStart >= 0 ? remainder.substring(0, pathStart) : remainder;
        String path = pathStart >= 0 ? remainder.substring(pathStart) : "/*";
        if (host.isEmpty() && !"file".equals(scheme)) {
            return null;
        }
        if (!"*".equals(scheme) && !scheme.matches("[a-z][a-z0-9+.-]*")) {
            return null;
        }

        StringBuilder regex = new StringBuilder("^");
        if ("*".equals(scheme)) {
            regex.append("(?:http|https)");
        } else {
            regex.append(escapeRegex(scheme));
        }
        regex.append("://");

        String hostPortRegex;
        if ("*".equals(host)) {
            hostPortRegex = "[^/]+";
        } else if (host.startsWith("*.")) {
            String baseHost = host.substring(2).toLowerCase(Locale.ROOT);
            if (baseHost.isEmpty() || baseHost.contains("*")) {
                return null;
            }
            hostPortRegex = "(?:[^/]+\\.)?" + escapeRegex(baseHost) + "(?::\\d+)?";
        } else if (host.indexOf('*') >= 0) {
            hostPortRegex = globToHostRegexBody(host.toLowerCase(Locale.ROOT));
        } else {
            hostPortRegex = escapeRegex(host.toLowerCase(Locale.ROOT));
            if (!host.contains(":")) {
                hostPortRegex += "(?::\\d+)?";
            }
        }
        regex.append(hostPortRegex);
        regex.append(globToRegexBody(path)).append('$');
        return regex.toString();
    }

    private static String globToHostRegexBody(String glob) {
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') {
                regex.append("[^/]*");
            } else {
                regex.append(escapeRegexChar(c));
            }
        }
        return regex.toString();
    }

    private static String globToRegexBody(String glob) {
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') {
                regex.append(".*");
            } else {
                regex.append(escapeRegexChar(c));
            }
        }
        return regex.toString();
    }

    private static String escapeRegex(String value) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            out.append(escapeRegexChar(value.charAt(i)));
        }
        return out.toString();
    }

    private static String escapeRegexChar(char c) {
        if ("\\.^$+{}()|[]?*".indexOf(c) >= 0) {
            return "\\" + c;
        }
        return String.valueOf(c);
    }

    private static final class RegexSpec {
        final String source;
        final String sourceWithFlags; // unused helper marker
        final int flags;

        RegexSpec(String source, int flags) {
            this.source = source;
            this.sourceWithFlags = source;
            this.flags = flags;
        }
    }

    private static RegexSpec parseRegexLiteral(String pattern) {
        if (pattern == null || pattern.length() < 2 || pattern.charAt(0) != '/') {
            return null;
        }
        int end = pattern.lastIndexOf('/');
        if (end <= 0) {
            return null;
        }
        String flagsText = pattern.substring(end + 1);
        int flags = 0;
        for (int i = 0; i < flagsText.length(); i++) {
            char c = flagsText.charAt(i);
            if (c == 'i') {
                flags |= Pattern.CASE_INSENSITIVE;
            } else if (c == 'm') {
                flags |= Pattern.MULTILINE;
            } else if (c == 's') {
                flags |= Pattern.DOTALL;
            } else {
                return null;
            }
        }
        return new RegexSpec(pattern.substring(1, end), flags);
    }

    private static boolean matchesRegex(String url, String regex, boolean wholeString) {
        return matchesRegex(url, regex, 0, wholeString);
    }

    private static boolean matchesRegex(String url, String regex, int flags, boolean wholeString) {
        try {
            Pattern compiled = Pattern.compile(regex, flags);
            Matcher matcher = compiled.matcher(url);
            return wholeString ? matcher.matches() : matcher.find();
        } catch (PatternSyntaxException ignored) {
            return false;
        }
    }

    /**
     * Builds a self-contained JS predicate for document-start injection, where
     * Android WebView must decide matching in the page before native callbacks
     * can run. It mirrors the Java matcher (including @exclude, disabled hosts
     * and @noframes is handled separately by the executor).
     */
    public static String jsMatcherExpression(UserScript script) {
        List<String[]> match = new ArrayList<>();
        List<String[]> include = new ArrayList<>();
        List<String[]> exclude = new ArrayList<>();

        for (String pattern : script.getMatchPatterns()) {
            String regex = matchPatternToRegex(pattern);
            if (regex != null) {
                match.add(new String[]{regex, ""});
            }
        }
        for (String pattern : script.getIncludePatterns()) {
            RegexSpec literal = parseRegexLiteral(pattern.trim());
            if (literal != null) {
                include.add(new String[]{literal.source, jsFlags(literal.flags)});
            } else if (!pattern.trim().isEmpty() && !"*".equals(pattern.trim())) {
                include.add(new String[]{"^" + globToRegexBody(pattern.trim()) + "$", ""});
            } else if ("*".equals(pattern.trim())) {
                include.add(new String[]{".*", ""});
            }
        }
        for (String pattern : script.getExcludePatterns()) {
            RegexSpec literal = parseRegexLiteral(pattern.trim());
            if (literal != null) {
                exclude.add(new String[]{literal.source, jsFlags(literal.flags)});
            } else if (!pattern.trim().isEmpty() && !"*".equals(pattern.trim())) {
                exclude.add(new String[]{"^" + globToRegexBody(pattern.trim()) + "$", ""});
            } else if ("*".equals(pattern.trim())) {
                exclude.add(new String[]{".*", ""});
            }
        }

        String disabledHosts = stringArray(script.getDisabledHosts());

        StringBuilder js = new StringBuilder();
        js.append("(function(url){")
                .append("var match=").append(regexArray(match)).append(";")
                .append("var include=").append(regexArray(include)).append(";")
                .append("var exclude=").append(regexArray(exclude)).append(";")
                .append("var disabled=").append(disabledHosts).append(";")
                .append("var host='';try{host=new URL(url).hostname.toLowerCase();}catch(e){}")
                .append("for(var d=0;d<disabled.length;d++){var rule=String(disabled[d]||'').trim().toLowerCase();")
                .append("if(rule.indexOf('*.')===0)rule=rule.substring(2);else if(rule.charAt(0)==='.')rule=rule.substring(1);")
                .append("if(rule&&(host===rule||host.slice(-(rule.length+1))==='.'+rule))return false;}")
                .append("function test(list){for(var i=0;i<list.length;i++){try{if(new RegExp(list[i][0],list[i][1]).test(url))return true;}catch(e){}}return false;}")
                .append("if(test(exclude))return false;")
                .append("return test(match)||test(include);")
                .append("})");
        return js.toString();
    }

    private static String jsFlags(int javaFlags) {
        StringBuilder flags = new StringBuilder();
        if ((javaFlags & Pattern.CASE_INSENSITIVE) != 0) {
            flags.append('i');
        }
        if ((javaFlags & Pattern.MULTILINE) != 0) {
            flags.append('m');
        }
        if ((javaFlags & Pattern.DOTALL) != 0) {
            flags.append('s');
        }
        return flags.toString();
    }

    private static String regexArray(List<String[]> specs) {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < specs.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            String[] spec = specs.get(i);
            out.append('[').append(JSONObject.quote(spec[0])).append(',')
                    .append(JSONObject.quote(spec[1])).append(']');
        }
        out.append(']');
        return out.toString();
    }

    private static String stringArray(List<String> values) {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(JSONObject.quote(values.get(i)));
        }
        out.append(']');
        return out.toString();
    }
}
