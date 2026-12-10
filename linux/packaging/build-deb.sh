#!/bin/sh
# Build a Debian package from the CMake install tree.
#
# Usage: linux/packaging/build-deb.sh [output-dir]
# Needs: cmake, ninja, dpkg-deb.  Produces cyime-linux_<version>_<arch>.deb.
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
OUT=${1:-$ROOT/build/packages}
PREFIX=/usr
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

command -v dpkg-deb >/dev/null 2>&1 || {
    echo "build-deb.sh: dpkg-deb is required (apt install dpkg-dev)" >&2
    exit 1
}

VERSION=$(sed -n 's/^project(cyime_linux VERSION \([0-9.]*\).*/\1/p' \
    "$ROOT/linux/CMakeLists.txt")
ARCH=$(dpkg --print-architecture)
PKG="cyime-linux_${VERSION}_${ARCH}"
STAGE="$WORK/$PKG"

# Use a dedicated build tree: the configured prefix is baked into the generated
# launcher, .desktop and IBus component, so it must be /usr at configure time.
# Reusing a developer build tree (configured with /usr/local) produced a
# .desktop pointing at /usr/local/bin and an empty <exec> in the component.
BUILD="$ROOT/build/deb-$ARCH"
echo "==> configuring (prefix $PREFIX)"
# 若已用 scripts/build-rime-fork.sh 编过 librime fork，就打进包里：
# T9 九宫格依赖 fork 的 API，发行版 librime 跑不了。没编过就退回系统 librime
# （引擎仍可用，只是九宫格不可用）。
RIME_FORK="$ROOT/build/rime-fork"
FORK_ARG=""
if [ -f "$RIME_FORK/lib/librime.so" ]; then
    echo "==> using librime fork at $RIME_FORK"
    FORK_ARG="-DCYIME_RIME_FORK=$RIME_FORK"
else
    echo "==> librime fork not found; T9 will be unavailable"
fi

cmake -S "$ROOT/linux" -B "$BUILD" -G Ninja \
      -DCMAKE_BUILD_TYPE=Release \
      -DCMAKE_INSTALL_PREFIX="$PREFIX" \
      $FORK_ARG >/dev/null
echo "==> building"
cmake --build "$BUILD"

echo "==> staging into $STAGE"
DESTDIR="$STAGE" cmake --install "$BUILD" >/dev/null

# 引擎在构建时链接 librime-t9.so，链接器把插件的**绝对路径**写进了 DT_NEEDED；
# 装到用户机器上那个路径不存在，引擎就起不来。改成纯文件名，靠 RUNPATH 里的
# $ORIGIN/rime-plugins 解析。只在构建机装了 patchelf 时才做，缺了会给出提示。
if [ -f "$STAGE/usr/libexec/cyime-linux/cyime-linux-engine" ] && \
   [ -f "$STAGE/usr/libexec/cyime-linux/rime-plugins/librime-t9.so" ]; then
    if command -v patchelf >/dev/null 2>&1; then
        ENGINE="$STAGE/usr/libexec/cyime-linux/cyime-linux-engine"
        # 找出 DT_NEEDED 里那条指向 librime-t9.so 的绝对路径并替换。
        OLD=$(readelf -d "$ENGINE" | sed -n 's/.*NEEDED.*\[\(.*librime-t9\.so\)\].*/\1/p' | head -1)
        if [ -n "$OLD" ] && [ "$OLD" != "librime-t9.so" ]; then
            patchelf --replace-needed "$OLD" librime-t9.so "$ENGINE"
        fi
        patchelf --set-rpath '$ORIGIN:$ORIGIN/rime-plugins' "$ENGINE"
        for plug in "$STAGE/usr/libexec/cyime-linux/rime-plugins"/*.so; do
            [ -f "$plug" ] && patchelf --set-rpath '$ORIGIN:$ORIGIN/..' "$plug"
        done
    else
        echo "    warning: patchelf 未安装，.deb 里的引擎可能找不到 librime-t9.so" >&2
        echo "             sudo apt install patchelf" >&2
    fi
fi

install -d "$STAGE/DEBIAN"
SIZE=$(du -sk "$STAGE" | cut -f1)
cat > "$STAGE/DEBIAN/control" <<CONTROL
Package: cyime-linux
Version: $VERSION
Section: utils
Priority: optional
Architecture: $ARCH
Installed-Size: $SIZE
Maintainer: CyIME-linux contributors <noreply@github.com>
Homepage: https://github.com/Blade-gen/CyIME-linux
Depends: ibus (>= 1.5), gjs,
 librime1 | librime1t64,
 libgtkmm-3.0-1v5 | libgtkmm-3.0-1t64,
 libgtk-3-0 | libgtk-3-0t64,
 libglibmm-2.4-1v5 | libglibmm-2.4-1t64,
 rime-prelude, rime-essay, rime-data-luna-pinyin
Description: Unofficial CyIME port for Linux (IBus engine)
 CyIME-linux brings the CyIME input experience to the Linux desktop:
 an IBus engine backed by librime, a GTK3 candidate window and a GJS
 settings panel modelled on the Windows version.
 .
 This is an unofficial community port and is not affiliated with or
 endorsed by Cyletix or the CyIME project.
CONTROL

# Register the IBus component and refresh caches after install/removal.
cat > "$STAGE/DEBIAN/postinst" <<'POSTINST'
#!/bin/sh
set -e
if command -v gtk-update-icon-cache >/dev/null 2>&1; then
    gtk-update-icon-cache -f -t /usr/share/icons/hicolor >/dev/null 2>&1 || true
fi
if command -v update-desktop-database >/dev/null 2>&1; then
    update-desktop-database -q /usr/share/applications >/dev/null 2>&1 || true
fi
if [ -d /usr/share/ibus/component ] && command -v ibus >/dev/null 2>&1; then
    ibus write-cache >/dev/null 2>&1 || true
fi
exit 0
POSTINST

cat > "$STAGE/DEBIAN/postrm" <<'POSTRM'
#!/bin/sh
set -e
if command -v gtk-update-icon-cache >/dev/null 2>&1; then
    gtk-update-icon-cache -f -t /usr/share/icons/hicolor >/dev/null 2>&1 || true
fi
if command -v update-desktop-database >/dev/null 2>&1; then
    update-desktop-database -q /usr/share/applications >/dev/null 2>&1 || true
fi
exit 0
POSTRM
chmod 755 "$STAGE/DEBIAN/postinst" "$STAGE/DEBIAN/postrm"

install -d "$OUT"
DEB="$OUT/${PKG}.deb"
dpkg-deb --build --root-owner-group "$STAGE" "$DEB" >/dev/null
echo "==> $DEB"
dpkg-deb --info "$DEB" | sed -n '1,12p'
