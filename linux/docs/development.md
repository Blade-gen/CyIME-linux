# CyIME-linux

CyIME 的非官方 Linux 移植。架构和里程碑见 [docs/architecture.md](docs/architecture.md)。

当前处于 **M3：Windows 对齐的 GJS 设置面板基础**。IBus 引擎、librime 输入、GTK3 候选窗和 GJS 设置面板都能运行；16 个导航项、Windows 图标几何、11 套配色预设和独立 CSS 已接入，下一步是打包与桌面安装。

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

## 卸载开发安装

```bash
linux/scripts/install-user.sh --uninstall
```

当前使用系统 `/usr/share/rime-data` 里的 `luna_pinyin` 方案验证引擎；后续会切换到 CyIME 自己的方案数据。

## 当前限制

- 候选窗只在 X11 下验证过；Wayland 定位还没做；
- 设置面板的 16 个导航项和主题页已对齐 Windows；键盘快捷键、词库、语音、互联等页面仍是占位或基础项，方案部署/词库管理还没做；
- 设置面板的深色/浅色和 11 套配色已接通设置面板与候选窗；候选注释的“内容/位置”目前部分生效，自造词角标和候选排列仅保存配置；
- 还没有 deb/rpm 打包；
- 仅用于开发验证，不是可日用版本。
