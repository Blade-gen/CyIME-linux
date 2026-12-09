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

Windows 版的完整设置面板是 1080×800，侧栏 236px、选中胶囊 202×42px、卡片圆角 8px；Linux 端按这些尺寸对齐。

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
