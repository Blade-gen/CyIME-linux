<h1 align="center">CyIME-linux</h1>

<p align="center">
  CyIME 的非官方 Linux 移植 · 开发中
</p>

<p align="center">
  <a href="README.en.md">English</a> · <a href="README.zh-TW.md">繁體中文</a>
</p>

> [!WARNING]
> **这不是 CyIME 官方仓库，也不是官方发布的 Linux 版。**
>
> 本仓库由社区维护，与 [Cyletix](https://github.com/Cyletix) 及 CyIME 官方没有任何隶属或背书关系。仓库已公开并提供首个开发预览版（见 [Releases](https://github.com/Blade-gen/CyIME-linux/releases)），但**仍是开发中的早期状态**：功能不完整、接口可能变化，不建议当作日常输入法使用。版本号是本仓库自己的，与官方 Android 版无关。
>
> 官方 CyIME 只有 Android 版，发布在 [Cyletix/CyIME](https://github.com/Cyletix/CyIME)。本仓库的代码、构建产物和问题反馈都与官方无关，请不要把这里的问题算到 CyIME 作者头上，也不要把这里的任何东西当成官方发布。

## 这个仓库是什么

CyIME-linux 的目标是把 CyIME 的输入体验带到 Linux 桌面。目前仓库基于上游快照初始化，已完成 Linux 端架构设计（IBus + GTK3，设置面板用 GJS），M0–M4 已接通：IBus 引擎、librime 基础输入、GTK3 候选窗、与 Windows 版对齐的 GJS 设置面板，以及 `.deb` 打包与日志。

- **上游**：[Cyletix/CyIME](https://github.com/Cyletix/CyIME)（Android，GPL-3.0）
- **基线**：上游 `main` 分支提交 [`1da5128`](https://github.com/Cyletix/CyIME/commit/1da5128d7bd0cacd2427d52181df7013f62010cd)（2026-12-05）
- **历史**：保留上游完整 Git 历史，便于追溯版权与后续同步；本仓库是独立仓库，不是 GitHub fork
- **许可证**：[GPL-3.0](LICENSE)，上游版权归 Cyletix 及贡献者所有；本仓库的修改同样按 GPL-3.0 发布

## 与上游的区别

目前新增了 Linux 架构/开发文档、M0 空引擎、M1 librime 基础输入、M2 GTK3 候选窗、M3 GJS 设置面板和 M4 打包/日志，上游 Android 代码未改。随着移植推进，会在这里持续列出差异。对外发布时保证：

- 使用独立的项目名和包名，不复用 `com.cyletix.cyime`；
- 使用自己的版本号，不复用官方版本号；
- 在发布说明中写明“基于 CyIME 的修改版”以及具体改动；
- 不冒充官方，不删除或弱化本页的非官方声明。

## 状态

- [x] 仓库初始化（上游快照 + 完整历史）
- [x] Linux 端架构与技术选型（[IBus + GTK3 / GJS](linux/docs/architecture.md)）
- [x] M0 IBus 空引擎骨架（可注册、可切换）
- [x] M1 librime 接入 / 按键与上屏（基础）
- [x] M2 GTK3 候选窗（X11 基础：定位、翻页、鼠标点选）
- [x] M3 GJS 设置面板（Windows 对齐菜单/图标/11 套配色/独立 CSS）
- [x] M4 打包（.deb）、日志与错误提示、发布流程
- [x] M5 上游输入方案：雾凇拼音（rime-ice）与内置方案集
- [x] M6 剪贴板同步与 WebDAV（同步协议参照 Android 端实现，同一账号与手机互通）
- [ ] M7 对齐 Windows 版尚未移植的菜单功能（逐项清单见[架构文档](linux/docs/architecture.md#m7-功能清单)）
- [ ] M8 Wayland 候选窗后端

> [!NOTE]
> M6 的同步格式（同步码 `cyime://relay`、`CyIME-Sync/<组>/clip/<设备>.cyr`、
> AES-256-GCM 信封、序号规则）是**参照 Android 端实现**的，字段与加密方式逐字节对齐，
> 所以网盘上只有密文，且手机、Windows 端与 Linux 端填同一个账号即可互通。
> 设置面板的界面布局则对照**运行中的 Windows 版**逐像素量取。
>
> **Android 端是功能最完整的一侧**（语音、手写、OCR、字幕、整句模型等都只在那边）。
> Linux 端之所以逐项对齐 **Windows 版**，是因为 Windows 版是桌面端，交互形态与
> Linux 最接近——键盘、鼠标、多窗口、系统级输入法框架都能一一对应；Android 那套
> 触屏与移动端假设搬不过来。对齐的目标是 Windows 版，不代表它是功能最多的一端。
> 已知差距见 [开发文档的「当前限制」](linux/docs/development.md#当前限制)。

> [!NOTE]
> v0.1.0 有一个已知打包问题（v0.1.1 已修复）：`.deb` 的数据依赖写错（声明成了只有文档的
> `librime-data`），在没有词库的机器上装完会打不出字且不报错。修法与影响见
> [架构文档的 M4 遗留问题](linux/docs/architecture.md#m4-遗留问题)。

移植期间的讨论和进度只在本仓库进行。公开后问题请提到本仓库的 Issues，不要提到上游。

## 上游 CyIME（Android）

上游项目、功能、下载与许可证请见 [Cyletix/CyIME](https://github.com/Cyletix/CyIME)。
