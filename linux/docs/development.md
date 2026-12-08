# CyIME-linux

CyIME 的非官方 Linux 移植。架构和里程碑见 [docs/architecture.md](docs/architecture.md)。

当前处于 **M2：GTK3 候选窗基础**。IBus 引擎能处理按键并上屏，X11 下候选窗支持定位、翻页和鼠标点选；GJS 设置面板还没接入。

## 构建依赖

目前需要 IBus、librime、GTK3/gtkmm 和 C++ 工具链：

```bash
sudo apt install build-essential cmake pkg-config libibus-1.0-dev \
  librime-dev librime-plugin-lua libgtkmm-3.0-dev libgtk-3-dev
```

后续 GJS 设置面板还会需要 `gjs`、`gir1.2-gtk-3.0` 等。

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
component 目录。脚本最后会重启 IBus。

验证：

```bash
ibus list-engine | grep cyime-linux
```

如果当前会话里还看不到，先重新登录；或者临时用显式路径重启 IBus：

```bash
IBUS_COMPONENT_PATH="$HOME/.local/share/ibus/component:/usr/share/ibus/component" \
  ibus-daemon -drx
```

## 卸载开发安装

```bash
linux/scripts/install-user.sh --uninstall
```

当前使用系统 `/usr/share/rime-data` 里的 `luna_pinyin` 方案验证引擎；后续会切换到 CyIME 自己的方案数据。

## 当前限制

- 候选窗只在 X11 下验证过；Wayland 定位还没做；
- 设置面板还没有接；
- 还没有 deb/rpm 打包；
- 仅用于开发验证，不是可日用版本。
