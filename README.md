# Dideo

<p align="center"><img src="frontend/public/brand/logo-full.png" width="280" alt="Dideo" /></p>

<p align="center"><a href="https://github.com/Kucchi0001/Dideo/releases/latest"><img src="https://img.shields.io/github/v/release/Kucchi0001/Dideo?style=flat&labelColor=3D444D&color=007EC6" alt="Release"></a> <a href="https://github.com/Kucchi0001/Dideo/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/Kucchi0001/Dideo/ci.yml?style=flat&labelColor=3D444D&color=44CC11" alt="CI"></a> <a href="https://github.com/Kucchi0001/Dideo/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/Kucchi0001/Dideo/android.yml?style=flat&labelColor=3D444D&color=44CC11&logo=android&logoColor=white" alt="Android"></a> <a href="LICENSE"><img src="https://img.shields.io/github/license/Kucchi0001/Dideo?style=flat&labelColor=3D444D&color=9F9F9F" alt="License"></a> <a href="https://github.com/Kucchi0001/Dideo/releases"><img src="https://img.shields.io/github/downloads/Kucchi0001/Dideo/total?style=flat&labelColor=3D444D&color=007EC6" alt="Downloads"></a></p>

<p align="center"><sub>Docker · Android 12+ · single-user self-hosted · 190 MB / linux-amd64</sub></p>

<p align="center"><a href="README.zh-CN.md">简体中文</a> · <b>English</b></p>

A self-hosted video library with an immersive, TikTok-style random feed.
Single user, single machine, single container.

- Design docs and decisions: [docs/](docs/README.md) — 8 documents + ADR-001 through ADR-010
- **Status: M1–M6 all shipped and usable.**

```
Browser ──► FastAPI (single process) ──► SQLite (WAL)
               │                          └─ /data/db/pvs.sqlite3
               ├─ /media/{id}      video stream (HTTP Range / 206)
               ├─ /covers/{key}    WebP covers (immutable cache)
               └─ /api/*           videos, random feed, scan, settings, system
                                   │
                        ffmpeg / ffprobe subprocesses (capped at 1–2 concurrent)
```

---

## Clients

- **Web** — open the deployed service in a browser, nothing to install
- **Android** — native client for phones and tablets, see [android/README.md](android/README.md)

## Quick start (Docker)

**Using the prebuilt image (recommended)**

```bash
cp .env.example .env
# Edit .env: point VIDEO_DIR at your video folder; set PVS_APP_PASSWORD if exposed to the internet
docker compose up -d
```

The image is published to two registries with identical content:

| Registry | Address | Notes |
|---|---|---|
| GHCR | `ghcr.io/kucchi0001/dideo:0.1.4` | Default; `docker-compose.yml` uses this |
| Docker Hub | `kucchi0001/dideo:0.1.4` | Searchable on Docker Hub |

```bash
docker pull ghcr.io/kucchi0001/dideo:0.1.4      # or
docker pull kucchi0001/dideo:0.1.4
```

`docker-compose.yml` pulls from GHCR by default. To use Docker Hub instead, set
`DIDEO_IMAGE=kucchi0001/dideo:0.1.4`. To build from source, run
`DIDEO_IMAGE=dideo:0.1.4 docker compose build` and then `up`.

Open **http://localhost:2400** — 24 for 24 fps, easy to remember and unlikely to
collide with the usual 8080/3000 crowd. To change it, edit `PVS_PORT` in `.env`
and run `docker compose up -d` again.

### Minimal compose file (copy-paste)

No need to import a tar first. Paste this into 1Panel / Synology / Portainer
when creating a new stack:

```yaml
services:
  dideo:
    image: ghcr.io/kucchi0001/dideo:0.1.4
    container_name: dideo
    init: true
    restart: unless-stopped
    ports:
      - "2400:8000"
    environment:
      PVS_VIDEO_ROOTS: /videos
      PVS_APP_PASSWORD: ""
      PVS_MEDIA_WORKERS: "1"
      TZ: Asia/Shanghai
    volumes:
      - /path/to/your/videos:/videos:ro
      - /path/to/dideo-data:/data
```

Three things to change:

| Field | Change to |
|---|---|
| `PVS_APP_PASSWORD` | Your access password. **Empty means anyone can access** — only acceptable on a trusted LAN |
| `/path/to/your/videos` | Host path to your videos (**keep `:ro`**; read-only mounting prevents accidental deletion) |
| `/path/to/dideo-data` | Host path for the database and covers |

