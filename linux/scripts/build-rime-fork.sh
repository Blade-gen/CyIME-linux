#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
#
# 构建 librime fork + t9 插件 + lua 插件，输出到指定前缀。
#
# 为什么需要这个：CyIME 的 t9 九宫格依赖 ximeiorg/librime 这个 fork
# （`Candidate::genuine()`、`Code(iter, iter)` 都是 fork 才有的），发行版
# librime 编不过也跑不对。所以 Linux 端要用自己的 librime。
#
# 用法：
#   linux/scripts/build-rime-fork.sh [前缀目录]     # 默认 build/rime-fork
#
# 产物：
#   <前缀>/lib/librime.so*                       fork 的 librime
#   <前缀>/lib/rime-plugins/librime-t9.so        T9 九宫格
#   <前缀>/lib/rime-plugins/librime-lua.so       Lua 插件（t9_pinyin 方案要用）
#   <前缀>/include/                             私有头文件（编插件用）
#
# 依赖（Debian/Ubuntu）：
#   sudo apt install build-essential cmake ninja-build pkg-config \
#     libboost-all-dev libgoogle-glog-dev libyaml-cpp-dev libleveldb-dev \
#     libmarisa-dev libopencc-dev darts liblua5.4-dev
#
# onnxruntime 不在发行版仓库里，脚本会去 GitHub 下官方预编译包（约 9 MB）。
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
PREFIX=${1:-"$ROOT/build/rime-fork"}
LUA_SRC="$ROOT/app/src/main/jni/librime-lua"
T9_SRC="$ROOT/app/src/main/jni/librime-t9"
ONNX_VERSION=1.28.0

mkdir -p "$PREFIX"

# ── 1. submodule ────────────────────────────────────────────────────────
echo "==> 检查 submodule"
for d in app/src/main/jni/librime app/src/main/jni/librime-lua; do
    if [ ! -f "$ROOT/$d/CMakeLists.txt" ]; then
        echo "    初始化 $d"
        git -C "$ROOT" submodule update --init "$d"
    fi
done
RIME_SRC="$ROOT/app/src/main/jni/librime"

# ── 2. onnxruntime（t9_sentence_scorer 需要头文件和库）─────────────────
ORT="$PREFIX/onnxruntime"
if [ ! -f "$ORT/include/onnxruntime_cxx_api.h" ]; then
    echo "==> 下载 onnxruntime $ONNX_VERSION"
    TMP=$(mktemp -d)
    trap 'rm -rf "$TMP"' EXIT
    url="https://github.com/microsoft/onnxruntime/releases/download/v${ONNX_VERSION}/onnxruntime-linux-x64-${ONNX_VERSION}.tgz"
    curl -fsSL -o "$TMP/ort.tgz" "$url"
    mkdir -p "$ORT"
    tar xzf "$TMP/ort.tgz" -C "$TMP"
    cp -r "$TMP/onnxruntime-linux-x64-${ONNX_VERSION}/include" "$ORT/"
    cp -r "$TMP/onnxruntime-linux-x64-${ONNX_VERSION}/lib" "$ORT/"
    rm -rf "$TMP"
    trap - EXIT
fi

# ── 3. librime fork ─────────────────────────────────────────────────────
echo "==> 构建 librime fork"
BUILD="$PREFIX/build-librime"
cmake -S "$RIME_SRC" -B "$BUILD" -G Ninja \
      -DCMAKE_BUILD_TYPE=Release \
      -DBUILD_TEST=OFF \
      -DBUILD_SAMPLE=OFF \
      -DENABLE_EXTERNAL_PLUGINS=ON \
      -DINSTALL_PRIVATE_HEADERS=ON \
      -DCMAKE_INSTALL_PREFIX="$PREFIX" >/dev/null
cmake --build "$BUILD" -j"$(nproc)"
cmake --install "$BUILD" >/dev/null

# ── 4. 插件 ─────────────────────────────────────────────────────────────
PLUGIN_DIR="$PREFIX/lib/rime-plugins"
mkdir -p "$PLUGIN_DIR"

echo "==> 构建 librime-t9"
g++ -std=c++17 -O2 -fPIC -shared "$T9_SRC"/src/*.cc \
    -I "$T9_SRC/src" -I "$RIME_SRC/src" -I "$RIME_SRC/include" -I "$BUILD/src" \
    -I "$ORT/include" \
    -L "$PREFIX/lib" -lrime -L "$ORT/lib" -lonnxruntime \
    -Wl,-rpath,'$ORIGIN' -Wl,-rpath,'$ORIGIN/..' -Wl,-rpath,"$PREFIX/lib" \
    -Wl,-rpath,"$ORT/lib" \
    -o "$PLUGIN_DIR/librime-t9.so"

echo "==> 构建 librime-lua"
# lutf8lib-compat.c 必须按 C++ 编译（它 include <memory>），但它定义的
# xluaopen_utf8 被 lua.cc 以 C 链接名引用。用一个 C 包装补上 C 名字的转发，
# 否则插件加载时报 undefined symbol: xluaopen_utf8。
LUA_OBJ="$PREFIX/build-lua"
rm -rf "$LUA_OBJ" && mkdir -p "$LUA_OBJ"
CFLAGS="-O2 -fPIC -I $LUA_SRC/src -I $LUA_SRC/src/lib -I $RIME_SRC/src \
        -I $RIME_SRC/include -I $BUILD/src $(pkg-config --cflags lua5.4)"
for f in $(find "$LUA_SRC/src" -name '*.cc' -o -name '*.c'); do
    g++ -std=c++17 -x c++ $CFLAGS -c "$f" -o "$LUA_OBJ/$(basename "$f" | sed 's/\.[^.]*$//').o"
done
cat > "$LUA_OBJ/utf8wrap.c" <<'WRAP'
extern void _Z13xluaopen_utf8P9lua_State(void *L);
void xluaopen_utf8(void *L) { _Z13xluaopen_utf8P9lua_State(L); }
WRAP
gcc -O2 -fPIC -c "$LUA_OBJ/utf8wrap.c" -o "$LUA_OBJ/utf8wrap.o"
g++ -shared "$LUA_OBJ"/*.o \
    -L "$PREFIX/lib" -lrime -llua5.4 \
    -Wl,-rpath,'$ORIGIN' -Wl,-rpath,'$ORIGIN/..' -Wl,-rpath,"$PREFIX/lib" \
    -Wl,-rpath,/usr/lib/x86_64-linux-gnu \
    -o "$PLUGIN_DIR/librime-lua.so"

echo
echo "==> 完成"
echo "    librime:  $PREFIX/lib/librime.so.1.17.0"
echo "    t9:       $PLUGIN_DIR/librime-t9.so"
echo "    lua:      $PLUGIN_DIR/librime-lua.so"
echo
echo "接着配置引擎（把 fork 路径传进去）："
echo "  cmake -S linux -B build -DCYIME_RIME_FORK=$PREFIX"
echo
echo "安装后引擎与插件都靠 \$ORIGIN 找同目录的库，不需要 LD_LIBRARY_PATH。"
echo "注意：引擎链接插件时会把插件的绝对路径写进 DT_NEEDED，安装脚本用"
echo "patchelf 把它改回纯文件名（见 linux/packaging/build-deb.sh）。"
