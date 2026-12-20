# Airfall Android

Airfall is a native Android client for a Freefall-compatible computer-use brain. The Android app is Kotlin/JVM only and does not bundle native ARM64-only libraries, so the APK is architecture-neutral and is intended to install on 32-bit ARMv7 Android devices as well as ARM64 devices.

## MVP features in this client

- Native chat UI with Android speech recognition and optional TextToSpeech replies.
- Configurable OpenAI-compatible chat endpoint as a chat-only fallback.
- Configurable secure WebSocket brain endpoint (`wss://host/v1/session`).
- Freefall v1-style session creation, text input, command results, confirmation replies, and binary JPEG screen frames.
- Android MediaProjection screen capture with a persistent foreground notification.
- Android Accessibility Service for coordinate taps, text entry, basic key actions, and scrolling.
- Risk confirmations are surfaced in an Android approval dialog. The initial session starts in **dry-run** mode.
- Stop button closes the brain connection and stops screen capture.

## Important architecture note

The upstream Freefall brain is a separate Python server with dependencies and platform assumptions that are not suitable for blindly embedding inside this Android APK. Airfall connects to a separately hosted Freefall-compatible brain over WSS. This client currently identifies its keyboard semantics as Linux-compatible because upstream Freefall v1 accepts `macos`, `windows`, and `linux`, but does not yet define an Android platform. This is a compatibility bridge, not a claim that upstream officially supports Android.

The brain host must:
1. Run the upstream Freefall brain (or an Android-aware fork) and expose its WebSocket endpoint at `/v1/session`.
2. Be reachable over TLS using `wss://`.
3. Be configured with the model provider credentials supported by that Freefall brain.
4. Permit the Android client's protocol events and media frames.

**Do not expose an unauthenticated brain WebSocket to the public internet.** Use authenticated TLS, a private network, or a reverse proxy with access control. Upstream's owner-token flow is not yet implemented by this Android client; therefore use a private endpoint during this MVP stage.

## First-run setup

1. Install Airfall and open **Brain** to enter the WSS endpoint.
2. Tap **Enable control** and enable Airfall under Android Accessibility settings.
3. Connect to the brain. The client starts in dry-run mode.
4. Tap **Share screen** and approve Android's screen-capture prompt.
5. Confirm that the brain receives frames before trying any live actions.
6. Keep the Stop button available. Screen sharing ends when you stop it or revoke Android's capture permission.

The brain URL must use `wss://`. Cleartext traffic is disabled in the app.

## Build APK

GitHub Actions builds the debug APK on pushes to `main`, pull requests, or manual dispatch. Download the `airfall-debug-apk` artifact from the latest successful workflow run.

## Compatibility and testing

- minSdk 26 (Android 8.0).
- Kotlin/JVM app with OkHttp; no native inference runtime or mandatory NDK libraries.
- Intended to support `armeabi-v7a` and `arm64-v8a`.
- 32-bit support is **not verified** until the APK is installed and exercised on a real 32-bit ARM device.
- Basic command support: `click x y`, `tap x y`, `type "text"`, `press back|home|recents|enter|space`, `scroll dx dy`, and `wait ms`. Other upstream commands are returned as unsupported.
- Accessibility actions depend on the target app exposing accessible UI. Secure fields and system-protected surfaces may reject automation.

## Upstream source

The protocol and agent architecture are based on [Freefall](https://github.com/walidboulanouar/freefall). Freefall is MIT-licensed. When redistributing substantial portions of upstream source, preserve its copyright and license notice. This repository's Android client is a separate implementation and does not copy the full Python brain.
