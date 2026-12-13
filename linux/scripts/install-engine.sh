#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
#
# 把构建好的引擎装到系统目录，并保证它能找到 fork 的 librime。
#
# 为什么需要这个脚本：直接 `install build/cyime-linux-engine /usr/libexec/...`
# 会丢掉 RUNPATH。构建产物本身没有 RUNPATH（CMake 的 BUILD_RPATH 只在链接时
# 生效，install 复制的是原始二进制），而 /usr/libexec/cyime-linux/ 下的
# librime.so.1 全靠 RUNPATH=$ORIGIN 才能被找到。丢了 RUNPATH 之后 ldd 会解析到
# 系统的 /lib/x86_64-linux-gnu/librime.so.1（1.10.0），于是：
#   - t9 插件加载失败（fork 才有的 API 找不到）
#   - cyime_datetime 等 t9 插件注册的组件缺失
#   - 表情/繁体等 simplifier 静默不生效
# 表现是「改了半天代码全都没效果」，极难从现象反推原因。
#
# 用法：sudo linux/scripts/install-engine.sh [构建目录]
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
BUILD=${1:-"$ROOT/build"}
PREFIX=${CYIME_PREFIX:-/usr}
DEST="$PREFIX/libexec/cyime-linux"

if [ "$(id -u)" -ne 0 ]; then
    echo "需要 root：sudo $0 [构建目录]" >&2
    exit 1
fi

ENGINE="$BUILD/cyime-linux-engine"
if [ ! -f "$ENGINE" ]; then
    echo "找不到 $ENGINE，先跑 cmake --build $BUILD" >&2
    exit 1
fi

if ! command -v patchelf >/dev/null 2>&1; then
    echo "需要 patchelf：apt install patchelf" >&2
    exit 1
fi

install -d "$DEST"
install -m755 "$ENGINE" "$DEST/cyime-linux-engine"

# 引擎按 $ORIGIN 找同目录的 librime，按 $ORIGIN/rime-plugins 找插件。
patchelf --set-rpath '$ORIGIN:$ORIGIN/rime-plugins' "$DEST/cyime-linux-engine"

# 插件在 rime-plugins/ 下，需要往上找一级才能看到 librime / onnxruntime。
for plug in "$DEST"/rime-plugins/*.so; do
    [ -f "$plug" ] || continue
    patchelf --set-rpath '$ORIGIN:$ORIGIN/..' "$plug"
done

echo "==> 已安装到 $DEST"
echo "    RUNPATH: $(readelf -d "$DEST/cyime-linux-engine" | sed -n 's/.*Library runpath: \[\(.*\)\]/\1/p')"

# 立刻验证，而不是等用户发现「怎么没效果」再回头查
echo "==> 依赖解析："
ldd "$DEST/cyime-linux-engine" | grep -E 'librime|onnx' | sed 's/^/    /'

if ldd "$DEST/cyime-linux-engine" | grep -q 'librime.so.1 => /lib/'; then
    echo "!! 引擎仍然解析到系统的 librime，fork 未生效" >&2
    exit 2
fi

echo "==> 重启引擎（旧进程仍持有旧库）"
# 只杀用户会话里的引擎进程，不碰 ibus-daemon
for pid in $(ps -eo pid,args | grep -F "$DEST/cyime-linux-engine" | grep -v grep | awk '{print $1}'); do
    kill "$pid" 2>/dev/null || true
done
sleep 1
echo "    已停止；下次切换输入法时 ibus 会用新二进制拉起"
