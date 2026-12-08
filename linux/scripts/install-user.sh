#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
#
# Development-only user install. This is not the release installer.
# Usage:
#   linux/scripts/install-user.sh [BUILD_DIR]
#   linux/scripts/install-user.sh --uninstall
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PROJECT_ROOT="$(cd "$ROOT/.." && pwd)"
DATA_HOME="${XDG_DATA_HOME:-$HOME/.local/share}"
COMPONENT_DIR="$DATA_HOME/ibus/component"
LIBEXEC_DIR="$HOME/.local/libexec/cyime-linux"
COMPONENT="$COMPONENT_DIR/cyime-linux.xml"
BINARY="$LIBEXEC_DIR/cyime-linux-engine"
ENV_FILE="${XDG_CONFIG_HOME:-$HOME/.config}/environment.d/60-cyime-linux-ibus.conf"

restart_ibus() {
    if command -v ibus >/dev/null 2>&1; then
        ibus restart >/dev/null 2>&1 || true
    fi
}

if [[ "${1:-}" == "--uninstall" ]]; then
    rm -f "$COMPONENT" "$BINARY" "$ENV_FILE"
    rmdir "$LIBEXEC_DIR" 2>/dev/null || true
    restart_ibus
    echo "removed $COMPONENT, $BINARY and $ENV_FILE"
    exit 0
fi

BUILD_DIR="${1:-$PROJECT_ROOT/build}"
BUILT_BINARY="$BUILD_DIR/cyime-linux-engine"

if [[ ! -x "$BUILT_BINARY" ]]; then
    echo "engine binary not found: $BUILT_BINARY" >&2
    echo "build it first: cmake -S linux -B build && cmake --build build" >&2
    exit 1
fi

install -Dm755 "$BUILT_BINARY" "$BINARY"
mkdir -p "$COMPONENT_DIR" "$(dirname "$ENV_FILE")"
sed "s|@EXEC@|$BINARY|g" \
    "$ROOT/engine/data/ibus/cyime-linux.xml.in" >"$COMPONENT.tmp"
mv "$COMPONENT.tmp" "$COMPONENT"

# Some IBus builds do not scan ~/.local/share/ibus/component by default.
# Keep the standard lookup paths and put the user component directory first.
DEFAULT_IBUS_PATHS="/usr/share/cinnamon/ibus/component:$HOME/.local/share/flatpak/exports/share/ibus/component:/var/lib/flatpak/exports/share/ibus/component:/usr/local/share/ibus/component:/usr/share/ibus/component"
BASE_PATHS="${IBUS_COMPONENT_PATH:-$DEFAULT_IBUS_PATHS}"
case ":$BASE_PATHS:" in
    *":$COMPONENT_DIR:"*) IBUS_PATHS="$BASE_PATHS" ;;
    *) IBUS_PATHS="$COMPONENT_DIR:$BASE_PATHS" ;;
esac
printf 'IBUS_COMPONENT_PATH=%s\n' "$IBUS_PATHS" >"$ENV_FILE"

restart_ibus
echo "installed engine: $BINARY"
echo "installed component: $COMPONENT"
echo "check with: ibus list-engine | grep cyime-linux"
