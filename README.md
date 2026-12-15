# Trax Vault

[![License: Unlicense](https://img.shields.io/badge/license-Unlicense-blue.svg)](LICENSE.md)

**Trax Vault** is a self-hosted audiophile music server, web & Android player, and library manager built for FLAC/lossless collectors.

### What it does
- **Stream & Sync:** Web studio player, native Android app (with offline downloads & bitrate control), real-time multi-device sync / Listen Together rooms, and a Subsonic/OpenSubsonic API (Symfonium, Feishin, etc.).
- **Audit & Fix:** Automatically flags low-bitrate encodes, censored tracks, missing songs, and missing/unsynced lyrics against customizable quality rules.
- **Tag & Lyrics:** Built-in MusicBrainz tagger (writes tags + cover art directly to disk) and interactive LRC Maker Studio with LRCLIB lookup.
- **Acquire & Organize:** Drag-and-drop song uploads, folder scanner, and a built-in audio-only `yt-dlp` FLAC downloader with a folder browser.
- **Stats & Multi-User:** Per-user listening statistics (time listened, streaks, fidelity breakdown, top songs/artists/albums) with admin & standard user roles.

---

## Quick Start (Docker Compose)

Container images are published to Forgejo Container Registry at `forgejo.kapyhub.cz/vibe-development/trax-vault:latest`.

```yaml
services:
  trax-vault:
    image: forgejo.kapyhub.cz/vibe-development/trax-vault:latest
    container_name: trax-vault
    restart: unless-stopped
    ports:
      - "3000:3000"
    environment:
      - NODE_ENV=production
      - PORT=3000
      - DATA_DIR=/app/data
      - MUSIC_DIR=/music
      - NODE_OPTIONS=--no-network-family-autoselection
      - ORIGIN=http://localhost:3000
      # - AUTO_SYNC_LIBRARY=false
      # - DISABLE_REGISTRATION=false
      # - COOKIE_SECURE=false
    volumes:
      - ./data:/app/data
      - /path/to/your/music:/music:rw
```

> [!IMPORTANT]
> Mount `/music` read-write (`:rw`) so Trax Vault can save `.lrc` lyrics, write audio tags, upload songs, and download FLACs.

```bash
docker compose up -d
```

Open `http://<your-server-ip>:3000` to create your admin account.

**Update:**
```bash
docker compose pull && docker compose up -d
```

---

## Environment Variables

| Variable | Default | Required | Description |
| :--- | :--- | :---: | :--- |
| `PORT` | `3000` | No | Port on which the Trax Vault HTTP server listens. |
| `DATA_DIR` | `/app/data` (Docker)<br>`./data` (Local) | No | Filesystem directory storing the SQLite database (`traxvault.db`), session keys, artist avatars, and cache files. |
| `MUSIC_DIR`<br>*(or `MUSIC_PATH`)* | `/music` (Docker)<br>`./music` (Local) | Yes | Filesystem path to your music collection. Must be mounted read-write (`:rw`) to allow writing companion `.lrc` lyrics files and updating audio tags. |
| `ORIGIN` | `http://localhost:3000` | Recommended | The public web URL or IP address of your Trax Vault instance (e.g. `http://192.168.1.50:3000` or `https://music.example.com`). Required by SvelteKit to validate CSRF tokens for web form actions. |
| `NODE_ENV` | `production` | No | Runtime environment (`production` or `development`). In production, security safeguards like secure cookies and authentication bypass protection are active. |
| `AUTO_SYNC_LIBRARY` | `false` | No | When set to `true`, Trax Vault automatically scans and imports all detected music folders in `MUSIC_DIR` into the Vault database on server startup. When `false`, discovered albums appear in `/scan` for manual, curated import. |
| `DISABLE_REGISTRATION`<br>*(or `DISABLE_ACCOUNT_CREATION`)* | `false` | No | When set to `true`, disables the public `/register` form. Only logged-in administrators can create new user accounts in the `/settings` user management panel. |
| `DISABLE_REQUESTS` | `false` | No | When set to `true`, hides and disables the `/requests` music request tab completely (overrides the in-app toggle in `/settings`). |
| `AUTH_DISABLED`<br>*(or `DISABLE_AUTH`)* | `false` | No | When set to `true`, bypasses all authentication and automatically logs in as a synthetic administrator (useful for isolated local networks). **Safety:** In `NODE_ENV=production`, this is blocked unless `ALLOW_INSECURE_AUTH_BYPASS=true` is also specified. |
| `ALLOW_INSECURE_AUTH_BYPASS` | `false` | No | Confirms and allows `AUTH_DISABLED=true` to function even when running in `production` mode. |
| `COOKIE_SECURE` | Auto (`production` / HTTPS) | No | Controls the `Secure` flag on the `vault_session` cookie (`true` or `false`). Set to `false` if accessing your server over plain HTTP on a local network while in production mode. |
| `SUBSONIC_SECRET_KEY` | Auto-generated | No | Custom secret passphrase used to derive AES-256-GCM encryption for Subsonic passwords in SQLite. If omitted, Trax Vault automatically generates and securely persists a key in `${DATA_DIR}/subsonic.key`. |
| `BODY_SIZE_LIMIT` | `Infinity` | No | Maximum allowed HTTP request body size for uploads (audio files and album covers). Default is set to `Infinity` by Trax Vault postbuild. |
| `NODE_OPTIONS` | None | No | Node.js CLI runtime flags (e.g. `--no-network-family-autoselection` to prevent dual-stack IPv6 DNS delays inside Docker containers). |

---

## Mobile & Subsonic Clients

- **Native Android App:** Signed APKs are published under Forgejo Releases (`android/`). Supports streaming, offline downloads with Wi-Fi/cellular bitrate rules, offline mode, live device sync, and synced lyrics.
- **Subsonic / OpenSubsonic Clients** *(Symfonium, Feishin, DSub, Ultrasonic)*:
  - **Server URL:** `http://<your-server-ip>:3000` (or `https://your-domain.com`)
  - **Username / Password:** Your Trax Vault account credentials

---

## Local Development

Requires **Node.js 22+** and **npm 10+**.

```bash
git clone https://forgejo.kapyhub.cz/vibe-development/trax-vault.git
cd trax-vault
npm install
npm run dev
```

Build for production:
```bash
npm run check
npm run build
PORT=3000 DATA_DIR=./data MUSIC_DIR=/path/to/your/music ORIGIN=http://localhost:3000 node build
```

---

## Tech Stack

- **Web:** SvelteKit 5 (Runes), TypeScript, Tailwind CSS 4, `@lucide/svelte`
- **Android:** Kotlin, Jetpack Compose, Media3 / ExoPlayer
- **Backend & DB:** Node.js (`@sveltejs/adapter-node`), SQLite (`better-sqlite3`, WAL mode)
- **Audio & Metadata:** `music-metadata`, `@dantheman827/taglib-ts`, `ffmpeg-static`, `yt-dlp`, MusicBrainz & Cover Art Archive APIs

---

## License

Released into the public domain under **The Unlicense**. See [LICENSE.md](LICENSE.md).
