<div align="center">

<img src="./public/favicon.svg" alt="Subooli Logo" width="64" height="64" />

# Subooli

**AI Word-by-Word Animated Video Subtitle Studio for Web (Cloudflare Workers) & Native Android (Kotlin)**

English | [فارسی](./README.fa.md)

</div>

---

**Subooli** is a fast, privacy-first repository containing both a **Web / Cloudflare Workers Studio** at the repository root (`./`) and a **Native Android Kotlin App** (`Android/`) for generating, styling, editing, and burning animated word-by-word subtitles into vertical (`9:16`) and horizontal (`16:9`) videos. Powered by Google AI Studio Gemini models, Subooli delivers crisp Persian (RTL) and English/multilingual (LTR) captions, TikTok/Reels-grade motion presets, resilient multi-key API routing, and hardware-accelerated MP4 export on both platforms.

## Repository Layout

| Directory | Platform | Highlights |
| --- | --- | --- |
| `./` (`src/`, `worker/`) | Web App + Cloudflare Workers | React 19, TypeScript, Vite 6, Tailwind CSS v4, `mediabunny` + WebCodecs MP4 export, stateless Cloudflare Worker proxy |
| [`Android/`](./Android) | Native Android (`com.subooli.app`) | Kotlin 2.1, Jetpack Compose + Material 3, Media3 `ExoPlayer` & `Transformer`, `AndroidKeyStore` AES-GCM, Gallery save & Share Sheet |

---

## Shared Core Capabilities

### Multi-Key Gemini AI Pool & Auto-Retry
- **Zero-Trust Key Ownership**: Keys are never stored on any server. On Web, keys stay strictly in browser `localStorage` and pass per-request via `x-gemini-api-key` through the stateless Cloudflare Worker. On Android, keys are encrypted locally using `AndroidKeyStore` (`AES/GCM/NoPadding`) and route either **Direct** to Google AI Studio (`generativelanguage.googleapis.com`) or through your own **Cloudflare Worker proxy URL**.
- **Sequential Fallback & Round-Robin**: Supports single and multi-line bulk import (`Label: AIza...`, `Label | AIza...`, or raw keys), individual/batch health testing with latency, automatic `429` cooldown recovery, and invalid key (`401`/`403`) skipping.
- **3-Round Exponential Backoff Auto-Retry**: Transient failures (`429`, `500`, `502`, `503`, `504`, `408`, network drops) automatically retry across up to 3 rounds (`2s -> 4s -> 8s`) with a live countdown and instant Cancel button.

### Word-by-Word Transcription, Translation & Resumable Checkpoints
- **Flexible Gemini Models**: Defaults to `gemini-4-helium`, supports live **Fetch Models** discovery, and accepts any custom model ID.
- **Verbatim & Tone-Aware Translation**: Transcribe verbatim in the spoken language or translate word-by-word with **Colloquial** (conversational) or **Formal** tone control.
- **60-Second Chunking & Resumable Checkpoints**: Audio is extracted locally into 60-second 16 kHz mono WAV chunks. Every completed chunk renders immediately and saves a checkpoint so failed, cancelled, or reloaded sessions resume cleanly from the next chunk without re-transcribing completed audio.
- **Content-Fingerprint Subtitle Cache**: Matches videos by a fast content fingerprint (re-attaching saved subtitles and checkpoints even if the file is renamed) and persists live manual edits automatically.