In `ports`, the left side is the host port and `8000` is the container port.
Don't swap them.

### Building from source

```bash
git clone https://github.com/Kucchi0001/Dideo.git
cd Dideo
cp .env.example .env
docker compose build
docker compose up -d
```

The first start scans automatically: **phase A only builds the index (seconds to
minutes) and the library is usable as soon as it finishes**; phase B generates
metadata and covers in the background with ffprobe + ffmpeg, prioritizing cards
that are visible while you scroll.

Common commands:

```bash
docker compose logs -f          # tail logs
docker compose down             # stop (data lives in the pvs-data volume and survives)
docker compose up -d --build    # rebuild and restart
```

## Local development

```bash
# Backend (terminal 1)
cd backend
pip install -r requirements.txt
PVS_VIDEO_ROOTS=../videos PVS_DATA_DIR=../data uvicorn app.main:app --port 8787

# Frontend (terminal 2)
cd frontend
pnpm install
pnpm dev                        # http://127.0.0.1:5273, proxies /api /media /covers to 8787
```

You can drop your own clips into `videos/`, or run
`pwsh -File frontend/scripts/make-samples.ps1` to generate 25 test videos
covering five aspect ratios.

---

## What's already built

### Play page: the stage owns the screen

Everything outside the navigation belongs to the stage — **no sidebars**. A
single line of information sits at the bottom: index, title,
`duration · aspect · size · format`, progress bar, controls.

16:9, 9:16, 4:3 and 1:1 are all rendered with `object-fit: contain` inside the
**same fixed container**, with the letterbox filled by a blurred version of the
current frame. Switching clips never changes the container size.

### Three-slot `<video>` pool

Rotates on `index % 3`: moving forward only reassigns `src` on the "new ahead"
slot while the current and behind slots stay untouched — the only way to switch
without a black flash. Elements are created once per lifetime and released in
three steps: `pause → removeAttribute('src') → load()`.

`playExclusive()` is the only place in the entire project that calls `video.play()`,
guaranteeing exactly one slot is playing at any moment.

### The trail model

`index` is the single source of truth. New batches are fetched only when you
reach the end of the trail, so **swiping back returns to the step you actually
walked**, not filesystem order — the common solution to both "TikTok feel" and
"don't walk backwards through directories".

The backend's `/api/stream/next` uses a dedup window with three degradation
levels (`relaxedExclude` → `relaxedRecent` → `allowRepeat`), automatically
relaxing when the pool holds fewer than 10 clips. The degraded state surfaces as
a small line of text: "small library, repeats will appear sooner".

### Six responsive tiers

| Tier | Condition | Navigation |
|---|---|---|
| T0 | < 640, portrait | Bottom tabs |
| T1 | Landscape, height < 560 | Floating icons, top-left |
| T2 | 640–1023 | Top bar |
| T3 | 1024–1439 | Icon rail (floating card, 84px wide) |
| T4 | 1440–1919 | Sidebar (floating card, 184px wide) |
| T5 | ≥ 1920 | Sidebar (floating card, 204px wide) |

`useLayoutTier` and `layout.css` share **the exact same media query strings**, so
CSS and JS can never disagree about the current tier. All 13 breakpoints are
verified against `scrollWidth === innerWidth` (no horizontal overflow).

### Two-phase scanning and a single cover artifact

- Phase A: walk and index. **Never calls ffprobe.** The library is usable in seconds.
- Phase B: priority queue (visible card ids are reported by the frontend `warmup`)
  generates metadata and covers.
- The cover is the **only artifact**: original aspect ratio, long edge 720, WebP,
  **never cropped**. All `--video-ratio` switching logic is gone.

Library cards are miniature stages: inside a 3:4 container the frame is fully
visible with `contain`, and the letterbox is filled by a blurred copy of the same
cover. **`object-fit: cover` is forbidden** (listed as rule 15 in the design system).

### Security boundaries

- Every path assembled from external strings goes through
  `services/paths.py::within_roots()`; after `realpath` it must still sit inside
  an allowlisted root.
- Video directories are mounted `:ro` in compose, physically preventing any code
  path from deleting originals.
- Deleting a physical file requires typing the exact filename.
- With no password configured anyone can access (the startup log warns about
  this); once configured, all requests are gated by a cookie and login is
  rate-limited per IP.
