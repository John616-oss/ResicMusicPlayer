# ReSic Music Player

ReSic is a dark-glass audiophile music player featuring local device audio playback, 3 selectable Now Playing layouts (Classic Immersion, Vinyl Play, Full-Screen Dynamic), real-time hardware/Web Audio equalizer, synced LRCLIB lyrics, multi-provider online music streaming (**Audius API** primary + **Jamendo API v3.0** secondary fallback), and YouTube Music Video discovery — all safeguarded by a centralized **HTTP 429 Protection Engine**.

## Multi-Provider Streaming & HTTP 429 Protection

- **Primary Provider — Audius (`https://api.audius.co/`):** Dynamic discovery-node resolution, track/playlist search, artist lookups, full-track stream URL resolution (`/v1/tracks/{id}/stream`), and strict gating checks (`is_streamable && !is_stream_gated`).
- **Secondary Fallback — Jamendo v3.0 (`https://api.jamendo.com/v3.0/`):** Activated automatically when Audius enters HTTP 429 cooldown, fails, or returns empty results (or selectable directly via the Jamendo provider filter). Displays Creative Commons license metadata and distinguishes full tracks from previews/unavailable items.
- **Anti-HTTP 429 Protection Engine:**
  - Single-flight request deduplication + max 2 concurrent requests per provider.
  - 900ms search input debounce and obsolete request cancellation.
  - Persistent 6h fresh / 24h stale metadata caching (ephemeral streaming links are never persisted as permanent playback URLs).
  - `Retry-After` honoring, exponential backoff (`2s -> 4s -> 8s` + random jitter, max 3 retries), and `CLOSED -> OPEN -> HALF_OPEN` circuit breaker opening on 3 consecutive 429s or server-requested cooldowns.

## Configuration & API Keys

Never commit real secrets. Configure keys using `.env` (Web / local Gradle), `local.properties` (Android Studio), or GitHub Actions Secrets:

- `JAMENDO_CLIENT_ID` / `VITE_JAMENDO_CLIENT_ID` *(free app `client_id` from [developer.jamendo.com](https://developer.jamendo.com/v3.0/docs))*
- `AUDIUS_APP_NAME` / `VITE_AUDIUS_APP_NAME` *(defaults to `ReSicMusicPlayer`)*
- `YOUTUBE_API_KEY` / `VITE_YOUTUBE_API_KEY` *(optional, for the Music Videos tab)*

## Building & Downloading the Android APK

### Option 1: GitHub Actions (Automatic APK)
1. Push to `main` or manually trigger **ReSic Android CI & APK Builder** via `workflow_dispatch`.
2. Download the **`ReSic-debug-apk`** artifact (`app/build/outputs/apk/debug/app-debug.apk`).

### Option 2: Signed Release APK (GitHub Secrets)
Configure these repository secrets in **Settings -> Secrets and variables -> Actions**:
- `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`
- `JAMENDO_CLIENT_ID`, `YOUTUBE_API_KEY` *(optional)*

### Option 3: Local Android Studio Build
1. Open the repository root in **Android Studio Ladybug+ (JDK 17)**.
2. Add `JAMENDO_CLIENT_ID=your_client_id` (and optional `YOUTUBE_API_KEY=your_key`) to `local.properties`.
3. Build and run unit tests:
   ```bash
   ./gradlew testDebugUnitTest
   ./gradlew assembleDebug
   ```
   Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`.
