<p align="center">
  <img src="docs/play/assets/feature-1024x500.png" alt="Conduit mascot" width="900">
</p>

# Conduit for Android

A native Android client for [Hermes](https://hermes-agent.nousresearch.com) —
the Kotlin port of [Hermes Conduit for iOS](https://github.com/kaishi00/hermes-conduit)
by kaishi00. Chat with agents running on your own Hermes server, from your
phone, anywhere.

<p align="center">
  <img src="docs/play/assets/mascot-512.png" alt="Conduit mascot" width="160">
  <img src="docs/play/assets/icon-512.png" alt="Conduit app icon" width="160">
</p>

## Features

- **Chat** — streaming replies with Markdown, tool steps, approvals and
  clarify cards, attachments (photo/camera/file), quote/react/copy, steer &
  queue, branch/pin/archive, slash commands, and a context meter.
- **Pulse** — Hermes brings things up as cards: morning briefs, follow-ups,
  and reports, with ratings that teach it what matters. Pulse's own chat
  stays hidden behind the Pulse screen, like on iOS.
- **Bots & groups** — Bots Home with pictures and categories, bot chats,
  mention bots with `@`, group rooms with lead routing, turn limits and
  shared files.
- **Voice** — dictation (phone recognizer or your Hermes server), Read
  Aloud, wake phrase, and live voice conversations: Classic, Gemini Live,
  Qwen Live, Grok Live, and Local Live through your own speech server.
- **Calls from Hermes** — Hermes can ring your phone like a real call
  (native Telecom integration), with per-bot ringtones and auto-answer.
- **Tasks & files** — Kanban boards, scheduled jobs and cron runs, Pulse,
  Artifacts browser, and project/workspace file browsing.
- **Your phone, with permission** — opt-in Location (including Walking past
  shop watches) and Health Connect sync, sealed to your own server.
- **14 languages**, offline chat cache, and push notifications through a
  relay you pair yourself (end-to-end encrypted).

## Install

Download the signed APK from
[Releases](https://github.com/twbluenaxela/conduit-android/releases) and
install it on Android 8.0+. There is no Play Store release yet.

## Connect to your Hermes

Conduit connects to a Hermes dashboard **you** run — it has no servers of
its own and collects nothing (see [Privacy](docs/PRIVACY.md)). To get
rolling:

1. Make sure the Hermes dashboard is running (with authentication on).
2. Open Conduit and tap **Need help connecting?** for the guided setup, or
   go straight to the address. **Recommended for now: Tailscale** (free
   for personal use) — install it on the Hermes machine and this phone,
   sign in to the same tailnet, and use the address Hermes shows you (its
   Serve URL or your machine's tailnet name). Same Wi-Fi, a free
   **Cloudflare Tunnel** (`cloudflared tunnel --url http://localhost:9119`
   on the Hermes machine), or **your own domain** work too — any HTTPS (or
   private-network `http://`) dashboard address is accepted.
3. Sign in with your dashboard username and password (or paste a
   `conduit://connect` link from Hermes/your desktop to prefill it).

## Build from source

Needs JDK 17 and the Android SDK (`ANDROID_HOME`):

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Signed release builds (GitHub Releases now, Play later) are documented in
[docs/RELEASE-GITHUB.md](docs/RELEASE-GITHUB.md) and
[docs/PLAY-RELEASE.md](docs/PLAY-RELEASE.md).

## Project status

Pre-1.0 and moving fast: the full roadmap (plans 1–9) is largely built —
remaining work is mostly on-device verification and a tail of features
(GPT-Live voice, QR pairing scan, an optional self-hosted relay). See
[ROADMAP](docs/superpowers/ROADMAP.md) and
[TODO](docs/superpowers/TODO.md).

## Credits & license

Based on **Hermes Conduit for iOS** by [kaishi00](https://github.com/kaishi00/hermes-conduit)
(MIT — see [NOTICE.md](NOTICE.md)). Android port by twbluenaxela.
Icons: Lucide (ISC). Not affiliated with or endorsed by Nous Research.
