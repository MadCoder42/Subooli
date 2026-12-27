<div align="center">

<img src="./public/favicon.svg" alt="Subooli Logo" width="64" height="64" />

# Subooli

**AI Word-by-Word Animated Video Subtitle Studio for Web & Cloudflare Workers**

English | [فارسی](./README.fa.md) · [Android App (Kotlin)](./Android/README.md)

</div>

---

**Subooli** is a fast, privacy-first web studio for generating, styling, editing, and burning animated word-by-word subtitles into vertical (`9:16`) and horizontal (`16:9`) videos directly in the browser. Powered by Google AI Studio Gemini models through a stateless Cloudflare Worker proxy, Subooli handles Persian (RTL) and English/multilingual (LTR) captions with TikTok/Reels-grade motion presets and hardware-accelerated client-side MP4 export.

---

## Key Features

### Stateless Cloudflare Worker Proxy & Multi-Key API Pool
- **Zero Server Storage**: Your Gemini API keys live strictly in browser `localStorage` and are sent per request over HTTPS (`x-gemini-api-key`) through a stateless Cloudflare Worker (`/api/models`, `/api/transcribe`, `/api/test-key`, `/api/health`). Keys are never logged or persisted on the server.
- **Sequential Fallback & Round-Robin**: Add single keys or bulk-import multiple keys (`Label: AIza...`, `Label | AIza...`, or one key per line). Automatically routes around rate limits (`429`) with configurable per-key cooldowns and skips invalid keys (`401`/`403`).
- **Health Tester & Auto-Retry**: Test individual keys or the entire pool with latency measurements. Transient failures (`429`, `500`, `502`, `503`, `504`, `408`, network errors) automatically retry across up to 3 exponential backoff rounds (`2s -> 4s -> 8s`) with a live countdown and instant Cancel button.

### AI Word-by-Word Transcription & Translation
- **Flexible Gemini Model Selection**: Defaults to `gemini-4-helium`, supports live **Fetch Models** directly from Google AI Studio, and allows entering any custom model ID.
- **Verbatim & Tone-Aware Translation**: Generate exact verbatim captions in the spoken language or translate word-by-word into another language with **Colloquial** (conversational) or **Formal** tone control.
- **60-Second Chunking & Resumable Checkpoints**: Audio is extracted client-side into 16 kHz mono WAV 60-second chunks. Every finished chunk appears live on screen and is saved as a checkpoint. If a later chunk fails or is cancelled (even across a page reload), resume cleanly from the next unfinished chunk without re-transcribing completed audio.
- **Smart Browser Subtitle Cache**: Subtitles and checkpoints are cached locally using a fast content fingerprint (matching the video even if the file is renamed), surviving page reloads and persisting every manual edit automatically.

### Studio Preview, Styling & Editor
- **Smooth GPU Playback**: Uses native hardware-decoded `<video>` layered under a dirty-checked transparent 2D Canvas subtitle overlay (zero full-frame video copying during playback).
- **5 Animation Presets**: `Pop Pill`, `Hormozi Bold`, `Karaoke Sweep` (RTL right-to-left & LTR left-to-right progressive fill), `Neon Glow`, and `Minimal Clean`.
- **Interactive Word Editor**: Click any word token to seek, edit text, fine-tune start/end timestamps (`±0.05s`), add/delete words, split cues, merge cues, re-group line lengths, or run Find & Replace.
- **Precision Controls**:
  - Strict subtitle-only drag repositioning on the canvas with center snap guides and optional TikTok/Reels Safe-Zone guides.
  - 50-step Undo / Redo (`Ctrl+Z` / `Ctrl+Shift+Z`, physical-key safe on Persian and non-Latin keyboard layouts).
  - Custom desktop-style 2D HSV Color Picker (`RGB / HEX / HSL` + quick swatches) on both desktop and mobile.
  - Custom `.ttf`, `.otf`, `.woff`, and `.woff2` fonts cached locally in IndexedDB alongside built-in Persian and Latin Google Fonts.
  - `9:16` & `16:9` aspect ratios with `Cover`, `Fit`, and `Blur` framing modes.
  - Mobile-friendly minimizable inspector drawer with a swipeable grab handle, clean Fullscreen cinema mode (3-second auto-hiding playback controls), bilingual Persian (`RTL`) & English (`LTR`) UI, and Dark / Light themes.

### Client-Side MP4, SRT & VTT Export
- **Hardware-Accelerated Sequential MP4 Pipeline**: Uses `mediabunny` + WebCodecs (`H.264 GPU -> WebCodecs CPU -> MediaRecorder` automatic fallback chain) with zero per-frame seeking.
- **Original Fidelity & Lossless Audio**: Preserves exact source frame rate (e.g., `24 fps`, `23.976 fps`, `60 fps`), copies compatible audio tracks losslessly without re-encoding, supports resolutions up to 4K (`Original`, `1080p`, `720p`) and bitrate presets (`Match Original`, `High`, `Compact`), and displays detected source specs plus active engine telemetry before and during export.
- **Subtitle Files**: One-click `.srt` and `.vtt` export at any time.