- Range parsing supports `bytes=-N` (required by Safari when probing for moov),
  takes only the first segment of multi-range requests, returns 416 for
  out-of-range and 200 for malformed headers.

---

## Multiple video roots

**Every** entry in `PVS_VIDEO_ROOTS` is registered as an independent scan root:

```yaml
# docker-compose.yml
volumes:
  - /srv/videos:/videos:ro
  - /mnt/archive:/archive:ro
environment:
  PVS_VIDEO_ROOTS: /videos,/archive
```

Each root is managed independently on the settings page: **enable / disable /
scan individually / remove**. "Scan all" only touches enabled roots.

**Three design constraints** (all learned the hard way):

1. **Identical paths are rejected** (409 `ROOT_OVERLAP`). Parent and child
   directories may coexist — adding a subdirectory under an allowlisted root is
   the most common use case, and forbidding it would make the feature useless.
   When the same physical file appears under two roots, the scanner dedups by
   `abs_path`; the feed never shows duplicates (the subdirectory will report 0
   videos, which is expected).
2. **Disable ≠ delete.** A disabled root stops participating in scans, but
   indexed records and covers are kept. Re-enabling restores everything.
3. **Removing a root also deletes every index record beneath it** (requires
   `confirm=true`), but **never touches the original files** — video directories
   are always mounted `:ro`.

When adding a root you can only pick paths beneath an already-mounted root: the
path must fall inside a subtree of `PVS_VIDEO_ROOTS`. `services/paths.py::within_roots()`
guards the only entry point that is allowed to write.

## File management

Hovering a card in the library reveals a remove button in the top-right corner:

- **First click** enters a confirm state (the button turns red and reads
  "Confirm?", reverting after 4 seconds)
- **Second click** performs the removal — only the database record is deleted,
  the video file stays untouched
- To delete the file too, call `DELETE /api/videos/{id}?mode=file`, which
  requires passing the exact `filename` as confirmation

## How settings actually take effect

Settings are not "stored and displayed". Every switch has a real consumer:

| Setting | Read by | How it's verified |
|---|---|---|
| `media.scanOnStart` | `backend/app/main.py` lifespan | Turn it off, restart the container, no automatic scan |
| `media.coverLongEdge` | `backend/app/services/covers.py` | `backend/tests/verify_settings.py` reads back the WebP header width |
| `media.coverQuality` | Same | Same |
| `playback.mutedByDefault` | `StreamPage` → `pool.setMuted()` | `frontend/scripts/verify-prefs.mjs` checks `<video>.muted` |
| `playback.autoplay` | `StreamPage` init | Turn it off, the page no longer starts playing on entry |
| `playback.volume` | `StreamPage` → `pool.setVolume()` | — |
| `playback.preloadCount` | `VideoStage`'s `preload` attribute | Set to 0 and only the current clip has a src |
| `playback.advanceOnEnd` | `StreamPage`'s `handleEnded` | Turn it off and playback stops on the last frame |
| `playback.keyboardEnabled` | `StreamPage` keyboard effect | Turn it off and arrow keys stop working |
| `playback.wheelEnabled` | `StreamPage` wheel effect | Turn it off and the wheel stops working |
| `library.defaultSort` | `LibraryPage` initial sort | Change it, refresh the library, order changes |
| `library.cardRatio` | `LibraryPage` grid class + card `aspect-ratio` | Set to original and the grid becomes a masonry |
| `library.showFilename` | `VideoCard` | Turn it off and the card's secondary line disappears |

Two paths:

- **Frontend**: `lib/prefsStore.ts` (zustand). Loaded once at app start, shared
  by all three pages; changes propagate immediately.
- **Backend**: `services/prefs.py`. A 3-second TTL cache; `invalidate()` after
  `PUT /api/settings` makes it take effect immediately, so the next background
  worker iteration uses the new value.

Writes are allowlisted: only keys declared in `DEFAULTS` can be changed.
Read-only entries such as `media.roots` are silently dropped.

### Settings not yet consumed

These exist in `DEFAULTS` but their features aren't implemented, so the settings
page **does not expose them** (no dead switches):

- `playback.loop` (loop a single clip)
- `playback.doubleTapSeekSeconds` (double-tap to seek)
- `history.enabled` / `history.keep` (history reporting is currently always on)
- `transcode.*` (on-demand transcoding is entirely unimplemented)

