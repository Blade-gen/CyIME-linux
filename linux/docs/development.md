# CyIME-linux

CyIME 的非官方 Linux 移植。架构和里程碑见 [docs/architecture.md](docs/architecture.md)。

当前处于 **M7：对齐 Windows 版尚未移植的菜单功能**。M0–M6 已完成：IBus 引擎、librime 输入、
GTK3 候选窗、GJS 设置面板、`.deb` 打包、上游方案支持（雾凇拼音）和 WebDAV 剪贴板同步都能运行；
16 个导航项（其中「键盘与输入」「主题与定制」「布局与显示」「语言与输入方案」「剪贴板」有实际内容，其余为占位）、Windows 图标几何、11 套配色预设和独立 CSS 已接入。

M6 的同步协议参照 **Android 端**实现（同步码、加密信封、中转目录布局、序号规则逐字节对齐），
所以同一账号下手机与 Linux 端可以直接互通。设置面板的剪贴板页布局则对照**运行中的 Windows 版**
逐像素量取。后续上游 Windows 版发布相关更新后，按 Windows 的行为逐项对齐。

> [!WARNING]
> **开发机上的 `cyime-linux` 同时是用户在用的输入法。**
> `pkill -f` 这类模糊匹配、替换引擎二进制后不重启进程，都会让用户「打不出中文」。
> 动引擎或面板前先读[调试时不要动用户的输入法](#调试时不要动用户的输入法)。

## 构建依赖

目前需要 IBus、librime、GTK3/gtkmm 和 C++ 工具链：

```bash
sudo apt install build-essential cmake pkg-config libibus-1.0-dev \
  librime-dev librime-plugin-lua libgtkmm-3.0-dev libgtk-3-dev \
  gjs gir1.2-gtk-3.0
```

## 构建

```bash
cmake -S linux -B build
cmake --build build -j"$(nproc)"
```

## 自检

```bash
./build/cyime-linux-engine --selftest
# selftest commit: 你好
```

## 图形界面开发（无桌面 / 远程）

有桌面会话的话，直接 `gjs -m linux/settings/main.js` 就够了，不必折腾远程。下面这套是
给容器、CI 和无显示器的远程开发机准备的——不知道为什么有人偏要在这种环境里做像素级
视觉对齐，但是尊重：设置面板和候选窗都要真实 X 显示，没有桌面时就用 `dev-session.sh`
起一个虚拟桌面，再用浏览器或任意 VNC 客户端远程访问：

```bash
linux/scripts/dev-session.sh --panel   # Xvfb + openbox + x11vnc + noVNC + 设置面板
linux/scripts/dev-session.sh --status
linux/scripts/dev-session.sh --stop
```

- 浏览器：`http://127.0.0.1:6080/vnc.html`，点 Connect；加 `?resize=scale` 让画布自适应窗口；
- VNC 客户端：`vnc://127.0.0.1:5900`（TigerVNC、Remmina、RealVNC 等）；
- 截图：`DISPLAY=:99 scrot -o /tmp/settings.png`，比对人眼更快；
- 日志：`/tmp/cyime-linux-dev/logs/`（xvfb/openbox/x11vnc/websockify/panel）。

可调参数：`DISPLAY_NUM`（默认 `:99`）、`GEOMETRY`（默认 `1440x900`）、`VNC_PORT`
（`5900`）、`WEB_PORT`（`6080`）、`VNC_BIND`、`VNC_PASSWORD`。默认 VNC 只监听
127.0.0.1，由 noVNC 转发；跨机器访问用 SSH 隧道更安全：

```bash
ssh -L 6080:127.0.0.1:6080 user@dev-host   # 然后本地打开 127.0.0.1:6080
```

面板是 `gjs` 直接执行 `settings/main.js`，`main.js` 和 `style.css` 都只在启动时加载一次，
改完不会热更新，用 `--reload` 重启面板即可：

```bash
linux/scripts/dev-session.sh --reload
```

候选窗需要 IBus 会话：在同一个 `DISPLAY`
下启动 `ibus-daemon` 并注册 component，再用任意 GTK 输入框验证。

远程方案说明：VNC/noVNC 在容器里零依赖、只看 X 显示，适合本项目的 UI 迭代。CrossDesk
一类 WebRTC 远控需要自己的一套桌面会话和信令服务，还要在两端各跑一个 GUI，容器里没有
额外收益；确实要用时，把客户端装进同一容器、以 `DISPLAY=:99` 启动即可，它抓取的仍是
这个虚拟桌面。

## 悬浮工具栏

工具栏是独立进程，和设置面板一样用 gjs：

```bash
gjs -m linux/toolbar/main.js              # 前台跑，直接看 stderr
CYIME_TOOLBAR_DEBUG=1 gjs -m linux/toolbar/main.js   # 打印配置重载、指针事件
```

- 安装后由 `/etc/xdg/autostart/cyime-linux-toolbar.desktop` 随桌面登录启动；是否
  显示由 `config.json` 的 `toolbar.enabled` 决定，进程常驻、开关立即生效。
- 位置/停靠状态在 `~/.config/cyime-linux/toolbar-state.json`，删掉它回到默认
  位置（右下角）。
- 引擎写的 `~/.cache/cyime-linux/cursor.json` 用于「避开输入区域」，删掉无妨，
  下一次按键/光标更新会重新生成。
- GJS 1.80 的两个坑（写这块时踩过）：`Gdk.Event` 的字段要通过 `get_button()` /
  `get_root_coords()` 读（`event.button` 是 `undefined`）；剪贴板要用
  `Gtk.Clipboard.get(Gdk.Atom.intern('CLIPBOARD', false))`，没有
  `Gdk.SELECTION_CLIPBOARD` 常量。

## 开发安装

```bash
linux/scripts/install-user.sh
```

脚本会把引擎装到 `~/.local/libexec/cyime-linux/`，把 IBus component 装到
`~/.local/share/ibus/component/cyime-linux.xml`，并写入
`~/.config/environment.d/60-cyime-linux-ibus.conf`，让 IBus 在后续登录时扫描用户级
component 目录，并安装 GJS 设置面板和启动器。脚本最后会重启 IBus。

验证：

```bash
ibus list-engine | grep cyime-linux
```

如果当前会话里还看不到，先重新登录；或者临时用显式路径重启 IBus：

```bash
IBUS_COMPONENT_PATH="$HOME/.local/share/ibus/component:/usr/share/ibus/component" \
  ibus-daemon -drx
```

设置面板：

```bash
~/.local/bin/cyime-linux-settings
```

配置写在 `~/.config/cyime-linux/config.json`，引擎会监听并热重载。设置面板里的方案列表来自：

```bash
cyime-linux-engine --list-schemas
```

### 修改设置面板样式

设置面板的样式单独放在 [`linux/settings/style.css`](../settings/style.css)，不写在 JS 里。直接改这个文件，然后重新运行 `linux/scripts/install-user.sh`（或直接改安装后的
`~/.local/share/cyime-linux/settings/style.css`）即可。图标在
[`linux/settings/icons/`](../settings/icons/)：普通模式用原色 SVG，`icons/dark/` 是深色模式的浅色描边副本；导航、搜索、箭头和卡片图标都来自这里。

配色预设、显示模式以及候选窗颜色同步在 [`linux/settings/main.js`](settings/main.js) 的 `PRESETS` 表和 `themeCss()` 里；预设名称、顺序和色值按 Windows 版 11 套方案对齐。修改预设后运行安装脚本，设置面板和候选窗会一起更新。

Windows 版的完整设置面板是 1080×800，侧栏 236px、选中胶囊 202×42px、卡片圆角 **12px**、控件圆角 8px；Linux 端按这些尺寸对齐。圆角值来自 Windows 的 `styles.baml` 设计令牌（`CardCornerRadius = 12`、`ControlCornerRadius = 8`），此前按像素粗估写成 8px，已修正。

卡片行 hover 只用极淡的灰（浅色 `#fafafa`、深色 `#333333`），首尾行带 12px 圆角贴合卡片形状——GTK3 不裁剪子控件，方形 hover 会溢出圆角。

### 侧栏折叠

☰ 按钮在收起/展开之间切换，收起后是 64px 宽的图标栏：保留图标、隐藏文字，提示文字在「收起侧栏 / 展开侧栏」之间切换，图标中心与 ☰ 按钮中心都对齐到 32px。

折叠态用 `Gtk.PolicyType.EXTERNAL` 隐藏滚动条：既不画滑块，也不占布局宽度，滚轮仍可滚动；展开态恢复 `AUTOMATIC`。切换时窗口高度不变——`GtkScrolledWindow` 默认把子控件的最小高度当作自己的最小高度，两个滚动区都设了 `set_min_content_height(0)`，否则折叠会撑高窗口。

### 弹窗菜单

下拉框（`Gtk.ComboBoxText`）展开的菜单是独立的 `GtkMenu` 顶层窗口，**不继承设置窗口的背景**，所以深色模式下它默认仍然是浅色。主题 CSS 里显式覆盖了 `menu`、`.menu`、`combobox window.popup` 及其 `menuitem`、`separator`，让菜单背景用 Card、文字用 Text、选中项用 Selected，两种模式都跟随当前配色。

### 输入测试区

按 Windows 结构做成一张卡片：行标题 + 说明、与输入框同宽的分隔线、90px 高的多行输入框。输入框用 `Gtk.TextView`（`Gtk.Entry` 无法做出多行），背景 Inset、1px Line 边框、8px 圆角、内边距 12/8。Windows 该输入框不显示占位符，所以这里也不再画「在这里试打」。

## 输入方案（M5）

Rime 只接受一个 `shared_data_dir`（系统 `/usr/share/rime-data`），但解析文件时
**用户目录优先**。方案管理就建立在这条规则上：把方案文件放进
`~/.local/share/cyime-linux/rime/`，再用一份用户级 `default.yaml` 控制
`schema_list`，完全不改动系统目录。

### 引擎接口

| 命令 | 作用 |
|---|---|
| `--schemes` | 列出磁盘上所有方案，含 id、名称、来源（user/system）与是否启用 |
| `--list-schemas` | 列出 Rime 当前实际加载的方案（即 `schema_list`），会初始化 Rime |
| `--enabled-schemas` | 按 `default.yaml` 顺序输出已启用方案的 id，**不初始化 Rime**，可安全用于 UI |
| `--enable-schemes <id...>` | 重写用户 `default.yaml` 的 `schema_list`；不带参数则删除覆盖、回到系统默认 |

`--enable-schemes` 以**当前生效的** `default.yaml` 为模板，只替换
`schema_list` 块，因此方案自带的 `menu`、`key_bindings` 等设置会被保留。
`schema_list` 的第一项就是默认方案，所以顺序必须保持——设置面板用
`--enabled-schemas` 的顺序初始化，而不是按名称排序。

面板不调用 `--list-schemas`：它会初始化 Rime，刚装完新方案时要做词典编译，
能阻塞一分钟，界面会在这段时间里卡住。`--enabled-schemas` 只读文件，
毫秒级返回。

### 安装上游方案

```bash
linux/scripts/fetch-schemes.sh              # 交互确认后安装雾凇拼音
linux/scripts/fetch-schemes.sh --yes        # 跳过确认
linux/scripts/fetch-schemes.sh --upstream   # 追加 CyIME 自带方案
linux/scripts/fetch-schemes.sh --uninstall
```

### CyIME 自带方案

上游仓库在 `app/src/main/assets/` 下带了一整套方案，Linux 端直接复用：

| 目录 | 内容 |
|---|---|
| `rime_chinese` | 仓颉、速成、注音、九键、14 键、笔画、英文、双拼辅助码 |
| `rime_japanese` | 日语 26 键、九宫格、ローマ字 |
| `rime_letters` | 法德意西俄韩马来越南语 |

开发安装（`install-user.sh`）会把 `~/.local/share/cyime-linux/schemes` 软链到
仓库的 `app/src/main/assets`，避免每人复制 37 MB；打包安装则由 CMake 装到
`/usr/share/cyime-linux/schemes`。脚本两个位置都会找。

`--upstream` 从上面这些目录拷到用户 rime 目录，**不联网**；装过的文件会记在
`.cyime-scheme-upstream.files` 里，卸载时按清单精确删除，不会碰到用户自己加的文件。
雾凇已装时该模式跳过下载，整步是毫秒级。

上游把若干「只给别的方案查表用」的 schema 排除在方案列表外，规则抄在
`schemes.cpp` 的 `is_dependency_schema()`：`cyime_t9_english`、`cyime_k14_english`、
`melt_eng`、`radical_pinyin`、`stroke_phrase`、`cyime_aux_zrm`、`cyime_aux_flypy` 等。
它们仍会安装，但不出现在面板里。

脚本固定 tag 与 sha256（当前 `2026.06.30`），校验通过才解包；只复制运行
所需的目录（`cn_dicts`、`en_dicts`、`lua`、`opencc`、方案与词库文件），
跳过 `others/` 等示例与文档。安装约 17 MB 下载、50 MB 占盘。

`radical_pinyin` 必须保留：双拼方案用它做反查，去掉后每次构建都会告警。

首装后 Rime 会编译词典（约 1 分钟，`build/` 约 79 MB），期间切换引擎可能
超时，建完即恢复。

### 设置面板

「语言与输入方案」页：上方是当前方案下拉（只列已启用的），下方是全部已
安装方案的开关，启用的排在前面。切换开关会立即调用 `--enable-schemes`，
若关掉的正是当前方案，会自动切到列表首项。

页面末尾是「方案包」一节，只有一个条目「CyIME 内置方案」。

上游把雾凇拼音和其它方案视为同一个集合：`default.custom.yaml` 的
`schema_list` 第一项就是 `rime_ice`，仓颉/注音/九键都建立在它的词库上。
两者只是**获取方式**不同（雾凇要下载、其余随仓库提供），所以 UI 上不拆成
两个条目，而是一个按钮跑 `--yes --upstream` 全部装好。

行布局是「左侧文字块（标题 + 换行说明）+ 右侧按钮」，按钮 `valign=CENTER`
对齐整行。把按钮塞进标题行、说明再换行时，按钮会贴到上面去。

改这一页时两个 GTK3 坑：

- `makePage()` 已经 pack 了标题和副标题，重建页面只能清空自己那层 body
  容器，否则标题会被一起删掉，滚动区高度也会失配
- 初始渲染靠 `window.show_all()`，**重建时必须显式 `show_all()`**，
  否则新建的控件全部不可见，表现为内容区整片空白

### 图标生成

`linux/scripts/generate-icon.py` 是唯一的图标来源，输出 `logo.png` 与
8 档尺寸。改图形请改这个脚本并重跑，不要手改 PNG。

- 扁平单色、无渐变
- 180° 中心对称：下方箭头由上方箭头旋转得到，脚本末尾会做逐像素比对，
  不对称直接报错退出
- `TILE_SCALE` 控制方块在画布中的占比。面板上的同类图标四周都有透明留白，
  方块铺满画布会显得偏大；当前 0.70，和相邻应用图标视觉重量接近
- 圆角半径必须是整数：浮点半径会让四个角渲染不一致，直接破坏对称校验

### 窗口图标

设置窗口的面板/任务栏图标靠两件事：

- `WM_CLASS` 必须是 `cyime-linux-settings`（GJS 默认是 `gjs`），并在
  `.desktop` 里写对应的 `StartupWMClass`，否则面板无法把窗口关联到条目
- `_NET_WM_ICON` 必须真的写进去。用 `set_icon_list()` 传 16–128px 的一组；
  实测 512px 及以上的单张图标会被 GTK 丢弃，属性变成空，表现就是没有图标

## 候选窗代码结构

改候选窗外观只需要动 `candidate_renderer.cpp`（cairo + pango），不要碰外壳：

| 文件 | 改什么 |
|---|---|
| `candidate_model.h` | 内容/样式字段、命中矩形定义 |
| `candidate_renderer.cpp` | 圆角、内边距、字号、选中/悬停底色、翻页箭头 |
| `candidate_shell_gtk.cpp` | 弹窗定位、工作区翻转、指针转发 |
| `candidate_window.cpp` | 内容组装与重绘调度 |

HiDPI 注意：渲染层按 `scale_factor` 出设备像素图，外壳必须用
`cairo_surface_set_device_scale()` 把缩放告诉 GTK。换成 GdkPixbuf 会丢这条
信息，弹窗按逻辑像素 1:1 显示，视觉上大一倍。

## 调试时不要动用户的输入法

**这条是踩过两次的坑，改动任何与引擎进程相关的代码前先读一遍。**

这台机器上 `cyime-linux` 既是开发对象，也是用户日常打字在用的输入法。以下是
危险动作和正确做法：

| 危险做法 | 后果 | 正确做法 |
|---|---|---|
| `pkill -f cyime-linux-engine` 或 `pkill -f settings/main.js` | `pkill -f` 按整条命令行模糊匹配，会打中正在执行该命令的 shell 本身，甚至干掉用户的 `ibus-daemon`。已有一次因此把用户输入法弄没了 | 先列 pid 再精确 kill：`ps -eo pid,args \| grep -F <路径> \| grep -v grep \| awk '{print $1}' \| xargs -r kill` |
| 改完引擎二进制不重启引擎 | 旧进程还链着被替换掉的库（`/proc/<pid>/exe` 显示 `(deleted)`），表现为**切到输入法打不出中文** | 装完新二进制后 `ibus restart`，或 `pkill` 掉引擎让 ibus 按需拉起 |
| 在真实会话 `:0` 上跑测试、杀进程 | 直接影响用户正在用的桌面 | 测试用 `Xvfb :99` + `openbox`；只有确认要验证真机行为时才碰 `:0`，且只动自己起的进程 |
| 用 `spawn_sync` 跑部署（6.8 秒） | 面板卡死 | 异步 + marker 文件判完成，见 `setPairedPunctuation` |

**恢复用户输入法**（弄坏后照这个顺序做）：

```bash
export DISPLAY=:0
export DBUS_SESSION_BUS_ADDRESS=unix:path=/run/user/1000/bus
export XDG_RUNTIME_DIR=/run/user/1000

ibus engine cyime-linux          # 拉起引擎并切过去
ibus engine                      # 确认当前是 cyime-linux
pgrep -af cyime-linux-engine     # 确认进程在
```

若 `ibus engine` 报 `No global engine`，说明 ibus-daemon 还活着但没选引擎，
上面第一条就能修好；若连 daemon 都没了，`ibus-daemon -drx` 再重复一遍。

**关键判据**：跑在 `:0` 上的那个引擎进程是**用户的**，任何改动都要以「它最终
必须是新二进制且在运行」收尾，而不是以「测试通过」收尾。每次收工前用
`ls -l /proc/<pid>/exe` 确认没有 `(deleted)` 标记。

## 打包

### 目录布局

CMake 的安装规则覆盖了完整的系统布局（以 `/usr` 前缀为例）：

```text
/usr/libexec/cyime-linux/cyime-linux-engine   引擎
/usr/share/ibus/component/cyime-linux.xml     IBus 组件
/usr/bin/cyime-linux-settings                 设置面板启动器
/usr/share/cyime-linux/settings/              GJS 面板、CSS、图标
/usr/share/applications/cyime-linux-settings.desktop
/usr/share/icons/hicolor/<size>/apps/cyime-linux.png
/usr/share/doc/cyime-linux/                   LICENSE 与文档
```

图标安装到 hicolor 主题并按 `cyime-linux` 命名，`.desktop` 里写的是
`Icon=cyime-linux` 而不是绝对路径——这样任务栏、应用菜单和桌面快捷方式
都能解析到同一份图标。尺寸包含 16/24/32/48/64/128/256/512。

### 构建 deb

```bash
linux/packaging/build-deb.sh [输出目录]
# 默认输出到 build/packages/cyime-linux_<version>_<arch>.deb
```

脚本会重新配置并编译，然后用 `DESTDIR` 暂存到临时目录，写入
`DEBIAN/control` 与 `postinst`/`postrm`，最后调用 `dpkg-deb`。
`postinst` 会刷新图标缓存、desktop 数据库和 IBus 组件缓存。

依赖声明同时覆盖两个发行版代际：

```text
librime1 | librime1t64
libgtkmm-3.0-1v5 | libgtkmm-3.0-1t64
libgtk-3-0 | libgtk-3-0t64
libglibmm-2.4-1v5 | libglibmm-2.4-1t64
```

Debian 12 用改名前的包名，Debian 13 / Ubuntu 24.04 起是 `t64` 后缀，
用 `|` 备选项让同一个 `.deb` 两边都能装。

### 安装后的启用步骤

```bash
sudo dpkg -i cyime-linux_<version>_<arch>.deb
sudo apt install -f          # 补齐依赖
ibus-daemon -drx             # 或重新登录
ibus list-engine | grep cyime-linux
```

然后在输入法设置里添加「CyIME Linux」，用 `Super+Space` 切换。

## 日志与排错

引擎把日志写到：

```text
~/.local/share/cyime-linux/logs/cyime-linux-engine.log
```

同时保留 stderr 输出，`ibus-daemon -v` 或 `journalctl` 也能看到。
日志文件超过 512 KiB 时会截断到最近约 2000 行，保留崩溃前的上下文。
每行格式为 `日期 时间 级别 消息`，级别为 `INFO` / `WARN` / `ERROR`。

常见问题：

| 现象 | 排查 |
|---|---|
| `ibus list-engine` 看不到 cyime-linux | 确认组件 XML 已安装、`IBUS_COMPONENT_PATH` 包含用户目录，然后重启 ibus-daemon |
| 切到引擎但打不出字 | 看日志是否有 `librime failed to initialise`；检查 `~/.local/share/cyime-linux/rime/` 权限 |
| 打拼音但候选窗不出现 | 确认在 X11 会话（Wayland 暂不支持绝对定位），日志里应有 `starting` |
| 日志里反复出现 `userdb LOCK` | 同时跑了多个引擎实例或命令行工具，属于锁竞争，通常无害 |
| 设置面板打不开 | 运行 `cyime-linux-settings` 看 stderr；缺 `gjs` 时启动器会直接报错并给出安装提示 |

日志目录本身也被 Rime 复用（`rime.*.log`），排查输入方案问题时可一并查看。

## 卸载开发安装

```bash
linux/scripts/install-user.sh --uninstall
```

当前使用系统 `/usr/share/rime-data` 里的 `luna_pinyin` 方案验证引擎；后续会切换到 CyIME 自己的方案数据。

## 剪贴板同步（M6）

复制的文字同步到 WebDAV，手机（Android 版）和这台电脑共用同一份。默认关闭。

### 两种协议

设置面板的「同步码」决定了用哪一套。**与手机、Windows 端互通要用同步码模式**：

| 模式 | 远端路径 | 加密 | 互通 |
|---|---|---|---|
| 同步码（relay v1） | `{地址}/CyIME-Sync/<组>/clip/<设备>.cyr` | AES-256-GCM，网盘上只有密文 | 手机、Windows、Linux |
| 明文 | `{地址}/{文件夹}/clipboard/current.json` | 无 | 仅本实现 |

同步码长这样，在手机「剪贴板同步」里点「显示同步码」得到：

```text
cyime://relay?v=1&g=<组UUID>&k=<32字节密钥 base64url>&u=<WebDAV 地址>
```

粘贴进设置面板点「导入」即可，等价于手机的「扫码连接」。relay 模式的关键约束：

- 每台设备**只写自己那一个** `.cyr`，读别人的；设备 id 首次使用时随机生成并固定下来；
- 文件名和内容都绑定组与设备 id（GCM 的 AAD 是 `"CYR1\n<组>\n<设备>"`），改名或换组都解不开；
- 条目上限 64 KiB；`stamp` 是毫秒序号，本机复制取当前时间但不低于已见的最大值，
  收到的条目沿用发送方的序号，靠它判新旧，不会来回推；
- 明文模式是早期实现，字段格式与 Android 的 `Profile` 一致，但手机端界面不提供这个路径。

### 账号存放

账号不进 `config.json`（那个文件由设置面板整份重写），单独放在：

```text
~/.config/cyime-linux/webdav.json   权限 0600
```

```json
{"mode":"relay","enabled":true,"url":"https://dav.jianguoyun.com/dav/",
 "user":"登录邮箱","password":"应用密码","group_id":"…","relay_key":"…",
 "device_id":"…","folder":"CyIME","pull_seconds":5}
```

坚果云的密码要在网页「安全选项 → 第三方应用管理」生成**应用密码**，不是登录密码。

### 实现要点

传输层是 GIO 的 `GSocketClient`（TLS 由 glib-networking 提供），手写 HTTP/1.1 与 PROPFIND 解析，
**不依赖 libsoup / curl**；JSON 用已有的 nlohmann/json，AES-GCM 用 libcrypto（`libssl-dev` 只在构建时需要）。

| 文件 | 职责 |
|---|---|
| `engine/src/webdav.cpp` | MKCOL / PROPFIND / PUT / GET，路径分段编码 |
| `engine/src/relay.cpp` | 同步码解析、AES-256-GCM 封装、.cyr 列表解析 |
| `engine/src/relay_store.cpp` | `CyIME-Sync/<组>/clip/` 的读写 |
| `engine/src/clipboard_history.cpp` | 本地历史存储 |
| `engine/src/clipboard_sync.cpp` | 轮询、push/pull、去重 |

两个容易踩的点，改这块时注意：

- **relay 路径不经过「文件夹」**。手机端从 WebDAV 地址直接拼 `CyIME-Sync`，
  所以即使备份文件夹填了 `CyIME`，relay 仍在 `{地址}/CyIME-Sync/...`；
  用 `WebDavClient::put()` 会把 folder 再拼一次，必须走 `request()` 传绝对 URL。
- **线程模型**：GTK 不是线程安全的，剪贴板读写只在主循环（700 ms 轮询），网络全在工作线程，
  拉取结果经 `Glib::Dispatcher` 回主循环。去重靠 `applied_hash_`（刚从远端写进来的内容）
  和 `last_seen_hash_`，两者都必须在同一把锁内更新，否则同一内容会被反复推送。

### 剪贴板历史

与同步独立开关，默认关闭，记录本机复制（以及从对端收到）的文字：

```text
~/.local/share/cyime-linux/clipboard-history.json   权限 0600
```

- 数量上限 50–1000（默认 300），保留 7/30/90 天或永久（默认 30 天）；
- **同步来的文字另有上限**（默认 100 条）：`source` 不是 `local` 的条目单独计数，
  超出时只裁最旧的远端条目，本机复制的不会被挤掉；
- 固定（pin）的条目不计入过期，也不会被「清空未固定」删掉，但仍占数量上限；
- 重复内容只保留一条，再复制会移到最前而不是新增；
- 设置面板的列表支持搜索、只看已固定、点行复制回剪贴板，勾选后可批量删除。

### 验证

```bash
# 连接测试（账号不对会打印坚果云的 401 提示）
cyime-linux-engine --webdav-test

# 导入同步码（等价于手机扫码）
cyime-linux-engine --relay-import "cyime://relay?v=1&g=…&k=…&u=…"

# 加解密与同步码往返自检，不联网
cyime-linux-engine --relay-selftest

# 明文模式的单次推送/拉取
cyime-linux-engine --clipboard-push "测试内容"
cyime-linux-engine --clipboard-pull

# 历史
cyime-linux-engine --clipboard-history settings
cyime-linux-engine --clipboard-history set-settings <0|1> <上限> <天数> [远端上限]
cyime-linux-engine --clipboard-history list [搜索词] [只看固定]
cyime-linux-engine --clipboard-history record <文字> [来源]
cyime-linux-engine --clipboard-history pin <hash> [0|1]
cyime-linux-engine --clipboard-history remove <hash>
cyime-linux-engine --clipboard-history remove-many <hash...>
cyime-linux-engine --clipboard-history clear
```

仓库里带一个最小 WebDAV 服务器，没有网盘账号时也能联调（支持 PROPFIND/GET/PUT/MKCOL/DELETE，可选 Basic 认证）：

```bash
python3 tools/webdav-devserver.py --root /tmp/cyime-dav --port 8080
python3 tools/webdav-devserver.py --root /tmp/cyime-dav --port 8081 \
  --user testuser --password testpass
```

## 词库管理（我的短语 / 内置词库 / 扩展词库）

```bash
# 当前状态：短语列表 + 19 个内置词库（名称/分类/词数/是否启用），不初始化 Rime
cyime-linux-engine --dictionary status

# 参数是 JSON 文件（面板写到 ~/.cache/cyime-linux/dict-phrases.json / dict-builtins.json）
cyime-linux-engine --dictionary set-phrases /path/phrases.json
cyime-linux-engine --dictionary set-builtins /path/builtins.json

# 扩展词库（第 3 阶段）
cyime-linux-engine --dictionary import /path/my_words.txt      # txt / dict.yaml / json / scel / dctx / zip
cyime-linux-engine --dictionary select-import <id> <0|1>
cyime-linux-engine --dictionary remove-import <id>             # 已应用的先取消勾选并 apply
cyime-linux-engine --dictionary apply                          # 应用勾选、部署、写 reload 标记
cyime-linux-engine --dictionary export-learned /path/learned.txt

# 我的短语文本导入/导出：每行 编码<Tab>短语，最多 1,000 条
cyime-linux-engine --dictionary import-phrases /path/phrases.txt
cyime-linux-engine --dictionary export-phrases /path/phrases.txt
```

- 短语数据在 `~/.local/share/cyime-linux/rime/cyime_phrases.txt`（Rime table：
  `词汇<Tab>编码[<Tab>权重]`），不是 rime-ice 模板自带的 `custom_phrase.txt`（里面有示例短语）。
  内置词库启用状态在 `~/.local/share/cyime-linux/cyime-builtins.json`；词库资产安装在
  `/usr/share/cyime-linux/schemes/cell_dictionaries/`（CMake 已包含；dev 机手动更新可
  `sudo cp -a app/src/main/assets/cell_dictionaries /usr/share/cyime-linux/schemes/`）。
- 两套机制都是给使用 `cyime` 主词典的方案写 `<schema>.custom.yaml` 受管块：
  自定义短语注入 `table_translator@custom_phrase`（`user_dict: cyime_phrases`），内置词库用
  `translator/packs/+: ["user_cyime_builtin_cells"]` + 一个 `import_tables` 的 pack 文件。
- 我的短语导入是严格校验后合并（按词+编码去重，保留已有权重，新词不带权重），任何一行
  格式有误或合并后超过 1000 条都整批拒绝、不写文件；`import-phrases` 成功后会部署并热重载，
  `export-phrases` 只读不部署。面板「导入与导出」区块的 UI 文本与 Windows 对齐。
- 导入词库的规范化词表在 `~/.local/share/cyime-linux/dictionaries/cell_local_<sha>.dict.yaml`，
  状态在 `~/.local/share/cyime-linux/dictionaries.json`（imports / selected / applied）。
  apply 把它们和启用的内置词库一起放进同一个 `user_cyime_builtin_cells` pack；第一次 apply 会
  顺手写 `cyime-builtins.json` 并把 `cyime.dict.yaml` 里的 `cell_builtin_arknights` 摘掉。
  `export-learned` 复制 `cyime.userdb` 的 LevelDB 快照来读（`rime::UserDbValue::Unpack`），
  输出 `词<TAB>拼音<TAB>次数` 的 UTF-8 文本；构建因此链接 `libleveldb`。
- **一定要用安装版引擎跑 `--dictionary apply/set-*`**：
  `/usr/libexec/cyime-linux/cyime-linux-engine`。构建目录的 `build/cyime-linux-engine` 链接系统
  librime 1.10，安装版用 `/usr/libexec/cyime-linux/librime.so.1`（1.17）；用构建版部署后运行中的
  引擎会报 `Error loading prism for dictionary 'cyime'`。改了引擎源码先
  `./linux/scripts/install-engine.sh build`，再部署。
- **热重载坑**：`--dictionary set-*` 自己调用 `RimeEngine::initialize()` 做一次完整部署（不要再
  调 `redeploy()`，会重复一遍）；部署完写 `~/.cache/cyime-linux/rime-reload`。运行中的引擎在
  组码清空后调用 `reopen_for_redeploy()`（finalize → setup/initialize → 重建 session → 切回原
  方案）。只 `select_schema` 同一个 id 不会生效：librime ConfigComponent 会缓存已编译的 schema。
  详见[架构文档「词库管理」的实现要点 / 坑](architecture.md#8-词库管理)。
- 调 UI：`CYIME_START_PAGE=dictionary cyime-linux-settings`。在 Xvfb :99 上单独起面板要用
  `dbus-run-session -- gjs -m <main.js>` 隔离 Gtk.Application 单实例，否则会被转发给真实桌面上
  已开的面板；测试期间面板调用引擎改的是真实用户目录，验证后要还原 `cyime_phrases.txt`、
  `*.custom.yaml`、`cyime.dict.yaml`、`cyime-builtins.json`、`dictionaries.json` 和
  `dictionaries/`、`cell_local_*.dict.yaml` 并重新部署。

## 备份与恢复

```bash
cyime-linux-engine --backup export /tmp/cyime-backup.zip 0   # 仅配置 + 我的短语
cyime-linux-engine --backup export /tmp/cyime-backup.zip 1   # 加个人词库与学习数据
cyime-linux-engine --backup restore /tmp/cyime-backup.zip
```

- 备份包是 ZIP：`cyime_backup/manifest.json`、`config.json`、`rime/cyime_phrases.txt`；
  个人数据另含 `dictionaries.json` + `dictionaries/`、`cyime-builtins.json`、
  `rime/userdb/<全部 *.userdb>/`。不含剪贴板、模型、WebDAV 凭据。
- 恢复前会自动写 `~/.local/share/cyime-linux/backups/before-restore-*.zip`。
  配置和短语按备份替换；userdb、扩展词库、内置词库开关与本机合并。同一份备份恢复两次
  会让学习次数相加（测试时注意还原 userdb；可把 before-restore 解出来拷回）。
- 恢复流程会 reconcile + 部署（安装版引擎）+ reload 标记；`--backup export/restore` 中只有
  restore 会部署。必须用安装版 `/usr/libexec/cyime-linux/cyime-linux-engine`，不要用
  `build/cyime-linux-engine`（ABI 与安装版不同，部署后会 prism 加载失败）。
- 面板「备份与恢复」页的「包含个人词库与学习数据」存 `config.json` 的
  `backup.include_personal`（默认 true）。
  其余文案与 Windows 页面对齐；「学习管理」目前跳到智能联想占位页，云备份未接入。

## 当前限制

- 候选窗只在 X11 下验证过；Wayland 定位还没做；
- 设置面板的 16 个导航项已对齐 Windows，但只有「键盘与输入」「主题与定制」「布局与显示」「语言与输入方案」「剪贴板」「词库管理（我的短语、内置词库、扩展词库导入/应用/学习词导出）」有实际内容；在线词库、候选管理、快捷键、联想、语音、工具栏、互联等页面或功能仍是占位，逐项清单见[架构文档的 M7 功能清单](architecture.md#m7-功能清单)；
- 设置面板的深色/浅色和 11 套配色已接通设置面板与候选窗；候选注释的“内容/位置”目前部分生效，候选排列仅保存配置；自造词角标已实现（用户词典 `commit_count > 0` 的整词、两字以上且基础词典里没有的候选，右上角小铅笔；关掉只是不画）；
- 剪贴板只同步纯文本，图片和文件类型的剪贴板内容都没做；
- 剪贴板历史只在引擎运行时记录，引擎没跑时复制的内容不会进历史；
- 仅用于开发验证，不是可日用版本。

### 剪贴板页相对 Windows 版的已知差距

这些是照着运行中的 Windows 版逐项比对后剩下的，等上游 Windows 版更新后再对齐：

| 差距 | 说明 |
|---|---|
| 工具栏剪贴板按钮 | Windows 有「Windows 剪贴板 / CyIME 浮窗」两种打开方式，Linux 端随工具栏功能一起做 |
| 手机与电脑区块 | Windows 有「同步当前剪贴板 + 连接设置」，Linux 端随手机互联功能一起做 |
| 图片与文件 | Windows 支持图片类剪贴板条目，Linux 端只同步纯文本 |
| 固定条目样式 | Windows 的固定条目在列表里有独立视觉标记，Linux 端目前只在元信息里写「已固定」 |
