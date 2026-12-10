cmake_minimum_required(VERSION 3.16)
project(cyime_linux VERSION 0.1.2 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_EXPORT_COMPILE_COMMANDS ON)

include(GNUInstallDirs)

find_package(PkgConfig REQUIRED)
pkg_check_modules(IBUS REQUIRED IMPORTED_TARGET ibus-1.0)
pkg_check_modules(RIME REQUIRED IMPORTED_TARGET rime)
pkg_check_modules(GTKMM REQUIRED IMPORTED_TARGET gtkmm-3.0)
pkg_check_modules(PANGOCAIRO REQUIRED IMPORTED_TARGET pangocairo)
# GIO supplies the socket and TLS client used by the WebDAV transport, so the
# clipboard sync needs no libsoup/curl dependency. glib-networking provides the
# TLS backend at runtime.
pkg_check_modules(GIO REQUIRED IMPORTED_TARGET gio-2.0)
# AES-256-GCM for the encrypted relay files; libcrypto ships with the base system
# (libssl3 is pulled in by curl and friends), only the headers are a build dep.
pkg_check_modules(CRYPTO REQUIRED IMPORTED_TARGET libcrypto)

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
    engine/src/webdav.cpp
    engine/src/relay.cpp
    engine/src/relay_store.cpp
    engine/src/clipboard_history.cpp
    engine/src/clipboard_sync.cpp)
target_link_libraries(cyime-linux-engine
    PRIVATE PkgConfig::IBUS PkgConfig::RIME PkgConfig::GTKMM PkgConfig::PANGOCAIRO
            PkgConfig::GIO PkgConfig::CRYPTO)
target_compile_options(cyime-linux-engine PRIVATE -Wall -Wextra)

set(CYIME_ENGINE_EXEC
    "${CMAKE_INSTALL_FULL_LIBEXECDIR}/cyime-linux/cyime-linux-engine")
configure_file(
    engine/data/ibus/cyime-linux.xml.in
    "${CMAKE_CURRENT_BINARY_DIR}/cyime-linux.xml"
    @ONLY)

install(TARGETS cyime-linux-engine
        RUNTIME DESTINATION "${CMAKE_INSTALL_LIBEXECDIR}/cyime-linux")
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
        DESTINATION "${CMAKE_INSTALL_DATADIR}/cyime-linux/schemes")

install(PROGRAMS scripts/fetch-schemes.sh
        DESTINATION "${CMAKE_INSTALL_DATADIR}/cyime-linux/scripts")

install(FILES "${CMAKE_CURRENT_SOURCE_DIR}/../LICENSE"
        DESTINATION "${CMAKE_INSTALL_DATADIR}/doc/cyime-linux"
        RENAME LICENSE)
install(FILES docs/architecture.md docs/development.md
        DESTINATION "${CMAKE_INSTALL_DATADIR}/doc/cyime-linux")
