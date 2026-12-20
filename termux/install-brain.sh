#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

PREFIX="${PREFIX:-/data/data/com.termux/files/usr}"
ROOT="$HOME/.local/share/airfall"
SOURCE="$ROOT/freefall"
VENV="$ROOT/venv"
FREEFALL_COMMIT="67d375713405aab12cea4bc5eadab121d822af71"

echo "[Airfall] Installing Termux build dependencies..."
pkg update -y
pkg install -y python git clang rust make pkg-config openssl libffi libjpeg-turbo libpng freetype

mkdir -p "$ROOT" "$SOURCE"
git -C "$SOURCE" init
if git -C "$SOURCE" remote get-url origin >/dev/null 2>&1; then
    git -C "$SOURCE" remote set-url origin https://github.com/walidboulanouar/freefall.git
else
    git -C "$SOURCE" remote add origin https://github.com/walidboulanouar/freefall.git
fi

echo "[Airfall] Fetching pinned upstream Freefall source..."
git -C "$SOURCE" fetch --depth 1 origin "$FREEFALL_COMMIT"
git -C "$SOURCE" checkout --force FETCH_HEAD

python -m venv --clear "$VENV"
source "$VENV/bin/activate"

export CFLAGS="-I$PREFIX/include ${CFLAGS:-}"
export LDFLAGS="-L$PREFIX/lib ${LDFLAGS:-}"
export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig:${PKG_CONFIG_PATH:-}"
export OPENSSL_DIR="$PREFIX"
export CARGO_BUILD_JOBS=2
export CARGO_PROFILE_RELEASE_LTO=false
export PIP_DISABLE_PIP_VERSION_CHECK=1

echo "[Airfall] Building Freefall's Python dependencies for this device."
echo "This can take a while on 32-bit ARM. Keep Termux open and the phone cool."
python -m pip install --upgrade pip setuptools wheel
python -m pip install --no-cache-dir "$SOURCE"

python -c "import freefall.server, freefall.server.session, freefall.server.dispatch, websockets, PIL, pydantic; print('Freefall server imports OK')"
freefall serve --help >/dev/null
echo
echo "[Airfall] Installation complete."
echo "Next: bash termux/start-brain.sh"
