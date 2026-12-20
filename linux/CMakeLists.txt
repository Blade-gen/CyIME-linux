cmake_minimum_required(VERSION 3.16)
project(cyime_linux VERSION 0.1.4 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_EXPORT_COMPILE_COMMANDS ON)

include(GNUInstallDirs)

find_package(PkgConfig REQUIRED)
pkg_check_modules(IBUS REQUIRED IMPORTED_TARGET ibus-1.0)
pkg_check_modules(GTKMM REQUIRED IMPORTED_TARGET gtkmm-3.0)
pkg_check_modules(PANGOCAIRO REQUIRED IMPORTED_TARGET pangocairo)
# GIO supplies the socket and TLS client used by the WebDAV transport, so the
# clipboard sync needs no libsoup/curl dependency. glib-networking provides the
# TLS backend at runtime.
pkg_check_modules(GIO REQUIRED IMPORTED_TARGET gio-2.0)
# AES-256-GCM for the encrypted relay files; libcrypto ships with the base system
# (libssl3 is pulled in by curl and friends), only the headers are a build dep.
pkg_check_modules(CRYPTO REQUIRED IMPORTED_TARGET libcrypto)

# --- librime -----------------------------------------------------------------
#
# CyIME's T9 nine-key input needs the ximeiorg/librime fork: it uses
# Candidate::genuine() and Code(iter, iter), neither of which exists upstream, and
# its t9 plugin is built against that ABI. When the fork has been built (see
# scripts/build-rime-fork.sh) point the build at it:
#
#   cmake -S linux -B build -DCYIME_RIME_FORK=$PWD/build/rime-fork
#
# Without that variable the engine links the distro's librime and T9 stays
# unavailable (the runtime lookup in rime_engine.cpp simply finds no plugin).
set(CYIME_RIME_FORK "" CACHE PATH "Prefix of a librime fork build (see scripts/build-rime-fork.sh)")

if(CYIME_RIME_FORK)
    set(RIME_FORK_INCLUDE "${CYIME_RIME_FORK}/include")
    set(RIME_FORK_LIB "${CYIME_RIME_FORK}/lib")
    if(NOT EXISTS "${RIME_FORK_LIB}/librime.so")
        message(FATAL_ERROR
            "CYIME_RIME_FORK=${CYIME_RIME_FORK} has no lib/librime.so; "
            "run scripts/build-rime-fork.sh first")
    endif()
    message(STATUS "Using librime fork from ${CYIME_RIME_FORK}")
    add_library(rime_fork SHARED IMPORTED)
    set_target_properties(rime_fork PROPERTIES
        IMPORTED_LOCATION "${RIME_FORK_LIB}/librime.so"
        INTERFACE_INCLUDE_DIRECTORIES "${RIME_FORK_INCLUDE}")
    set(CYIME_RIME_TARGET rime_fork)
    set(CYIME_RIME_RPATH "${RIME_FORK_LIB}")
    set(CYIME_T9_PLUGIN_DIR "${RIME_FORK_LIB}/rime-plugins")

    # Link the t9 plugin directly: the engine calls its C entry points
    # (cyime_t9_flush) on every key, so it must be a real link-time dependency
    # rather than a dlopen lookup. librime still loads it as a module at runtime
    # through the `plugins` module; linking the same file keeps one copy.
    if(EXISTS "${CYIME_T9_PLUGIN_DIR}/librime-t9.so")
        add_library(rime_t9 SHARED IMPORTED)
        set_target_properties(rime_t9 PROPERTIES
            IMPORTED_LOCATION "${CYIME_T9_PLUGIN_DIR}/librime-t9.so"
            INTERFACE_INCLUDE_DIRECTORIES "${CYIME_T9_PLUGIN_DIR}")
        set(CYIME_T9_TARGET rime_t9)
        # The plugin was linked against the fork's librime at its build path.
        # After install everything sits side by side, so point the plugin's own
        # lookup at $ORIGIN as well — otherwise it resolves librime from the
        # distro (wrong ABI) and fails with an undefined Memory:: symbol.
        set_property(TARGET rime_t9 APPEND PROPERTY
            INTERFACE_LINK_OPTIONS "LINKER:-rpath,$ORIGIN")
    else()
        message(STATUS "librime-t9.so not found; T9 will be unavailable")
        set(CYIME_T9_TARGET "")
    endif()
