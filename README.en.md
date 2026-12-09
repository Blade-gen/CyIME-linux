<h1 align="center">CyIME-linux</h1>

<p align="center">
  Unofficial Linux port of CyIME · work in progress
</p>

<p align="center">
  <a href="README.md">简体中文</a> · <a href="README.zh-TW.md">繁體中文</a>
</p>

> [!WARNING]
> **This is not the official CyIME repository and not an official Linux release.**
>
> CyIME-linux is maintained by the community and is not affiliated with, or endorsed by, [Cyletix](https://github.com/Cyletix) or the CyIME project. The repository is public and ships a first developer preview (see [Releases](https://github.com/Blade-gen/CyIME-linux/releases)), but it is **still early in development**: features are incomplete and interfaces may change. Do not use it as a daily input method yet. The version numbers are this repository's own and unrelated to the official Android app.
>
> The official CyIME is an Android input method published at [Cyletix/CyIME](https://github.com/Cyletix/CyIME). Bugs and questions about this repository do not belong upstream.

## What is this repository?

The goal is to bring CyIME's input experience to the Linux desktop. The repository is initialised from an upstream snapshot and the Linux architecture is documented ([IBus + GTK3, settings in GJS](linux/docs/architecture.md)), and the M0 empty-engine skeleton, basic M1 librime input, the M2 GTK3 candidate window, the M3 GJS settings panel and M4 packaging are working; the settings panel now mirrors the Windows 16-item menu, icon geometry and 11 color presets, with standalone CSS in `linux/settings/style.css`; packaging is next.

- **Upstream**: [Cyletix/CyIME](https://github.com/Cyletix/CyIME) (Android, GPL-3.0)
- **Baseline**: upstream `main` at [`1da5128`](https://github.com/Cyletix/CyIME/commit/1da5128d7bd0cacd2427d52181df7013f62010cd) (2026-12-05)
- **History**: the full upstream Git history is preserved for attribution and future syncing. This is an independent repository, not a GitHub fork.
- **License**: [GPL-3.0](LICENSE). Copyright in the upstream code belongs to Cyletix and contributors; modifications here are released under the same license.

## Differences from upstream

The Linux architecture/development docs, the M0 empty-engine skeleton, basic M1 librime input, the M2 GTK3 candidate window and the M3 GJS settings panel have been added; the upstream Android code is unchanged. Any future release will use an independent project name and package name (not `com.cyletix.cyime`), its own version numbers, and will state that it is a modified version based on CyIME, listing the changes.

## Status

- [x] Repository initialised (upstream snapshot + full history)
- [x] Linux architecture and technical choices ([IBus + GTK3 / GJS](linux/docs/architecture.md))
- [x] M0 IBus empty-engine skeleton (registers and switches)
- [x] M1 librime integration / basic key handling and commit
- [x] M2 GTK3 candidate window (X11 basics: positioning, paging, mouse selection)
- [x] M3 GJS settings panel (Windows-aligned menu/icons/11 presets/standalone CSS)
- [x] M4 Packaging (.deb), logging and release process
- [x] M5 Upstream input schemas: rime-ice (雾凇拼音) and the bundled set
- [ ] M6 Clipboard sync over WebDAV
- [ ] M7 Align the remaining Windows settings pages
- [ ] M8 Wayland candidate window backend

## Upstream CyIME (Android)

See [Cyletix/CyIME](https://github.com/Cyletix/CyIME) for the upstream project, its features, downloads and licence.
