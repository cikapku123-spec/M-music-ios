# M-Music media server

Self-hosted media store for chat photos, videos and voice notes. The server
runs on the laptop (24/7, media on the big HDD), the Android app uploads with
its Firebase ID token, and files are served back over unguessable capability
URLs. Cloudinary stays as a fallback in the app when the server is unreachable.

## What it does

| Endpoint | Auth | Description |
| --- | --- | --- |
| `POST /upload` | Firebase ID token (`Authorization: Bearer <idToken>`) | Multipart `file` (+ optional `duration` ms). Stores on disk, returns `{ id, url, mime, size, duration? }`. Max size 100 MB by default. |
| `GET /m/:id` | none (the random id is the capability) | Serves the file with its content-type, `Range` support (video/audio seeking), `Cache-Control: immutable` for 1 year. |
| `GET /health` | none | `{ ok, service, version, uptimeSec, baseUrl }`. |

Everything else returns 404 (no directory listing).

## Start it

```powershell
cd media-server
.\start.ps1              # server + Cloudflare quick tunnel
.\start.ps1 -NoTunnel    # LAN only
```

If PowerShell blocks scripts:
`powershell -ExecutionPolicy Bypass -File .\start.ps1`

`start.ps1` installs npm dependencies, downloads `cloudflared.exe` into
`media-server\tools\` when missing (no admin rights needed), then runs
`node server.js`. Ctrl+C stops both the server and the tunnel.

To keep it running 24/7, register it as a Scheduled Task ("At startup", run
`powershell -ExecutionPolicy Bypass -File C:\path\to\media-server\start.ps1`)
or use a process manager such as `pm2`.

## Configuration

Environment variables (or `media-server\config.json`, see
`config.example.json`):

| Variable | Default | Meaning |
| --- | --- | --- |
| `PORT` | `8787` | HTTP port. |
| `MEDIA_ROOT` | `D:\mmusic-media` if `D:` exists, else `media-server\media` | Where uploads are stored (`objects/` + `meta/`). Point this at the 15 TB HDD. |
| `MAX_UPLOAD_MB` | `100` | Max size of one upload. |
| `PUBLIC_BASE_URL` | (empty) | Fixed public URL (named tunnel / reverse proxy). When empty a quick tunnel is started. |
| `TUNNEL_DISABLED` | `0` | `1` = never start a tunnel (LAN only). |
| `FIREBASE_PROJECT_ID` | `m-outh` | Must match the app's Firebase project (token issuer/audience). |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | (empty) | Service account JSON (inline) or path, used to publish the base URL to Firestore. `GOOGLE_APPLICATION_CREDENTIALS` and `service-account.json` also work. |
| `FIRESTORE_CONFIG_PATH` | `appConfig/mediaServer` | Firestore document the app reads. |
| `QUOTA_MB_PER_USER` | `0` (unlimited) | Optional per-user storage quota. |

### Publishing the tunnel URL

On startup the server publishes to Firestore:

```
appConfig/mediaServer
  baseUrl:   "https://random-words.trycloudflare.com"
  updatedAt: <timestamp>
  online:    true
  mode:      "tunnel" | "fixed"
  version:   "1.0.0"
```

Every restart produces a new quick-tunnel URL, so the doc is rewritten each
time (and refreshed every 5 minutes as a heartbeat; `online: false` on a clean
shutdown). The app reads this doc, caches the URL for 10 minutes, and re-reads
it when an upload fails.

Without a service account the server still runs, but only logs a warning and
does not publish; set `PUBLIC_BASE_URL` or provide credentials for the app to
discover it.

Suggested Firestore rules for the config doc (server writes bypass rules):

```
match /appConfig/mediaServer {
  allow read: if true;      // public config: the URL is not a secret
  allow write: if false;    // only the server (admin credentials) writes
}
```

The media itself never touches Firestore: only the small URL string does.

## Security model

- **Uploads require a verified Firebase ID token.** RS256 signature checked
  against Google's JWKS (`securetoken@system.gserviceaccount.com`), plus
  issuer, audience, `exp`, `iat` and `sub`. No unverified token is accepted.
- **Unguessable ids:** 24 random bytes → 48 hex chars (`crypto.randomBytes`).
  The URL is the capability, so it can be shared but not enumerated.
- **Path traversal protection:** ids must match `^[a-f0-9]{32,64}$` and every
  resolved path is checked to stay inside the media root.
- **No directory listing**, metadata is never served, and unknown ids return
  the same 404.
- Files are stored under their random id with no client-controlled extension.
- Optional per-user quota; uploads are size-limited while streaming to disk.
- The tunnel URL is public knowledge; keep Firestore rules closed for writes.

## Dependencies

`busboy` is the only npm dependency. JWT verification and the Firestore REST
write use Node's built-in `crypto` and `fetch` (no firebase-admin needed).

## Tests

```powershell
cd media-server
node test-media-server.js
```

The test generates its own RSA key, serves a local JWKS, signs valid/forged/
expired Firebase-style tokens, and checks upload, download, Range, 401, 413,
404/traversal and cache headers end to end (22 checks, no real credentials
needed).