## Verification record

| Item | Result |
|---|---|
| Scan of 28 real test videos | 28/28 indexed, all probed, all covers generated |
| `playable` classification | avi → `no_browser`, mkv → `no_browser`, hevc/mov → `no_browser`, h264/mp4 → `yes` |
| Range semantics | 206 / `bytes=-65536` / 416 / 200 all correct |
| Path traversal | `/covers/../../etc/passwd` → 404, invalid key → 400 |
| Three-slot playback | `readyState=4`, `currentTime` advancing, exactly one active slot |
| 13 breakpoints | All tiers correct, zero horizontal overflow |
| Settings take effect (backend) | `verify_settings.py` 4/4: write-read consistency, roots immutable, unknown keys dropped, `coverLongEdge` genuinely changes WebP width |
| Settings take effect (frontend) | `verify-prefs.mjs` 8/8: toggling `showFilename` / `cardRatio` / `mutedByDefault` both ways is confirmed by the DOM and `<video>` |
| Clickable interactions (frontend) | `verify-interactions.mjs` 9/9: anchor navigation scrolls and highlights follow, cards navigate with `?v=`, play/pause and "next" change real state |
| Multiple roots (backend) | `verify_roots.py` 12/12: multi-root registration, independent counts, disable persistence, overlap rejection, allowlist, confirm guard |
| Multiple roots + removal (frontend) | `verify-roots-ui.mjs` 10/10: root list, disable button works, overlap error visible, record disappears after two-step confirm |
| Add-root usability | `verify-add-root.mjs` 10/10: with a mount you can type and add a subdirectory; without one the field is still editable and submitting returns a clear reason |
| Click to play/pause | Covered by `verify-interactions.mjs`: tapping the stage pauses, tapping again resumes |
| Frontend production build | 390 KB / 124 KB gzipped |
| Docker image | **659 MB** (LGPL FFmpeg); inside the container: 28/28 scanned with covers, Range 206, covers 200, SPA deep links 200 |

Regression scripts:

```bash
node frontend/scripts/shoot.mjs                # 13 breakpoint screenshots + size assertions
node frontend/scripts/diag-video.mjs           # print <video> readyState / error.code
node frontend/scripts/verify-prefs.mjs         # do settings really affect behaviour (8 checks)
node frontend/scripts/verify-interactions.mjs  # do visible controls actually respond (9 checks)
node frontend/scripts/verify-roots-ui.mjs      # multiple roots and file removal (10 checks)
python backend/tests/verify_roots.py           # multi-root backend behaviour (12 checks)
python backend/tests/verify_settings.py        # settings persistence and allowlist (4 checks)
```

---

## Layout

```
personal-video-stream/
├─ docs/             design documents and ADRs
├─ frontend/         React 19 + TS + Vite + Tailwind v4
│  ├─ src/styles/    tokens / base / layout / components / overlay
│  ├─ src/lib/       api, useLayoutTier, format, backdropStore
│  ├─ src/ui/        design system components
│  └─ scripts/       shoot.mjs (breakpoint regression), diag-video.mjs, make-samples.ps1
├─ backend/
│  └─ app/
│     ├─ db/         schema.sql, connection, migrate
│     ├─ routers/    auth, videos, stream, media, scan, api_settings, system
│     ├─ services/   paths, scanner, probe, covers, randomizer, media_io, runtime
│     └─ workers/    media_queue (priority queue)
├─ Dockerfile        multi-stage, amd64 + arm64
├─ docker-compose.yml
└─ .env.example
```

## Not built yet

- On-demand transcoding (`playable === 'no_browser'` is flagged but not converted)
- Manual upload
- A UI for editing video titles (the API already has `PATCH /api/videos/{id}`)
- A history page (`GET /api/history` already exists)
- Background playback and notification controls on Android

## License

Released under **MIT**, see [LICENSE](LICENSE).

Third-party components shipped in the image and their licenses are listed in
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md) (also at
`/app/THIRD-PARTY-NOTICES.md` inside the container).

**FFmpeg** deserves a special note: the image uses an **LGPL v3** build (no
`--enable-gpl`), used only for cover extraction and metadata probing. It is
distributed as a standalone executable invoked via subprocess, never linked
against this project's code, so you are free to swap in any build of your own.
