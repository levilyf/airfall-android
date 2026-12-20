# Airfall Android

Airfall is a native Android client for a Freefall-compatible computer-use brain. The Android app is Kotlin/JVM only and does not bundle native ARM64-only libraries, so the APK is architecture-neutral and is intended to install on 32-bit ARMv7 Android devices as well as ARM64 devices.

## MVP features in this client

- Native chat UI with Android speech recognition and optional TextToSpeech replies.
- Configurable OpenAI-compatible chat endpoint as a chat-only fallback.
- Configurable brain WebSocket endpoint (`ws://localhost` for the local Termux brain, or `wss://` remotely).
- Freefall v1-style session creation, text input, command results, confirmation replies, and binary JPEG screen frames.
- Android MediaProjection screen capture with a persistent foreground notification.
- Android Accessibility Service for coordinate taps, text entry, basic key actions, and scrolling.
- Risk confirmations are surfaced as Android notifications with explicit Allow once and Deny actions. The initial session starts in **dry-run** mode.
- In-app Stop button and persistent-notification Stop action close the brain connection and stop screen capture.

## Important architecture note

The upstream Freefall brain is a separate Python server with dependencies and platform assumptions that are not suitable for embedding inside this Android APK. For a no-hosting setup, Airfall connects to the upstream brain running locally in Termux; a remote WSS deployment is also supported. This client currently identifies its keyboard semantics as Linux-compatible because upstream Freefall v1 accepts `macos`, `windows`, and `linux`, but does not yet define an Android platform. This is a compatibility bridge, not a claim that upstream officially supports Android.

The brain host must:
1. Run the upstream Freefall brain (or an Android-aware fork) and expose its WebSocket endpoint at `/v1/session`.
2. Be reachable over TLS using `wss://`.
3. Be configured with the model provider credentials supported by that Freefall brain.
4. Permit the Android client's protocol events and media frames.

**Do not expose an unauthenticated brain WebSocket to the public internet.** Use authenticated TLS, a private network, or a reverse proxy with access control. Upstream's owner-token flow is not yet implemented by this Android client; therefore use a private endpoint during this MVP stage.

## First-run setup

### Run the Freefall brain on the same phone (no VPS)

1. Install Termux from its official F-Droid or GitHub distribution.
2. Clone this repository in Termux and run `bash termux/install-brain.sh`. This installs the pinned upstream Freefall brain and its Python dependencies.
3. Run `bash termux/start-brain.sh`, enter your model provider and API key, and keep the Termux process running.
4. In Airfall, open **Brain** and connect to `ws://localhost:8765/v1/session`.
5. Tap **Enable control** and enable Airfall in Android Accessibility settings.
6. Tap **Share screen** and approve Android's screen-capture prompt.

The local WebSocket is allowed only for `localhost`; all other cleartext traffic remains blocked. The brain binds to loopback and is not exposed to your Wi-Fi or the internet.

### Use a remote brain host instead

Follow [brain/README.md](brain/README.md) to run the pinned Freefall brain behind an authenticated WSS proxy on a Linux server.

Remote brain URLs must use `wss://`. The only cleartext exception is `ws://localhost` for the Termux brain; all other cleartext traffic is blocked.

## Build APK

GitHub Actions builds the debug APK on pushes to `main`, pull requests, or manual dispatch. CI audits the APK package and confirms that no native ABI-specific libraries are bundled, then smoke-tests a real Freefall WebSocket session against the pinned brain image. Download the `airfall-debug-apk` artifact from the latest successful workflow run.

## Compatibility and testing

- minSdk 26 (Android 8.0).
- Kotlin/JVM app with OkHttp; no native inference runtime or mandatory NDK libraries.
- Intended to support `armeabi-v7a` and `arm64-v8a`.
- The Android APK is architecture-neutral (no native `.so` libraries), but full 32-bit support is **not verified** until the APK and Termux brain are exercised on a real 32-bit ARM device.
- Basic command support: `click x y`, `double x y`, `drag x1 y1 x2 y2`, `scroll x y dx dy`, `type "text"`, `open <app-or-url>`, `press back|home|recents|enter|space|backspace|ctrl+a`, and `wait ms`. Hover, element-table actions, clipboard image copy, drawing overlays, and other unsupported upstream commands are explicitly rejected rather than reported as successful.
- Accessibility actions depend on the target app exposing accessible UI. Secure fields and system-protected surfaces may reject automation.

## Upstream source

The protocol and agent architecture are based on [Freefall](https://github.com/walidboulanouar/freefall). Freefall is MIT-licensed. When redistributing substantial portions of upstream source, preserve its copyright and license notice. This repository's Android client is a separate implementation and does not copy the full Python brain.
