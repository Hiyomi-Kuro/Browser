# Embedded downloader

## What it does

HTTP/HTTPS downloads started from a page or from **Save as** are handled by the
in-app downloader instead of being delegated to the system download UI.

- **Segmented transfer** — a one-byte `Range` probe detects server support, then
  large files are split into up to six contiguous ranges transferred in parallel.
- **Fallback** — servers that ignore `Range` or omit a total size use one stream.
- **Resume** — every segment position is persisted; pause, app restart, or a
  recoverable network error continues from the last written byte.
- **Queue** — at most two downloads run at once; the rest stay queued.
- **Foreground service** — transfers continue while the browser is backgrounded,
  with progress and speed in the notification shade.
- **Download list** — pause/resume, cancel, open, share, delete, clear completed.

## Design references

The interaction model follows the download surfaces of Chromium and Firefox
(progress notification, pause/resume, open/share, retry). The segmented transfer
approach follows widely used open-source downloaders such as Aria2 and ADM.
No third-party downloader source is copied into this project.

## Storage

Finished files are published to:

`Download/Browser/`

through `MediaStore.Downloads` with `IS_PENDING=1` while writing. Partial data is
kept in the app-specific external directory under `.pending/` and is never
visible as a finished download.

## Security notes

- Cookies are passed as request headers only; they are not persisted in
  `tasks.json`.
- Resuming refreshes the cookie from `CookieManager`.
- Only HTTP/HTTPS URLs enter the segmented engine. `blob:` and `data:` URLs keep
  their existing dedicated paths.
- `javascript:`, `file:` and `content:` URLs are never fetched by the engine.

## Known limits

- Servers that do not support byte ranges cannot be resumed or parallelised.
- Android 15 limits `dataSync` foreground services to roughly six hours per
  session; very large transfers may need to be resumed.
- The engine does not bypass logins, paywalls, CAPTCHAs, or DRM.
- `data:` and `blob:` downloads do not use the segmented engine.