else()
    pkg_check_modules(RIME REQUIRED IMPORTED_TARGET rime)
    set(CYIME_RIME_TARGET PkgConfig::RIME)
    set(CYIME_RIME_RPATH "")
    set(CYIME_T9_PLUGIN_DIR "")
    set(CYIME_T9_TARGET "")
endif()

add_executable(cyime-linux-engine
    engine/src/main.cpp
    engine/src/rime_engine.cpp
    engine/src/candidate_window.cpp
    engine/src/candidate_renderer.cpp
    engine/src/candidate_shell_gtk.cpp
    engine/src/config.cpp
    engine/src/logging.cpp
    engine/src/schemes.cpp
    engine/src/punctuation.cpp
    engine/src/wordbook.cpp
    engine/src/dictimport.cpp
    engine/src/learned_marks.cpp
    engine/src/backup.cpp
    engine/src/webdav.cpp
    engine/src/relay.cpp
    engine/src/relay_store.cpp
    engine/src/clipboard_history.cpp
    engine/src/clipboard_sync.cpp)
target_link_libraries(cyime-linux-engine
    PRIVATE PkgConfig::IBUS ${CYIME_RIME_TARGET} ${CYIME_T9_TARGET}
            PkgConfig::GTKMM PkgConfig::PANGOCAIRO
            PkgConfig::GIO PkgConfig::CRYPTO ${CMAKE_DL_LIBS})
target_compile_options(cyime-linux-engine PRIVATE -Wall -Wextra)

# 自造词角标需要读当前候选的 commit_count 并做逆查词典，走 librime 内部
# 接口。只给这一个源文件加 fork 源码的头文件，其它源文件仍用公开 API，
# 免得 <rime_api.h> 被整体换版本。运行时安装版引擎加载的是 fork 1.17。
set_source_files_properties(engine/src/learned_marks.cpp PROPERTIES
    INCLUDE_DIRECTORIES "${CMAKE_CURRENT_SOURCE_DIR}/../app/src/main/jni/librime/src")

# 「导出我学到的词」需要读 Rime 用户词库（LevelDB）的快照。
find_library(CYIME_LEVELDB_LIBRARY NAMES leveldb REQUIRED)
target_link_libraries(cyime-linux-engine PRIVATE ${CYIME_LEVELDB_LIBRARY})

if(CYIME_RIME_RPATH)
    # $ORIGIN keeps this correct regardless of the prefix the package is built
    # with (/usr for the .deb, /usr/local for a dev install): everything the
    # engine needs is installed next to the binary.
    set_target_properties(cyime-linux-engine PROPERTIES
        BUILD_RPATH "${CYIME_RIME_RPATH}"
        INSTALL_RPATH "$ORIGIN")
endif()

set(CYIME_ENGINE_EXEC
    "${CMAKE_INSTALL_FULL_LIBEXECDIR}/cyime-linux/cyime-linux-engine")
configure_file(
    engine/data/ibus/cyime-linux.xml.in
    "${CMAKE_CURRENT_BINARY_DIR}/cyime-linux.xml"
    @ONLY)

install(TARGETS cyime-linux-engine
        RUNTIME DESTINATION "${CMAKE_INSTALL_LIBEXECDIR}/cyime-linux")

# Bundle the fork's librime and the plugins next to the engine when building
# against the fork. The engine's INSTALL_RPATH points at this directory, and
# librime finds rime-plugins/ relative to its own location.
if(CYIME_RIME_FORK)
    install(DIRECTORY "${CYIME_RIME_FORK}/lib/"
            DESTINATION "${CMAKE_INSTALL_LIBEXECDIR}/cyime-linux"
            FILES_MATCHING
            PATTERN "librime.so*"
            PATTERN "librime-*.so")
    install(DIRECTORY "${CYIME_RIME_FORK}/lib/rime-plugins/"
            DESTINATION "${CMAKE_INSTALL_LIBEXECDIR}/cyime-linux/rime-plugins"
            FILES_MATCHING PATTERN "*.so")
    # onnxruntime is what librime-t9 links against for sentence scoring.
    install(DIRECTORY "${CYIME_RIME_FORK}/onnxruntime/lib/"
            DESTINATION "${CMAKE_INSTALL_LIBEXECDIR}/cyime-linux"
            FILES_MATCHING PATTERN "libonnxruntime.so*")
endif()
install(FILES "${CMAKE_CURRENT_BINARY_DIR}/cyime-linux.xml"
        DESTINATION "${CMAKE_INSTALL_DATADIR}/ibus/component")
