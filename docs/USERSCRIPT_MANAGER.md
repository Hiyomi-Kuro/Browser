# Userscript Manager Architecture

This document describes the userscript lifecycle manager added to Browser
(`com.kaori.browser`). The existing Java stack, package name, app version and
AndroidX WebKit dependency are unchanged; no new Gradle dependency was added.

## Components

| Responsibility | Class |
| --- | --- |
| Data model | `database.UserScript`, `database.UserScriptResource` |
| Persistence / migration | `database.UserScriptsHelper` (schema v2), `userscript.UserScriptRepository` |
| Metadata parser | `userscript.UserScriptParser` |
| URL matching | `userscript.UserScriptMatcher` |
| Version comparison | `userscript.UserScriptVersion` |
| Permissions | `userscript.UserScriptPermissionManager` |
| Script packaging / JS generator | `userscript.UserScriptCodeBuilder` |
| Injection engine | `userscript.UserScriptEngine` |
| Native GM bridge | `userscript.UserScriptGrantBridge` |
| Install / import / export | `userscript.UserScriptInstaller` |
| Dependency cache | `userscript.UserScriptDependencyManager`, `userscript.UserScriptHttp` |
| Update manager | `userscript.UserScriptUpdateManager` |
| Logs | `userscript.UserScriptLogManager` |
| Backup interface | `userscript.UserScriptBackupManager` |
| UI | `activity.Manage_UserScripts`, `activity.UserScriptDetailActivity`, `activity.UserScriptLogsActivity`, `view.UserScriptAdapter` |

## Storage and migration

`scripts.db` is upgraded from schema v1 to v2 in `UserScriptsHelper.onUpgrade`.
All legacy columns (`id`, `script`, `type`, `rank`, `active`) are preserved; new
columns are added with `ALTER TABLE ... ADD COLUMN` after checking
`PRAGMA table_info`. New tables:

- `Dependencies(url PRIMARY KEY, content, content_type, size, fetched_at, etag, last_modified)`
- `ScriptLogs(id, script_id, script_name, level, event, message, stack, url, time)` (pruned to 500 rows)

Legacy scripts keep their previously declared grants as approved grants on
first read so old behaviour is preserved. Per-script GM storage remains in the
legacy `userscript_values` SharedPreferences file with key
`script_<id>\u001f<key>`; deleting a script removes its prefixed keys.

## Userscript metadata

Supported directives: `@name`, `@namespace`, `@version`, `@description`,
`@author`, `@icon`, `@match`, `@include`, `@exclude`, `@run-at` (`document-start`,
`document-body`, `document-end`, `document-idle`), `@noframes`, `@grant`,
`@require`, `@resource`, `@updateURL`, `@downloadURL`. Unknown directives,
invalid URLs, invalid match patterns, unknown grants and invalid `@run-at`
values produce explicit parser warnings shown at install preview and in script
details.

## GM API compatibility

Implemented and permission-gated:

- `GM_getValue` / `GM_setValue` / `GM_deleteValue` / `GM_listValues` and `GM.*` Promise variants
- `GM_addStyle` / `GM.addStyle`
- `GM_setClipboard` / `GM.setClipboard`
- `GM_openInTab` / `GM.openInTab`
- `GM_registerMenuCommand` / `GM_unregisterMenuCommand` and `GM.*` variants (shown in the browser overflow menu → Userscript menu commands)
- `GM_xmlhttpRequest` / `GM.xmlHttpRequest` (high risk; HTTP(S) only, bounded size/time, abort supported; `responseType: json` parsed)
- `GM_notification` / `GM.notification`
- `GM_log` / `GM.log`, `GM_info` / `GM.info`
- `GM_getResourceText`, `GM_getResourceURL`, `GM.getResourceUrl`
- `unsafeWindow` (high risk; documented warning)
- `none`

Declared but unapproved grants are not emitted into the wrapper and native
bridge calls verify the declared+approved capability, script enabled state,
current URL match and random per-WebView token. Unknown grants stay declared
for display/warnings but are never exposed. No unimplemented API is offered.

## Injection timing and security

- `document-start`: AndroidX WebKit `WebViewCompat.addDocumentStartJavaScript`
  when `WebViewFeature.DOCUMENT_START_SCRIPT` is supported (runtime checked).
  Registration happens before `loadUrl`; origin rules are derived from `@match`
  (with `@include` using `*` plus a JS matcher guard) and removed on view
  destruction or script changes.
- `document-body` / `document-end` / `document-idle`: scheduled inside the
  registered document-start script using body observation / `DOMContentLoaded`
  / `load` + `requestIdleCallback`.
- If document-start injection is unavailable, the engine logs and shows a
  fallback notice, then injects via `evaluateJavascript` at page start/finish.
- Duplicate injection per document is guarded by a per-window marker; disabled
  or removed scripts are revalidated by the bridge and registrations are
  refreshed when the repository changes.
- Android WebView does not provide a Firefox-style isolated userscript world.
  Scripts execute in the page JS context inside a closure; the closure is not a
  security sandbox. Isolation is capability-based: random per-WebView tokens,
  main-world native bridge with no generic shell/file/reflection methods,
  explicit permission checks, URL re-validation, and `GM_xmlhttpRequest`
  restrictions. The native bridge is captured at document start before page
  scripts can replace the global property.

## Dependencies, updates and logs

- `@require` / `@resource` are downloaded at install/update time (after user
  confirmation), size/time bounded, HTML-rejected, cached in SQLite and never
  fetched at page injection time. Missing cached `@require` skips injection with
  a logged error. Unused cached dependencies are cleaned on delete/update.
- Updates use `@updateURL` or `@downloadURL`, compare versions with
  `UserScriptVersion`, send `If-None-Match` / `If-Modified-Since`, handle 304,
  meta-only update files, show version and permission diffs, back up the
  previous source, preserve id/rank/active/state/GM data, and keep the current
  script when dependency download or update fails. Auto-update is off by
  default per script, opt-in, throttled to 24h and only auto-applies updates
  that request no new permissions.
- Logs record match summaries, start/success/error with stacks, GM failures,
  dependency failures, permission denials and update failures. Secrets
  (`password`, `token`, `cookie`, `authorization`, API keys, session ids) are
  redacted, rows are capped at 500 and long fields truncated.

## Testing

Local unit tests cover parser, matcher, version comparison, permission gating,
JS wrapper generation, installer URL conversion/source validation, meta-only
updates, log redaction, proposed update preservation, and a loopback HTTP server
covering URL install, redirects, HTML rejection, HTTP errors, ETag/304 and size
limits.

Real Android WebView lifecycle/injection, runtime notification/XHR behavior,
and SQLite migration on a device require a device/emulator run and are not
verified by JVM unit tests.
