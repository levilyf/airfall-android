# Run the Freefall brain locally in Termux

This is the zero-VPS option. It runs the actual upstream Freefall Python brain in Termux on the same Android phone as Airfall. The Android APK remains Kotlin/JVM and does not bundle Python or native ARM64-only libraries.

## Install

In Termux:

\`\`\`bash
git clone https://github.com/levilyf/airfall-android.git
cd airfall-android
bash termux/install-brain.sh
\`\`\`

The installer pins upstream Freefall to commit \`67d375713405aab12cea4bc5eadab121d822af71\`. It compiles the Python dependencies for the phone's architecture. On 32-bit ARM this can take a while and may fail if an upstream dependency does not support the Termux ABI yet. Do not treat the phone as supported until the import check passes and the app can complete a real session.

## Start

\`\`\`bash
bash termux/start-brain.sh
\`\`\`

Enter a provider spec and its API key when prompted. The key is held only in the Termux process environment for that run. The local planner decider is selected to avoid requiring a second API key. Speech-to-text is disabled because Airfall uses Android speech recognition.

In Airfall, enter:

\`\`\`
ws://localhost:8765/v1/session
\`\`\`

Keep Termux running while Airfall is connected. The brain binds only to \`127.0.0.1\`; it is not exposed to your LAN or the public internet.

## 32-bit notes

- The installer does not request ARM64 binaries or install ONNX Runtime.
- Python 3.14 is used if that is the Termux Python currently installed. Freefall's optional local speech feature is disabled.
- \`pydantic-core\`, \`rpds-py\`, \`cryptography\`, and Pillow may need native compilation. The script limits Rust build parallelism to reduce memory spikes.
- If pip reports that a dependency has no compatible build or wheel, copy the final error output. Do not repeatedly reinstall; the missing package or build tool needs to be identified first.

## Keep it running

Android may suspend Termux when the app is backgrounded. Keep Termux in the recent-apps list and exempt it from battery optimization while using Airfall. Stop the brain with Ctrl+C in Termux.