install(DIRECTORY settings/
        DESTINATION "${CMAKE_INSTALL_DATADIR}/cyime-linux/settings")

# --- settings launcher, desktop entry and icon theme -------------------------

set(CYIME_SETTINGS_DIR "${CMAKE_INSTALL_FULL_DATADIR}/cyime-linux/settings")

configure_file(
    packaging/cyime-linux-settings.in
    "${CMAKE_CURRENT_BINARY_DIR}/cyime-linux-settings"
    @ONLY)
install(PROGRAMS "${CMAKE_CURRENT_BINARY_DIR}/cyime-linux-settings"
        DESTINATION "${CMAKE_INSTALL_BINDIR}")

configure_file(
    packaging/cyime-linux-settings.desktop.in
    "${CMAKE_CURRENT_BINARY_DIR}/cyime-linux-settings.desktop"
    @ONLY)
install(FILES "${CMAKE_CURRENT_BINARY_DIR}/cyime-linux-settings.desktop"
        DESTINATION "${CMAKE_INSTALL_DATADIR}/applications")

# --- floating toolbar -------------------------------------------------------
#
# 悬浮工具栏是一个独立的 GJS 进程，随桌面登录自动启动（/etc/xdg/autostart）。
# 是否显示由 config.json 的 toolbar.enabled 决定：开关关着时进程照常跑、窗口
# 隐藏，面板一改开关就能立刻出来，不必重新登录。
configure_file(
    packaging/cyime-linux-toolbar.in
    "${CMAKE_CURRENT_BINARY_DIR}/cyime-linux-toolbar"
    @ONLY)
install(PROGRAMS "${CMAKE_CURRENT_BINARY_DIR}/cyime-linux-toolbar"
        DESTINATION "${CMAKE_INSTALL_BINDIR}")

install(DIRECTORY toolbar/
        DESTINATION "${CMAKE_INSTALL_DATADIR}/cyime-linux/toolbar")

configure_file(
    packaging/cyime-linux-toolbar.desktop.in
    "${CMAKE_CURRENT_BINARY_DIR}/cyime-linux-toolbar.desktop"
    @ONLY)
# 桌面自启项是系统级的：Debian 的 /etc 不是 /usr/etc，用 GNUInstallDirs 只会装到
# <prefix>/etc/xdg（前缀是 /usr 时成了 /usr/etc/xdg），桌面根本不会读。这里写绝对
# 路径，DESTDIR 打包时照样会前缀到暂存目录里。
install(FILES "${CMAKE_CURRENT_BINARY_DIR}/cyime-linux-toolbar.desktop"
        DESTINATION "/etc/xdg/autostart")

# Register the icon in the hicolor theme under our own name. The .desktop file
# refers to `cyime-linux`, so every shell resolves the same artwork.
foreach(size 16 24 32 48 64 128 256 512)
    install(FILES "settings/icons/logo-${size}.png"
            DESTINATION "${CMAKE_INSTALL_DATADIR}/icons/hicolor/${size}x${size}/apps"
            RENAME cyime-linux.png)
endforeach()

# Scheme installer for upstream packages such as rime-ice. Kept as a script
# rather than a hard dependency: the distro's own dictionaries are enough to
# type, and this only adds optional schemes.
# CyIME's own rime schemes. The installer script looks for rime_chinese/ under
# <datadir>/cyime-linux/schemes, which is exactly where this lands.
install(DIRECTORY "${CMAKE_CURRENT_SOURCE_DIR}/../app/src/main/assets/rime_chinese"
                   "${CMAKE_CURRENT_SOURCE_DIR}/../app/src/main/assets/rime_japanese"
                   "${CMAKE_CURRENT_SOURCE_DIR}/../app/src/main/assets/rime_letters"
                   "${CMAKE_CURRENT_SOURCE_DIR}/../app/src/main/assets/cell_dictionaries"
        DESTINATION "${CMAKE_INSTALL_DATADIR}/cyime-linux/schemes")

install(PROGRAMS scripts/fetch-schemes.sh
        DESTINATION "${CMAKE_INSTALL_DATADIR}/cyime-linux/scripts")

install(FILES "${CMAKE_CURRENT_SOURCE_DIR}/../LICENSE"
        DESTINATION "${CMAKE_INSTALL_DATADIR}/doc/cyime-linux"
        RENAME LICENSE)
install(FILES docs/architecture.md docs/development.md
        DESTINATION "${CMAKE_INSTALL_DATADIR}/doc/cyime-linux")
