#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

ROOT="$HOME/.local/share/airfall"
VENV="$ROOT/venv"

if [ ! -x "$VENV/bin/freefall" ]; then
    echo "Freefall is not installed. Run bash termux/install-brain.sh first."
    exit 1
fi

source "$VENV/bin/activate"

DEFAULT_SPEC="openrouter:anthropic/claude-haiku-5.5"
read -r -p "Provider spec [$DEFAULT_SPEC]: " SPEC
SPEC="${SPEC:-$DEFAULT_SPEC}"
VENDOR="${SPEC%%:*}"

case "$VENDOR" in
    openai) KEY_NAME="OPENAI_API_KEY" ;;
    anthropic|claude) KEY_NAME="ANTHROPIC_API_KEY" ;;
    gemini|google) KEY_NAME="GEMINI_API_KEY" ;;
    openrouter) KEY_NAME="OPENROUTER_API_KEY" ;;
    openai-compatible) KEY_NAME="OPENAI_COMPATIBLE_API_KEY" ;;
    deepseek) KEY_NAME="DEEPSEEK_API_KEY" ;;
    vercel) KEY_NAME="AI_GATEWAY_API_KEY" ;;
    ollama) KEY_NAME="OLLAMA_API_KEY" ;;
    dashscope) KEY_NAME="DASHSCOPE_API_KEY" ;;
    typesafe) KEY_NAME="TYPESAFE_API_KEY" ;;
    ollama) KEY_NAME="OLLAMA_API_KEY" ;;
    *) echo "Unsupported provider vendor: $VENDOR"; exit 2 ;;
esac

if [ -n "$KEY_NAME" ]; then
    read -r -s -p "API key for $VENDOR (leave blank only for local Ollama): " API_KEY
    echo
    if [ -z "$API_KEY" ] && [ "$VENDOR" != "ollama" ]; then
        echo "An API key is required for $VENDOR."
        exit 2
    fi
    if [ -n "$API_KEY" ]; then export "$KEY_NAME=$API_KEY"; fi
    unset API_KEY
fi

export FREEFALL_DRIVE_ALLOWED=true

echo "[Airfall] Starting Freefall brain on 127.0.0.1:8765"
echo "Connect Airfall to ws://localhost:8765/v1/session"
echo "Press Ctrl+C here to stop the brain."
exec freefall serve --host 127.0.0.1 --port 8765 --provider "$SPEC" --decider local --stt off