### Creator Studio UX
- **5 TikTok/Reels Animation Presets**: `Pop Pill`, `Hormozi Bold`, `Karaoke Sweep` (RTL right-to-left & LTR left-to-right progressive fill), `Neon Glow`, and `Minimal Clean`.
- **Interactive Word Editor & 50-Step Undo/Redo**: Click/tap any word to seek, edit text, adjust start/end timestamps (`±0.05s`), add/delete words, split or merge cues, re-group lines, or run Find & Replace. Supports coalesced 50-step Undo/Redo (including Persian-keyboard-safe `Ctrl+Z` / `Ctrl+Shift+Z` on Web).
- **Precision Styling & Custom Fonts**:
  - Custom 2D HSV Color Picker (`RGB / HEX / HSL` + quick swatches) on desktop and mobile.
  - Custom font cache (`.ttf/.otf/.woff/.woff2` in IndexedDB on Web; `.ttf/.otf` in `filesDir/fonts/` on Android) with live Persian + English previews.
  - Strict subtitle-only drag repositioning with center snap guides and TikTok/Reels Safe-Zone overlay.
  - `9:16` & `16:9` aspect ratios (`Cover`, `Fit`, `Blur`), mobile swipeable grab-handle minimizable inspector panel, clean Fullscreen cinema mode (3-second auto-hiding playback bar), bilingual **Persian (RTL, default)** & **English (LTR)** UI, and **Dark / Light** themes.

---

## Web App & Cloudflare Workers (Repository Root)

### Platform-Specific Highlights
- **Stateless Cloudflare Worker Proxy (`worker/index.ts`)**: Exposes `/api/health`, `/api/models`, `/api/test-key`, and `/api/transcribe` while serving the compiled SPA from `ASSETS`.
- **Smooth GPU Playback**: Native hardware-decoded `<video>` underneath a dirty-checked transparent 2D Canvas subtitle overlay.
- **Client-Side MP4, SRT & VTT Export**: Sequential `mediabunny` + WebCodecs pipeline (`H.264 GPU -> WebCodecs CPU -> MediaRecorder` automatic fallback chain) with zero per-frame seeking, lossless audio passthrough, exact original FPS preservation, resolution up to 4K (`Original`, `1080p`, `720p`), quality presets (`Match Original`, `High`, `Compact`), source video specs inspection, active engine diagnostics, and instant `.srt` / `.vtt` downloads.

### Tech Stack (Web)
- **Frontend**: React 19, TypeScript, Vite 6, Tailwind CSS v4, Lucide Icons
- **Media**: `mediabunny`, WebCodecs API, `mp4-muxer`, Canvas 2D, Web Audio API
- **Edge & Testing**: Cloudflare Workers (`@cloudflare/vite-plugin`, Wrangler 4), Vitest 3

### Project Structure (Web)

```text
Subooli/
├── worker/
│   └── index.ts                      # Stateless Cloudflare Worker API proxy & SPA asset router
├── public/
│   └── favicon.svg                   # Subooli brand icon
├── src/
│   ├── main.tsx                      # React 19 entry point
│   ├── App.tsx                       # Studio state, Undo/Redo, cache sync & responsive layout
│   ├── index.css                     # Tailwind v4 + dark/light semantic tokens & animations
│   ├── types/subtitle.ts             # Shared TypeScript interfaces and types
│   ├── services/                     # apiKeyPool, audioExtractor, geminiService, subtitleCache, fontStore
│   ├── engine/                       # presets, subtitleRenderer, videoExporter, subtitleExporter
│   ├── components/                   # Header, BrandLogo, VideoStage, Generate/Subtitles/Style/Fonts, ColorPicker, Modals
│   ├── i18n/                         # translations.ts (FA/EN) & LanguageContext.tsx
│   └── __tests__/                    # Vitest unit tests (worker, pool, gemini, cache, exporter)
├── Android/                          # Native Android Kotlin app (see section below)
├── vite.config.ts
├── vitest.config.ts
└── wrangler.jsonc
```

### Local Development & Cloudflare Deployment

Run from the repository root:

```bash
# Install dependencies
npm install

# Start local dev server (Vite + Cloudflare Worker proxy)
npm run dev

# Type-check & run Vitest unit tests
npm run typecheck
npm test

# Build production SPA + Cloudflare Worker bundle
npm run build

# Authenticate & deploy to Cloudflare Workers (no server secrets required)
npx wrangler login
npm run deploy
```