---

## Tech Stack

| Layer | Technologies |
| --- | --- |
| Frontend | React 19, TypeScript, Vite 6, Tailwind CSS v4, Lucide Icons |
| Media & Export | `mediabunny`, WebCodecs API (`VideoDecoder` / `VideoEncoder`), `mp4-muxer`, HTML5 Canvas 2D, Web Audio API |
| Edge Backend | Cloudflare Workers (`@cloudflare/vite-plugin`, Wrangler 4) |
| Storage | `localStorage` (API keys, settings, subtitle cache), IndexedDB (custom fonts) |
| Testing | Vitest 3 |

---

## Project Structure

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
│   ├── types/
│   │   └── subtitle.ts               # Shared TypeScript interfaces and types
│   ├── services/
│   │   ├── apiKeyPool.ts             # Multi-key routing (Fallback/Round-Robin) & backoff retry
│   │   ├── audioExtractor.ts         # Client-side 16kHz mono WAV 60s chunk extractor
│   │   ├── geminiService.ts          # Gemini model fetching, chunked transcription & resume
│   │   ├── subtitleCache.ts          # Content-fingerprinted local subtitle & checkpoint cache
│   │   └── fontStore.ts              # IndexedDB custom font loader & cache manager
│   ├── engine/
│   │   ├── presets.ts                # 5 animation presets & FA/EN live demo cues
│   │   ├── subtitleRenderer.ts       # Proportional RTL/LTR Canvas 2D renderer & hit-testing
│   │   ├── videoExporter.ts          # Sequential WebCodecs GPU/CPU + MediaRecorder MP4 exporter
│   │   └── subtitleExporter.ts       # SRT & VTT generators and file download helpers
│   ├── components/
│   │   ├── Header.tsx                # Compact top bar (logo, aspect, lang, theme, keys, export)
│   │   ├── BrandLogo.tsx             # Subooli geometric SVG mark & wordmark
│   │   ├── VideoStage.tsx            # Native GPU video, transparent subtitle canvas & fullscreen
│   │   ├── GeneratePanel.tsx         # AI model/mode/tone controls, retry countdown & resume UI
│   │   ├── SubtitleEditorPanel.tsx   # Interactive word-token editor, timing & find/replace
│   │   ├── StylePanel.tsx            # Presets, typography, pill/box/stroke/shadow styling
│   │   ├── ColorPicker.tsx           # Custom 2D HSV + RGB/HEX/HSL color picker
│   │   ├── FontsPanel.tsx            # Custom font uploader, cache meter & previews
│   │   ├── ApiSettingsModal.tsx      # Key pool strategy, bulk import & health testing
│   │   └── ExportModal.tsx           # Source specs, engine probe, MP4 & SRT/VTT export
│   ├── i18n/
│   │   ├── translations.ts           # Complete Persian (FA) & English (EN) copy
│   │   └── LanguageContext.tsx       # RTL/LTR document direction & language persistence
│   └── __tests__/                    # Vitest unit test suites (worker, pool, gemini, cache, export)
├── Android/                          # Native Android Kotlin port (see Android/README.md)
├── vite.config.ts
├── vitest.config.ts
└── wrangler.jsonc
```

---

## Quick Start & Local Development

### Prerequisites
- Node.js 20+ and npm
- A Google AI Studio API key (free or paid tier)

### Commands

```bash
# Install dependencies
npm install

# Start local dev server (Vite + Cloudflare Worker proxy)
npm run dev

# Type-check client and worker TypeScript
npm run typecheck

# Run Vitest unit tests
npm test

# Build production client SPA + Cloudflare Worker bundle
npm run build
```

Open the local URL printed by Vite (typically `http://localhost:5173`), click **API Keys** in the header, paste one or more Gemini API keys, drop a video onto the stage, and click **Generate Subtitles**.

---

## Deploying to Cloudflare Workers

Subooli builds into a single Cloudflare Worker with static SPA assets configured in `wrangler.jsonc`.

```bash
# Authenticate Wrangler with your Cloudflare account
npx wrangler login

# Build and deploy to Cloudflare Workers
npm run deploy
```

No server-side secrets or environment variables are required because user API keys are supplied per request from the browser and never stored on Cloudflare.

---

## Native Android App

Looking for a native mobile experience with hardware Media3 ExoPlayer playback, Media3 Transformer MP4 export directly to your Gallery, and Android Keystore encryption? See the [Subooli Android README](./Android/README.md).
