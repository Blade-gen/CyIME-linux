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
SETTINGS_DIR="$HOME/.local/share/cyime-linux/settings"
SETTINGS_BIN="$HOME/.local/bin/cyime-linux-settings"
SETTINGS_DESKTOP="$HOME/.local/share/applications/cyime-linux-settings.desktop"
ENV_FILE="${XDG_CONFIG_HOME:-$HOME/.config}/environment.d/60-cyime-linux-ibus.conf"

restart_ibus() {
    if command -v ibus >/dev/null 2>&1; then
        ibus restart >/dev/null 2>&1 || true
    fi
}

if [[ "${1:-}" == "--uninstall" ]]; then
    rm -f "$COMPONENT" "$BINARY" "$ENV_FILE" "$SETTINGS_BIN" "$SETTINGS_DESKTOP"
    rm -rf "$SETTINGS_DIR"
    rm -f "$(dirname "$SETTINGS_DIR")/schemes"
    ICON_ROOT="${XDG_DATA_HOME:-$HOME/.local/share}/icons/hicolor"
    for size in 16 24 32 48 64 128 256 512; do
        rm -f "$ICON_ROOT/${size}x${size}/apps/cyime-linux.png"
    done
    # Deleting the PNGs without rebuilding this cache leaves GTK pointing at
    # files that no longer exist: the theme still lists cyime-linux, hands back a
    # missing path, and the taskbar draws a blank placeholder. The install path
    # already refreshes the cache; the uninstall path has to as well.
    if [[ -d "$ICON_ROOT" ]] && command -v gtk-update-icon-cache >/dev/null 2>&1; then
        gtk-update-icon-cache -f -t "$ICON_ROOT" >/dev/null 2>&1 || true
    fi
    rmdir "$LIBEXEC_DIR" 2>/dev/null || true
    restart_ibus
    echo "removed CyIME engine and settings files"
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
sed -e "s|@CYIME_ENGINE_EXEC@|$BINARY|g" -e "s|@EXEC@|$BINARY|g" \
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

# Development settings app. The release package will install into /usr.
install -d "$SETTINGS_DIR" "$(dirname "$SETTINGS_BIN")" "$(dirname "$SETTINGS_DESKTOP")"
cp -a "$ROOT/settings/." "$SETTINGS_DIR/"

# Helper scripts live next to the settings tree: the panel looks them up as
# <settings>/../scripts, which matches both the user and the /usr layout.
SCRIPTS_DIR="$(dirname "$SETTINGS_DIR")/scripts"
install -d "$SCRIPTS_DIR"
if [ -d "$ROOT/scripts" ]; then
    cp -a "$ROOT/scripts/." "$SCRIPTS_DIR/"
fi

# CyIME's bundled rime schemes (cangjie, zhuyin, T9, Japanese, letters...).
# Link rather than copy: 37 MB duplicated per user buys nothing in a dev
# install, and the packaged layout installs real files at /usr/.../schemes.
SCHEMES_DIR="$(dirname "$SETTINGS_DIR")/schemes"
ASSETS="$ROOT/../app/src/main/assets"
if [ -d "$ASSETS/rime_chinese" ]; then
    ln -sfn "$ASSETS" "$SCHEMES_DIR"
fi
cat >"$SETTINGS_BIN" <<LAUNCHER
#!/bin/sh
export CYIME_ENGINE="$BINARY"
exec gjs -m "$SETTINGS_DIR/main.js" "\$@"
LAUNCHER
chmod 755 "$SETTINGS_BIN"

# Register the icon in the user's hicolor theme so the .desktop entry, task
# switcher and app menu all resolve `cyime-linux` to our own artwork. Using an
# absolute path in Icon= would only work for this one launcher.
ICON_ROOT="${XDG_DATA_HOME:-$HOME/.local/share}/icons/hicolor"
install_icon() {
    local size="$1" src="$2"
    local dir="$ICON_ROOT/${size}x${size}/apps"
    install -d "$dir"
    install -m644 "$src" "$dir/cyime-linux.png"
}
for size in 16 24 32 48 64 128 256 512; do
    install_icon "$size" "$ROOT/settings/icons/logo-$size.png"
done
# hicolor needs an index; refresh it if the tool is available.
if command -v gtk-update-icon-cache >/dev/null 2>&1; then
    gtk-update-icon-cache -f -t "$ICON_ROOT" >/dev/null 2>&1 || true
fi

cat >"$SETTINGS_DESKTOP" <<DESKTOP
[Desktop Entry]
Type=Application
Name=CyIME Linux 设置（非官方）
Comment=CyIME 的非官方 Linux 移植设置
Exec=$SETTINGS_BIN
Icon=cyime-linux
Terminal=false
StartupWMClass=cyime-linux-settings
Categories=Settings;
Keywords=CyIME;Linux;InputMethod;
DESKTOP

if ! command -v gjs >/dev/null 2>&1; then
    echo "warning: gjs not found; install gjs to use the settings panel" >&2
fi

restart_ibus
echo "installed engine: $BINARY"
echo "installed component: $COMPONENT"
echo "check with: ibus list-engine | grep cyime-linux"
echo "settings: $SETTINGS_BIN"