---

## Native Android App (`Android/`)

### Platform-Specific Highlights
- **60fps Hardware Playback (`Media3 ExoPlayer`)**: Native playback paired with a transparent Compose `Canvas` subtitle overlay using Android's HarfBuzz shaping for crisp Persian ligatures and custom fonts.
- **Hardware MP4 Export (`Media3 Transformer`)**: Shares `SubtitleCanvasRenderer` via `BitmapOverlay` for pixel-identical output, copies original audio losslessly, supports up to 4K `Original` / `1080p` / `720p` and `Match Original` / `High` / `Compact` quality profiles, saves straight to Gallery (`Movies/Subooli` via `MediaStore`, `FileProvider` fallback on API 26-28), provides a one-tap Android **Share Sheet** (Instagram Reels, TikTok, Telegram), and exports `.srt` / `.vtt` via `CreateDocument`.
- **Zero-FFmpeg Native Audio Extraction**: Uses `MediaExtractor` + `MediaCodec` to decode and resample audio into 60-second 16 kHz mono WAV chunks directly on-device.
- **Hybrid API Routing**: Defaults to **Direct** Google AI Studio requests, with an optional toggle to route through your deployed **Cloudflare Worker URL**.

### Tech Stack & Requirements (`Android/`)
- **Language & UI**: Kotlin `2.1.10`, Jetpack Compose (BOM `2025.02.00`), Material 3
- **Media & Networking**: Jetpack Media3 `1.5.1` (`ExoPlayer`, `Transformer`, `Effect`, `UI`), OkHttp `4.12.0`, Kotlinx Serialization `1.8.0`, Coroutines `1.10.1`
- **Build Requirements**: AGP `8.8.2`, Gradle `8.11.1`, `minSdk = 26` (Android 8.0+), `compileSdk = 35`, `targetSdk = 35`, **JDK 17 or JDK 21** (Gradle 8.11.1 does not support JDK 25), and Android SDK Platform 35.

### Project Structure (`Android/`)

```text
Android/app/src/main/java/com/subooli/app/
├── MainActivity.kt                  # Edge-to-edge host, immersive fullscreen insets & back handling
├── model/SubtitleModels.kt          # Serializable models for cues, styles, keys, checkpoints, cache
├── data/                            # SecureKeyStorage, ApiKeyPoolManager, GeminiApiClient, SubtitleCacheRepository, CustomFontStore
├── engine/                          # SubtitlePresets, SubtitleCanvasRenderer, NativeAudioExtractor, Media3VideoExporter, SubtitleFileExporter, ColorMath
├── viewmodel/SubooliViewModel.kt    # Unified StateFlow, 50-step Undo/Redo, cache & export orchestration
├── ui/
│   ├── theme/SubooliTheme.kt        # Dark/Light palettes & RTL/LTR layout direction
│   ├── StudioScreen.kt              # Adaptive portrait (swipeable sheet) & tablet/landscape layout
│   └── components/                  # Header, BrandLogo, VideoStage, Tabs, ColorPickerDialog, Sheets
└── i18n/Strings.kt                  # Complete Persian (FA) & English (EN) UI copy
```

### Build & Test (`Android/`)

**Android Studio**: Open `Android/` in Android Studio (Ladybug or newer), set Gradle JDK to **JDK 17 or JDK 21**, sync Gradle, and run `app`.

**Windows PowerShell**:
```powershell
cd Android
$env:JAVA_HOME = "C:\Users\<you>\.jdks\jbr-21.0.11" # Must be JDK 17 or 21

# Run JVM unit tests
.\gradlew.bat testDebugUnitTest

# Build debug APK
.\gradlew.bat assembleDebug
```

**macOS / Linux**:
```bash
cd Android
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

The compiled debug APK is generated at:
```text
Android/app/build/outputs/apk/debug/app-debug.apk
```
