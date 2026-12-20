# Airfall Android — Phase 1

A native Kotlin Android starter for a provider-independent AI chat client with voice input and spoken replies.

## Phase 1 scope

- Native Android application (Kotlin, Android Views)
- Configurable OpenAI-compatible API endpoint, model name and API key
- API key encrypted with Android Keystore (AES-GCM)
- Text chat with in-memory conversation history
- Voice input using Android speech recognition
- Optional spoken assistant replies through Android TextToSpeech
- No autonomous phone control yet

## Build

The GitHub Actions workflow builds a debug APK on pushes to `main`, pull requests, or manual dispatch. It uses JDK 17, Android SDK 35, Build Tools 35.0.0 and Gradle 8.9.

After a successful run, open **Actions**, select **Build Airfall APK**, open the latest run, and download the `airfall-debug-apk` artifact.

## Configure the model

Launch Airfall, tap **Provider**, then enter an API base URL (for example `https://api.openai.com/v1`), a model name, and an API key. The app appends `/chat/completions`; the provider must expose an OpenAI-compatible Chat Completions API.

## Security and limitations

- The API key is encrypted at rest using Android Keystore.
- HTTPS is required; cleartext traffic is disabled.
- Conversation history is held in memory and is not persisted.
- Voice input uses the Android speech-recognition provider and may send audio to that provider under its privacy policy.
- No Accessibility Service, screen capture, app automation, background agent, or tool execution is included in Phase 1.
- Never paste an API key into a public issue, source file, or screenshot.

## Next steps

1. Add streamed responses and a proper chat list.
2. Add provider presets and a connection test.
3. Add the user-approved Accessibility Service in Phase 2.
