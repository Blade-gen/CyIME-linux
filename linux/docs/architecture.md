# CyIME-linux 架构

> 状态：M0–M6 已完成，候选窗已按「渲染层 / 窗口外壳」分层。IBus 引擎、librime 输入、cairo 渲染的候选窗、GJS 设置面板、`.deb` 打包、方案管理与 WebDAV 剪贴板同步均可运行。M7 正逐项对齐，词库管理的前两阶段（我的短语、内置词库开关）已实现；候选窗换 XCB 外壳、设置面板迁 GTK4 排在 M9。
>
> 本项目是 CyIME 的**非官方 Linux 移植**，与 Cyletix 及 CyIME 官方无关。命名、包名、版本号和许可证要求见 [README](../../README.md)。

## 1. 目标与边界

目标是把 CyIME 的输入体验带到 Linux 桌面：IBus 输入法框架、librime 引擎、GTK3 设置面板与候选窗，尽量复用 CyIME 的词库、方案和交互习惯。

首版明确不做：

- 不追求 Android 全功能对齐（语音、手写、OCR、字幕等后置）；
- 不做 Fcitx5 前端（引擎层保持可移植，但首版只接 IBus）；
- 不做模拟按键、不注入其他进程；
- 不引入云服务、账号或遥测；默认完全离线；
- 不改上游 Android 代码，Linux 代码集中在 `linux/`，方便同步上游。

许可证遵循 GPL-3.0。发布时使用独立的应用名、包名和版本号，不复用 `com.cyletix.cyime` 和官方版本号，并在发布说明中列出与上游的差异。

## 2. 决策摘要

| 项目 | 决策 |
|---|---|
| 输入法框架 | IBus 1.5（D-Bus） |
| 引擎 | C++17 + librime |
| 候选窗 | GTK3（gtkmm-3.0），与引擎同进程 |
| 设置面板 | GJS（JavaScript）+ GTK3，独立进程 |
| 配置 | JSON，`GFileMonitor` 热重载 |
| 目标平台 | 先 X11（含 WSLg），Wayland 后置 |
| 构建 | CMake + Ninja；设置面板不编译，安装 JS 文件 |
| 主题 | 共享 GTK3 CSS |
| 许可证 | GPL-3.0 |

选择理由：

- **IBus**：Linux 桌面覆盖广，D-Bus 接口稳定，和 GNOME/KDE 都能配合；引擎可以独立于桌面环境。
- **C++ 引擎**：librime 是 C++，IBus 是 C 接口；按键处理在热路径上，C++ 的延迟和打包都更可控。
- **GTK3 候选窗**：IBus 目前自带的 panel（`ibus-ui-gtk3`）是 GTK3；GTK3 仍有 `Gtk.WindowType.POPUP` 和 X11 的 `gtk_window_move()`，贴光标做候选窗最直接。
- **GJS 设置面板**：GJS 是 GNOME 的 JavaScript 绑定，直接使用 GTK3/Gio，和 GNOME 桌面同栈；设置不在按键热路径上，JS 性能足够，代码量比 C++ 少。
- **JSON 配置**：不依赖 GSettings schema 安装，引擎和设置面板都能直接读写，调试成本低。
- **X11 优先**：候选窗定位在 X11 下可控；Wayland 的绝对定位要另做协议适配，不能假装 GTK3 已经解决。

Windows 版本身是 WPF 设置面板 + Win32/GDI 候选窗，UI 代码不可跨端；Linux 端不追求复用 Windows 界面代码，只共享交互规范、配置字段和词库。也因此不引入 .NET/Avalonia：共享的是数据和规则，不是 XAML。

## 3. 为什么是 GTK3，不是 GTK4

GTK4 的窗口模型更适合普通应用窗口，不适合输入法候选窗：

- GTK4 移除了 `gtk_window_move()`、`gtk_window_set_position()`、`gtk_window_set_gravity()` 等定位 API；
- 候选窗需要跟着文本光标走，Wayland 下没有通用的绝对定位，必须走 input-popup 协议或 layer-shell；
- GTK4 没有直接提供输入法弹出表面，`GtkPopover` 又必须有父控件，而引擎进程没有这样的父窗口。

GTK3 不是“新项目的最优解”，但对这个场景更合适：

- 和 `ibus-ui-gtk3` 同栈，候选窗、焦点、弹出行为有成熟先例；
- X11 下可以直接 `gtk_window_move()`，WSLg 也能用；
- 设置面板和候选窗共用一套 GTK3 依赖和 CSS，不用同时维护 GTK3/GTK4 两套主题；
- 早期 GTK3 原型已经跑通过候选窗、托盘和设置窗，踩过的坑有记录。

代价是 GTK3 处于维护模式，GNOME 新控件和 libadwaita 用不上。CyIME 本来就需要自定义配色和候选条样式，这个代价可以接受。如果以后要把设置面板迁到 GTK4，候选窗仍应保持独立，不要跟着迁。

## 4. 进程与数据流

```text
+-------------------+          D-Bus           +--------------------------------+
| ibus-daemon       |<------------------------>| cyime-linux-engine             |
| ibus-ui-gtk3      |                          |  IBus engine + librime         |
+-------------------+                          |  GTK3 候选窗（同进程）          |
                                               +---------------+----------------+
                                                               ^
                                                               | config.json
                                                               | GFileMonitor 热重载
                                               +---------------+----------------+
                                               | cyime-linux-settings           |
                                               |  GJS + GTK3                    |
                                               +--------------------------------+
```

- `cyime-linux-engine` 由 IBus 按需启动，负责按键、librime 会话、候选状态和候选窗。
- `cyime-linux-settings` 是普通桌面应用，独立启动；只读写配置，不直接操作引擎内存。
- 配置文件是设置面板到引擎的唯一事实来源。引擎监听文件变化并重载，不要求设置面板一直运行。
- 首版不引入额外的 UI 进程间协议；候选窗和引擎同进程，避免按键到候选显示的额外 IPC 和焦点问题。

## 5. 组件

### 5.1 cyime-linux-engine

职责：

- 实现 IBus engine 接口，注册为 `cyime-linux`；
- 管理 librime 的 traits、session、schema、选项和用户词典；
- 处理按键、组合串、候选翻页、上屏、取消、焦点变化；
- 维护候选窗，按光标位置显示/隐藏；
- 读取配置并在变化时重载；
- 首次运行时准备 Rime 用户目录和方案数据；
- 提供只读 CLI（`--selftest`、`--list-schemas`，后续补 `--version`），不启动 GTK/IBus，供设置面板和打包脚本使用。

生命周期（按 IBus 标准流程）：

1. IBus 读取组件 XML，按需启动引擎；
2. 引擎初始化 GLib/GTK，连接 IBus 总线，注册 engine factory；
3. 收到 `Enable` / `FocusIn` 后创建或复用 Rime session；
4. `ProcessKeyEvent` 处理按键，返回是否消费；
5. `FocusOut` / `Reset` / `Disable` 时清理组合状态并隐藏候选窗；
6. 进程退出前保存 Rime 用户数据。

关键实现约束：

- 忽略按键释放事件（IBus 的 release 标记），否则每个字符会输入两次；
- `RimeCommit` 等结构体按 librime 生命周期复用，不每次新建后交给引擎；
- 按键处理路径不做磁盘 I/O、网络请求或阻塞等待；
- 没有显示器或设置了 `--no-candidate-window` 时，引擎仍能工作，只是不显示候选窗（便于 CI 和无头测试）。

Rime 数据来源：

- 方案与词典复用 `app/src/main/assets/rime_chinese`（以及方案依赖的 `app/src/main/assets/rime` 数据；后续语言用对应目录），构建时汇总到 `linux/data/rime/`，安装到 `/usr/share/cyime-linux/rime/`；
- 用户词典、学习记录放 `~/.local/share/cyime-linux/rime/`，升级不覆盖；
- 这些方案中不少使用 `lua_translator@` / `lua_filter@`，引擎必须链接带 Lua 的 librime：首版用发行版的 `librime` + `librime-plugin-lua`，若和 Android 行为不一致，再改用 `app/src/main/jni/librime` + `librime-lua` 子模块构建。

### 5.2 cyime-linux-settings

技术栈：**GJS（JavaScript）+ GTK3**，独立进程。要求 GJS 1.74+（ESM 写法），不引入 Python 运行时。

职责：

- 提供 GTK3 设置窗口，菜单和分组对齐 Windows 版：设置首页、键盘与输入、系统与游戏兼容、主题与定制、布局与显示、悬浮工具栏、语言与输入方案、词库管理、智能联想、模型管理、语音转文本、手机与电脑互联、剪贴板、备份与恢复、扩展与插件、关于 CyIME；
- 读写同一份 JSON 配置，做字段校验和默认值补全；
- 修改后原子写入，引擎通过文件监听自动重载；
- 提供“打开 Rime 用户目录”“查看日志”“关于/许可证”等辅助入口；
- 未来可提供“切换引擎”按钮，通过 IBus D-Bus 或 `ibus` 命令完成，不直接改系统配置。

实现约定：

- 入口 `main.js`，用 `Gtk.Application` 做单实例；重复启动时激活已有窗口；
- 样式独立在 `settings/style.css`，图标在 `settings/icons/`（`dark/` 为深色模式副本），改样式不需要改 JS；
- 窗口使用 GTK 自绘标题栏（CSD）跟随主题色，四角 10px 圆角（由 `decoration`、标题栏、侧栏和内容区拼接，窗口根节点透明），侧栏 ☰ 按钮收起/展开侧栏；
- 行内开关用 Cairo 自绘（`WindowsSwitch`）以保持和 Windows 相同的 48×28 轨道与 18px 圆钮，下拉框和数字框固定高度并垂直居中；滚动条统一为 8px 宽、4px 圆角滑块，跟随浅色/深色；
- 页面在 `main.js` 中构建，共享同一份配置默认值和校验；后续再拆 `pages/*.js`；
- 不链接 librime，也不解析 YAML；方案列表调用引擎只读命令 `cyime-linux-engine --list-schemas`（内部用 librime 的 schema list），拿 JSON 结果渲染；
- 配置写入用 `Gio.File.replace_contents`（GLib 的临时文件 + rename 语义），写入后用 `Gio.File.set_attribute_uint32('unix::mode', 0o600)` 收紧权限；
- 样式用 `Gtk.CssProvider` 加载 `settings/style.css`；配色变量由 `PRESETS`/`themeCss()` 生成，资源目录按 `main.js` 所在目录解析，开发/安装都能找到；
- I/O 用异步 API，错误用对话框/InfoBar 提示，不阻塞 UI；
- gettext 用 `GLib.dgettext`，首版简中/英文。

设置面板不参与按键处理，也不要求引擎常驻；引擎没运行时，设置面板仍可读写配置，切到输入法后生效。

### 5.3 共享层

- `linux/settings/style.css`：设置面板的独立 GTK3 样式（用户可直接修改）；
- `linux/shared/theme.css`：候选窗和设置面板后续共享的颜色、圆角、字号变量（目标结构）；
- `linux/shared/config.schema.json`：配置字段、类型、默认值和校验规则；
- C++ 侧配置解析用 `nlohmann/json`（MIT，header-only，放在 `linux/third_party/`），不引入运行时依赖；
- 翻译：gettext，首版至少简体中文和英文；
- 版本号：由构建系统注入，设置面板“关于”页读取。

## 6. 配置

路径遵循 XDG：

```text
~/.config/cyime-linux/config.json          # 配置
~/.local/share/cyime-linux/rime/           # Rime 用户目录
~/.local/share/cyime-linux/logs/           # 可选日志
```

示例：

```json
{
  "version": 1,
  "engine": {
    "schema": "cyime",
    "ascii_mode": false
  },
  "candidate": {
    "page_size": 5,
    "font_size": 18,
    "show_preedit": true,
    "position": "cursor"
  },
  "appearance": {
    "theme": "system",
    "accent": "#7955B5"
  }
}
```

规则：

- 写入使用临时文件 + rename（GJS 侧用 `Gio.File.replace_contents`），权限 `0600`；
- 文件带 `version`，升级时做字段迁移，未知字段保留；
- 缺失字段用默认值，非法值回退并记录日志，不阻断输入；
- 引擎用 `GFileMonitor` 监听，变化后防抖约 100ms 再重载；
- 重载只重建受影响的状态；schema 变化时才触发 Rime 部署；
- 配置中不保存密码、令牌等敏感信息。

## 7. 输入链路

```text
IBus key event
  -> engine 过滤 release / 快捷键
  -> librime process_key
  -> commit / preedit / candidates
  -> 更新候选窗和光标位置
  -> IBus commit_text / update_preedit_text
```

处理原则：

- 先处理引擎级快捷键（中英切换、标点、翻页等），再交给 Rime；
- 组合中不把未提交内容写进应用；
- 焦点变化、输入框切换、Escape 时取消组合并隐藏候选窗；
- 候选窗点击和键盘选择走同一套提交路径，避免两套状态；
- 目标延迟：按键到候选更新 p95 小于 10ms，候选重绘小于 16ms（现代桌面，实测为准）。

## 8. 候选窗

首版使用 GTK3 自绘候选条，不依赖 IBus panel 的候选列表：

- 窗口类型：`GTK_WINDOW_POPUP`；
- 不抢焦点：`set_accept_focus(false)`、`set_focus_on_map(false)`；
- 不显示任务栏/分页器：`set_skip_taskbar_hint(true)`、`set_skip_pager_hint(true)`；
- 置顶：`set_keep_above(true)`；
- 透明背景 + CSS 圆角/边框，使用 RGBA visual；
- 内容：候选、序号、左右翻页箭头；组合串当前由应用内 preedit 显示，候选窗内嵌 preedit 留到后续；
- 位置：优先光标下方，空间不足翻到上方，最后夹到当前显示器工作区内；
- 多显示器：用 `Gdk.Display.get_monitor_at_point()` 选择工作区；
- HiDPI：按 `Gdk.Window.get_scale_factor()` 或 GTK 的缩放因子换算。

交互：

- 数字键/空格选当前页，方向键移动高亮，`-`/`=`、`[`/`]`、`,`/`.` 翻页（可配置）；
- 鼠标点击候选提交，滚轮翻页；
- 候选窗显示时不抢应用焦点，点击后把提交结果交回引擎；
- `FocusOut`、`Reset`、提交完成、候选为空时隐藏。

Wayland 限制：

- GTK3 的 `gtk_window_move()` 在 Wayland 下会被忽略；
- 首个可试用版本以 X11/WSLg 为准；WSLg 里 GTK3 可能默认走 Wayland，需要 `GDK_BACKEND=x11` 明确走 XWayland，或者等 Wayland 后端；
- Wayland 后端单独做：优先 `zwp_input_popup_surface_v2`，或退回 IBus panel 显示候选；`wlr-layer-shell` 只适用于部分合成器，不能当作通用方案。

## 9. 目录结构

所有 Linux 代码放在 `linux/`，上游 Android 目录保持原样：

```text
linux/
  CMakeLists.txt
  docs/
    architecture.md
    development.md
  engine/
    CMakeLists.txt
    src/
      main.cpp
      engine.cpp
      engine.h
      rime.cpp
      rime.h
      candidate_window.cpp
      candidate_window.h
      config.cpp
      config.h
    data/
      ibus/cyime-linux.xml
    tests/
  settings/
    main.js
    style.css
    icons/
      *.svg
      dark/*.svg
      logo.png
    tests/
  shared/
    theme.css
    config.schema.json
  data/
    rime/            # 构建时从 app/src/main/assets/rime_chinese 汇总
  packaging/
    deb/
    rpm/
  scripts/
    dev-run.sh
    install-user.sh
```

`linux/docs/architecture.md` 是 Linux 端的架构说明；Linux 相关文档都收在 `linux/docs/`，根 `README.md` 保留项目入口和非官方声明，不承载 Linux 实现细节。

当前 M0–M3 实际有 `CMakeLists.txt`、`engine/src/main.cpp`、`engine/src/rime_engine.cpp`、`engine/src/rime_engine.h`、`engine/src/config.cpp`、`engine/src/config.h`、`engine/src/candidate_window.cpp`、`engine/src/candidate_window.h`、`settings/main.js`、`settings/style.css`、`settings/icons/`、`engine/data/ibus/cyime-linux.xml.in` 和 `scripts/install-user.sh`；上面其余文件是后续里程碑的目标结构。

## 10. 构建与安装

开发依赖（Debian/Ubuntu 系）：

```bash
sudo apt install build-essential cmake ninja-build pkg-config gettext \
  libibus-1.0-dev librime-dev librime-plugin-lua libgtkmm-3.0-dev libgtk-3-dev \
  gjs gir1.2-gtk-3.0 gir1.2-ibus-1.0
```

构建引擎：

```bash
cmake -S linux -B build -G Ninja -DCMAKE_BUILD_TYPE=Release
cmake --build build
```

首版先链接发行版 librime（Ubuntu 1.10 + `librime-plugin-lua`）做快速验证；如果方案行为或 API 与 Android 不一致，再改用仓库内 pinned 的 `app/src/main/jni/librime` + `librime-lua` 构建，版本写进构建脚本，不依赖系统更新。

设置面板不需要编译。CMake 负责安装 JS 文件、desktop、图标和启动器；启动器是 `/usr/bin/cyime-linux-settings`，内部执行 `gjs -m /usr/share/cyime-linux/settings/main.js` 并注入 `CYIME_DATA_DIR`。开发时可以直接：

```bash
CYIME_DATA_DIR=$PWD/linux gjs -m linux/settings/main.js
```

安装路径（以 `/usr` 前缀为例）：

```text
/usr/libexec/cyime-linux/cyime-linux-engine
/usr/share/ibus/component/cyime-linux.xml
/usr/share/cyime-linux/...
/usr/bin/cyime-linux-settings
/usr/share/applications/cyime-linux-settings.desktop
```

开发时可以用 `linux/scripts/install-user.sh` 把组件 XML 和引擎装到 `~/.local`，再重启 IBus 验证；用户级安装只用于开发，不作为发布方式。

首版发布优先做 deb/rpm（或至少提供 deb 和源码构建说明）。IBus 引擎属于系统级输入法组件，**不优先做 Flatpak**；Flatpak 沙箱内的引擎注册和宿主输入法集成会引入额外问题。

## 11. 测试

- **C++ 单元测试**：配置解析/默认值/迁移、候选分页、候选窗几何、Rime 包装层；
- **GJS 单元测试**：配置读写、字段校验、页面状态；用 `gjs -m tests/run.js` 跑，不引入 Node/测试框架依赖；
- **集成测试**：`dbus-run-session` + Xvfb 启动 `ibus-daemon`，注册组件，用测试客户端发送按键，断言提交文本和候选状态；
- **手动矩阵**：Ubuntu GNOME X11、KDE Plasma X11、WSLg；Wayland 在 M5 单独验证；
- **性能**：按键到候选更新的 p50/p95，候选重绘耗时，长组合串和翻页场景；
- **回归**：Linux 构建不依赖 Android Gradle；上游 Android 代码不改动。

候选窗的“不抢焦点”和“点击可提交”必须在真实 IBus 进程中验证，不能只用单元测试代替。

## 12. 里程碑

| 阶段 | 内容 | 验收 |
|---|---|---|
| M0（已完成） | 仓库骨架、组件 XML、空引擎注册、架构文档 | `ibus list-engine` 可见 `cyime-linux`，能切换并正常退出 |
| M1（已完成，基础） | librime 接入，按键、组合、上屏 | 能在 GTK 输入框打 `nihao` 上屏“你好” |
| M2（已完成） | GTK3 候选窗、定位、翻页、点击 | 候选窗跟随光标，X11 下不抢焦点 |
| M3（已完成，基础） | GJS/GTK3 设置面板、Windows 菜单/图标/11 套配色、独立 CSS、配置热重载 | 改候选数/字号/主题后立即生效 |
| M4（已完成，基础） | 打包、安装说明、日志与错误提示 | 干净系统按文档装上可用 |
| M5（已完成，基础） | 上游输入方案支持：雾凇拼音（rime-ice）等 | 设置面板能切换雾凇拼音等上游方案，简拼/词组行为与 Windows 版一致 |
| M6（已完成，基础） | 剪贴板同步与 WebDAV | 剪贴板文字可同步到 WebDAV，与 Android 版同一账号互通 |
| M7 | Windows 菜单功能逐项对齐（清单见下节） | 下表的 15 组功能全部有 Linux 实现或明确标记为不适用 |
| M8 | Wayland 候选窗后端（新增 `WaylandShell`，复用现有渲染层） | GNOME/KDE Wayland 下候选窗可用 |
| M9 | X11 外壳换 XCB、设置面板迁 GTK4 + libadwaita | 候选窗不依赖 GTK；设置面板用 GTK4 原生控件 |

M1 之前不开始做主题细节和大而全的设置页，先把“能注册、能打字、能上屏”跑通。

优先级说明：M5/M6 先做，因为它们决定“这个输入法能不能日常用”（方案与跨设备）；
M7 是长期的对齐工作，按下面的功能表逐项推进；Wayland 排在 M8，X11 仍是首要目标平台。

### M7 功能清单

对照运行中的 Windows 版设置面板逐页截图整理（1080×800，**15 个导航项**）。「现状」列以
Linux 端当前代码为准：**已实现** 表示功能可用；**部分** 表示有基础实现但缺项；
**占位** 表示面板里有入口但内容未做；**不适用** 表示 Windows 专属、Linux 上无对应概念。

#### 1. 设置首页

分类导航页，把下面各项按「输入 / 外观与交互 / 方案与词库 / 智能 / 设备与数据」分组列出。

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 分组导航卡片 | 每项带标题、一句话说明、右箭头，点击跳到对应页 | 已实现 |

#### 2. 键盘与输入

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| **中英文切换** | | |
| Ctrl + 空格 | 切换当前输入方案与英文 | 占位（Linux 由 IBus 的 `Super+Space` 承担，需确认是否再绑） |
| 单按 Shift | 按下并松开才切换；Shift 组合快捷键和大写输入不切换 | 占位 |
| 单按 Ctrl | 按下并松开 Ctrl 切换中英文；Ctrl+C 等组合键不切换，默认关 | 占位 |
| **快捷键** | | |
| Ctrl+Shift+H 开始/暂停语音 | 全局快捷键，冲突时可关掉还给别的软件 | 占位（依赖语音功能） |
| 语音单键 | 默认 F8，可换 F7/F9/关闭 | 占位（依赖语音功能） |
| Ctrl+Shift+Alt+F9 切换听写和字幕 | 全局快捷键 | 占位（依赖字幕功能） |
| Ctrl+Shift+F12 打开设置 | 全局快捷键 | 占位（Linux 可用 `.desktop` 或自定义快捷键替代） |
| 其他快捷键说明 | 指向各自设置页 | 占位 |
| **全角与标点** | | |
| 输入成对符号 | 打左括号/左引号时右半边一起出来，光标停中间 | 已实现（引号与 `()[]<>{}` 共六组，由引擎提交两个字符后回移光标，见下注） |
| 中文输入使用中文标点 | 打 `。，` 而不是 `.,` | 已实现（「中文标点」开关） |
| 使用全角输入 | 其余符号和空格换成全角，字母数字保持半角 | 已实现（librime 内置 `full_shape` option，改开关即时生效） |
| **输入方案** | | |
| 全拼/双拼/五笔 | 选择真实 Rime 方案，保留当前组合 | 已实现（跳转到「语言与输入方案」） |
| **实体小键盘** | | |
| 数字小键盘九宫格 | 切到全拼方案，7 分词、0 确认、+/- 翻页 | 已实现（按小键盘数字自动切 t9_pinyin；插件与引擎已接通，逐键解码正常。**排序精度受限于缺失的整句模型**，见下文「整句模型（t9_ngram.lm）缺失」） |
| 字母分组 | PC 上排 7 分词·8 ABC·9 DEF 等映射 | 部分（由 t9 方案的 `derive/[abc]/2/` 一类 algebra 规则承担） |
| 模式说明 | 只映射实体小键盘，主键盘字母照常输入 | 已实现（只对 X11 小键盘 keycode 生效） |
| **基础输入** | | |
| 简拼与单字母候选 | 始终开启：输入 d 可选「的」，zg 可选「中国」 | 已实现（Rime 方案能力） |
| 简写/首字母/翻页等 | 详见 Rime 方案配置 | 部分 |
| **实体键盘浮窗** | | |
| 候选跟随光标 | 关闭后固定在窗口底部中央 | 已实现（候选窗跟随光标） |
| 方向键 | 移动拼音光标 / 移动候选高亮 / 不跳进拼音 | 占位 |
| 拼音显示位置 | 输入框 / 候选框上方 / 两处 | 部分（「显示预览」开关） |
| 上屏后的联想 | 只用数字或点击选择；空格回车方向键照常输入 | 占位（依赖联想功能） |
| 没有对应编号 | 组词时按下没有的数字先保留拼音原文 | 占位 |
| 工具栏 | 跳转到「悬浮工具栏」 | 占位（依赖工具栏功能） |
| **编辑与选词** | | |
| 选词与分词 | 1–9 选择、空格确认、↑↓ 移动高亮 | 已实现 |
| 拼音内编辑 | ←→/Home/End 移动、Delete/Backspace 删除、Enter 提交、Esc 取消 | 已实现 |

两个实现细节，改这块时容易踩：

**成对符号由引擎实现，不走 Rime 的 `pair:`。**

Rime 的 `pair:`（`gear/punctuator.cc` 的 `PairPunct`）是**交替**语义——用一个
`oddness_` 标志在两个候选之间轮换，连按依次出 `“` `”` `“` `”`，而且从不操作光标。
Windows 要的是「按一次插入两个字符、光标停在中间」，两者不是一回事，所以这个功能
做在引擎层（`main.cpp` 的 `try_paired_punctuation`）：

```c
static const PairSpec kPairSpecs[] = {
    {IBUS_KEY_apostrophe, "‘", "’"},
    {IBUS_KEY_quotedbl,   "“", "”"},
    {IBUS_KEY_parenleft,  "（", "）"},
    {IBUS_KEY_bracketleft,"【", "】"},
    {IBUS_KEY_less,       "《", "》"},
    {IBUS_KEY_braceleft,  "「", "」"},
};
```

流程是：拦截按键 → `commit_text` 提交两个字符 → `forward_key_event` 发一个 Left
键把光标移回中间 → 返回 TRUE 不再交给 Rime。

几个必须保留的条件：

- **组词中不拦截**（`g_rime->is_composing()`）。拼音输入时 `'` 是音节分隔符
  （`speller.delimiter: " '"`），必须让 Rime 处理；
- 只在无 Ctrl/Alt 时拦截，组合键要透传给应用；
- 右侧字符与 Rime 半角映射保持一致（`(` → `（）`、`[` → `【】`、`<` → `《》`、
  `{` → `「」`），所以开关只影响「闭半边是否跟着出来」，不改变输出哪些字符；
- 右半边键（`)` `]` `}` `>`）不拦截，仍按 Rime 规则输出单个字符。

因为功能在引擎里，配置项就是普通的 `engine.paired_punctuation`，默认 `true`，
改开关即时生效，**不需要写 patch、不需要重新部署、不需要重启引擎**。

> 历史说明：早期版本用 `default.custom.yaml` 的 patch 改 Rime 标点表来实现，只能得到
> 交替效果，且要等 7 秒部署。那条路径已废弃；`--punctuation cleanup-patch` 会清掉旧
> 版本留下的 patch，避免 Rime 的交替逻辑盖在引擎插入之上。

**九宫格受限于 librime 组件。** t9 方案除了 algebra 的数字映射，还依赖
`t9_processor`、`t9_english_translator`、`t9_sentence_rescore` 三个组件，
它们来自 CyIME 自己的 `app/src/main/jni/librime-t9/`，发行版的 librime 不带。
缺组件时 Rime 会报 `error creating processor: 't9_processor'`，效果是
**能出单字候选但整句九宫格不完整**（实测打 `64` 出「你」，长句不出整句候选）。
要完整支持，得把 librime-t9 编译成插件随包分发，或改用发行版 librime 能实现的
替代方案——这是后续要做的事，面板上的开关已按「部分」标注。

**九宫格当时的阻碍与最终结论（2026-12-10）**

> 这一节记录的是**已经解决**的过程。最初判断「九宫格暂缓」，是因为直接拿发行版
> librime 编插件失败了；后来按 fork 重做，插件与引擎都已接通。当前状态见上方表格
> 与下文「librime fork + t9 插件的构建结果」「四步已接进引擎」。留下这段是为了
> 说明为什么必须换成 fork。

要完整支持 t9，需要把 `app/src/main/jni/librime-t9` 编译成插件随包分发。实际动手后发现
这不是「加个构建目标」的量，卡在一个更根本的地方：**t9 依赖 CyIME 自己 fork 的 librime，
不是上游 rime/librime。**

已完成的调研（可复现）：

1. 系统 librime 1.10.0 **带了完整内部头文件**（`/usr/include/rime/` 下有
   `common.h`、`registry.h`、`gear/table_translator.h` 等），所以插件机制本身没问题；
2. 补齐构建依赖后（`libboost-all-dev`、`libgoogle-glog-dev`、`libyaml-cpp-dev`、
   `libleveldb-dev`、`libopencc-dev`、`darts`），**25 个源文件里 20 个能编译通过**；
3. 剩下 5 个文件的错误全部指向 fork 与上游的 API 差异：

| 文件 | 错误 | 根因 |
|---|---|---|
| `t9_filter.cc` / `t9_module.cc` / `t9_processor.cc` | `T9PreeditCandidate::genuine() marked 'override', but does not override` | 上游 `rime::Candidate` 没有 `genuine()` 虚函数；fork 加了它做「取内层候选」协议，长按删词要靠它取到底层 `Phrase` |
| `t9_processor.cc` | `no matching function for Code::Code(iter, iter)` | 上游 `Code` 只继承 `vector<SyllableId>` 且只有默认构造，fork 加了 iterator 构造 |
| `t9_sentence_scorer.cc` | `onnxruntime_cxx_api.h: 没有那个文件` | 整句重排用 ONNX 模型打分，需要额外引入 onnxruntime |

`.gitmodules` 里写的是 `url = https://github.com/ximeiorg/librime.git`，submodule 指向
`1141816890`，确认是 fork。

**结论**：真正要做的不是「编译插件」，而是二选一——

- **A. 连 librime fork 一起构建**：把 `ximeiorg/librime` 编译成静态库，t9 插件和引擎都用它。
  API 彻底对齐，但 Linux 端就不再使用发行版 librime：安装包体积显著变大、构建时间变长、
  且要为每个发行版/架构自己出包。这是 Android 端的做法。
- **B. 打兼容层适配上游 librime**：给上游补 `genuine()` 与 `Code` 的构造。但 `genuine()`
  是虚函数协议，只在子类加方法不能让 `GetGenuineCandidate` 走通，等于要改上游头文件；
  onnx 那部分还需要额外的运行时依赖。风险是「编过了但运行时不符」，不好验证。

两条路都需要单独一轮完整评估，因此**九宫格保持「部分」状态**：开关可用、能切 t9 方案、
单字候选能出，但整句 T9 不完整。面板上的说明已如实写明这一点，没有假装能用。

在做出选择之前，M7 的其余项不受影响，可以继续推进。

**librime fork + t9 插件的构建结果（2026-12-10 实测）**

上一轮记录的「九宫格暂缓」已经走通了。结论是：**必须先换成 fork 的 librime**，之后
插件能正常编译加载。用 `linux/scripts/build-rime-fork.sh` 一条命令完成。

实测通过的四步：

1. **librime fork 编译成功**。submodule `ximeiorg/librime`（commit `1141816890`）编出
   `librime.so.1.17.0`（4.2 MB）。fork 里确实有 t9 需要的两个 API：`Candidate::genuine()`
   虚函数（`src/rime/candidate.h:44`）和 `Code(iter, iter)` 构造
   （`src/rime/dict/vocabulary.h:24`）。系统 librime 1.10.0 两个都没有。
2. **t9 插件 25/25 编译通过**，链接出 `librime-t9.so`（996 KB）。之前用系统 librime 卡在
   5 个文件的 API 不匹配，换 fork 后全部消失，只剩 onnxruntime 一个外部依赖
   （下载官方预编译 1.28.0 解决）。
3. **librime-lua 也要自己编**。系统自带的 `/usr/lib/x86_64-linux-gnu/rime-plugins/librime-lua.so`
   是给 1.10.0 编的，与 fork 的 ABI 不兼容，加载后 `lua_filter` 仍创建失败。从
   `app/src/main/jni/librime-lua`（commit `ec52e48`）重编后正常。
4. **插件加载机制确认**。fork 的 `plugins` 模块从 `librime.so` 同级的 `rime-plugins/`
   目录扫 `librime-*.so`，按文件名去掉 `librime-` 前缀作为模块名。日志可验证：

   ```
   loading plugins from .../rime-plugins
   loading plugin 't9' from .../librime-t9.so
   t9_module.cc:17] registering components from module 't9'.
   registry.cc:14] registering component: t9_processor
   loaded plugin: t9
   ```

**三个必须注意的点**：

- `traits.modules` 要显式列出 `default`、`gears`、`plugins`、`t9`。只写 `"t9"` 会把
  `default`/`gears` 挤掉，连 `script_translator` 都创建不出来（`kDefaultModules`
  本身不含 `plugins`）。
- **T9 是异步 flush 模型**：`T9Processor::SendToRime()` 只标记 `pending_action_`，
  不直接调引擎；真正送进 Rime 要靠 `T9Processor::FlushRimeInput()`，由应用层在每次
  `processKey` 之后调用（Android 端在 `RimeEngine.kt:1128/1294` 经 JNI 调）。不调它，
  按键全部被接受但 `preedit` 恒为空——这正是最初误判「九宫格不工作」的原因。
- `librime-lua` 的 `src/lib/lutf8lib-compat.c` 必须按 C++ 编译（它 `include <memory>`），
  但 `lua.cc` 以 C 链接名引用 `xluaopen_utf8`，需要补一个 C 包装转发，否则插件加载时报
  `undefined symbol: xluaopen_utf8`。

**验证到的实际效果**（接上 `FlushRimeInput` 后）：

```
key 6 -> preedit=[o]      cands=3 first=[哦]
key 4 -> preedit=[ni]     cands=5 first=[你]
key 4 -> preedit=[ni g]   cands=5 first=[你个]
key 8 -> preedit=[mi hu]  cands=5 first=[迷糊]
key 6 -> preedit=[mi huo] cands=5 first=[迷惑]
```

逐键解码、音节切分、候选都正常。

**更正（2026-12-14）**：这里原先写「`64486` 的首选是『迷惑』而不是『你好』，因为缺
`t9_ngram.lm`」——**这个判断是错的**。`64486` 的键位是
`mno ghi ghi tuv mno`，与 `ni hao` 无关，出「迷惑」本来就是正确结果。

「你好」的键位是 `64426`（n=6 i=4 h=4 a=2 o=6），实测首选就是「你好」：

```
64426  -> [你好] [你敢] [米糕]
644264 -> [你刚] [泥岗] [你行]
94426  -> [直播] [遗憾] [喜好]
```

所以九宫格的**按键解码与排序都是对的**，当时是拿错了测试键位。

`t9_ngram.lm` 确实不存在（`ngram_model: t9_ngram` 指向它），方案注释写明缺文件时
退回原算法。它影响的是长句的词序偏好，不是单次首选，属于锦上添花而非阻塞项。

**还没接进引擎**：上面的验证是独立测试程序。`cyime-linux-engine` 目前仍链接发行版
librime，要真正启用九宫格，还需要：

1. CMake 改成链接 fork 的 librime（`build-rime-fork.sh` 的产物）；
2. 引擎初始化时把 `traits.modules` 设成 `default/gears/plugins/t9`；
3. 每次 `process_key` 之后调用 `T9Processor::FlushRimeInput()`——引擎需要包含
   `t9_processor.h`，或用 `T9ProcessorRequire()` 拿实例（该函数已从插件导出）；
4. 打包时把 `librime.so.1.17.0`、`rime-plugins/`、`libonnxruntime.so` 一起装进
   `/usr/lib/cyime-linux/`，并用 rpath 或 `LD_LIBRARY_PATH` 指过去；安装包会显著变大
   （librime 4.2 MB + onnxruntime 约 9 MB + 两个插件 3 MB）。

**四步已接进引擎（2026-12-10）**

上一节列的四步都做完了，`cyime-linux-engine` 现在能驱动 T9。

改了什么：

1. **CMake 支持 fork**。新增 `-DCYIME_RIME_FORK=<前缀>`；不传则退回系统 librime
   （引擎仍可用，九宫格不可用）。传了就链接 fork 的 `librime.so` 并把
   `lib/`、`rime-plugins/`、`onnxruntime/lib/` 一起装进
   `$PREFIX/libexec/cyime-linux/`。
2. **`traits.modules` 设成 `default/gears/plugins/t9`**（`rime_engine.cpp` 的
   `kModules`）。少列 `plugins` 插件不会被扫描，少列 `default`/`gears` 连
   `script_translator` 都建不出来。
3. **每次按键后调 flush**。`RimeEngine::process_key()` 末尾调 `flush_t9()`，
   后者转发到插件的 C 接口 `cyime_t9_flush()`。非 T9 方案调用无副作用
   （插件内部判断没有活跃 processor 就直接返回）。
4. **插件加 C 接口**。新增 `librime-t9/src/t9_c_api.{h,cc}`，导出
   `cyime_t9_flush()` 与 `cyime_t9_available()`，这样引擎不必 include fork 的
   私有头文件或 `T9Processor` 类定义。引擎直接链接 `librime-t9.so`（而不是
   运行时 `dlsym`——`RTLD_NOLOAD` 按路径查已加载的库并不可靠）。

**两个打包坑**：

- 引擎链接插件时，链接器把插件的**绝对路径**写进了 `DT_NEEDED`。装到别的机器上
  那个路径不存在，引擎直接起不来。`build-deb.sh` 用 `patchelf --replace-needed`
  改回纯文件名，并把引擎 RUNPATH 设成 `$ORIGIN:$ORIGIN/rime-plugins`、插件设成
  `$ORIGIN:$ORIGIN/..`。这样安装后不需要任何环境变量。
- 构建时 `-Wl,-rpath` 里若带构建目录的绝对路径，也会被写进 RUNPATH；打包阶段
  统一用 patchelf 覆盖掉。

**验证结果**（装到 `/usr/libexec/cyime-linux/` 后，不带 `LD_LIBRARY_PATH`）：

```
librime.so.1     => /usr/libexec/cyime-linux/librime.so.1
librime-t9.so    => /usr/libexec/cyime-linux/rime-plugins/librime-t9.so
libonnxruntime   => /usr/libexec/cyime-linux/libonnxruntime.so.1
selftest commit: 你好
```

引擎驱动 T9 的实际输出：

```
cyime-linux-engine: t9 plugin hooked
key 6 -> preedit=[o]      cands=3 first=[哦]
key 4 -> preedit=[ni]     cands=5 first=[你]
key 4 -> preedit=[ni g]   cands=5 first=[你个]
key 8 -> preedit=[mi hu]  cands=5 first=[迷糊]
key 6 -> preedit=[mi huo] cands=5 first=[迷惑]
```

`.deb` 从 28 MB 涨到 36 MB（librime 4.3 MB + onnxruntime 24 MB + 两个插件 3 MB）。

**仍未解决**：`t9_ngram.lm` 词组模型未随包提供（由 `tools/ime_lab/ngram` 训练产出），
与插件和引擎无关。它影响长句的词序偏好；单次首选不受影响（见上文 2026-12-14 的更正：
「你好」的键位是 `64426`，实测首选正确）。
另外 `cyime_t9_english.dict.yaml` 也不在仓库里，编译时会报一条
`dictionary 'cyime_t9_english' failed to compile`，不影响中文九键。

> [!IMPORTANT]
> **更换引擎二进制后必须让运行中的进程重启。**
> librime 没有「运行时重载已部署配置」的接口，正在跑的引擎把标点表、词典等
> 都持有在内存里。只更新 `/usr/libexec/cyime-linux/cyime-linux-engine` 而不重启，
> 会出现「进程还在、但按键没反应」——本次就因为换到 fork 的 librime 后没重启，
> 导致中文整个打不出来。判断某个进程是否已经是新二进制看
> `ls -l /proc/<pid>/exe`：带 `(deleted)` 就说明它链的是被替换掉的旧文件。
>
> 正确收尾：`ibus restart`，或 `pkill` 掉引擎让 ibus 按需拉起新的。`.deb` 的
> `postinst` 已经这么做了（见 development.md「调试时不要动用户的输入法」）。

### 三个 Windows 专有组件缺失，实测不影响主要功能（2026-12-14 核实）

每次部署都会看到这三条 `error creating`：

```
error creating translator:  cyime_nine_date
error creating filter: cyime_nine_filter
error creating filter: cyime_greek
```

它们的源码不在本仓库（`app/src/main/jni/` 全搜不到），只存在于 Windows 版的
`rime.dll`。方案里引用它们时也没传任何参数，属于纯增量组件。

逐个验证实际影响，结论是**都不阻塞功能**：

| 组件 | 缺失后的实测结果 |
|---|---|
| `cyime_nine_date` | 九键日期照常出：`7474` → `[日期] [2026-12-14] [2026年12月14日] [12月14日 星期一]`，由 `cyime_datetime` 覆盖 |
| `cyime_nine_filter` | 九键候选、翻页、整句都正常（`64426` → 「你好」，`7445426` → 「时间」） |
| `cyime_greek` | 希腊字母照常出：双拼 `xita` → `[西塔] [θ] [Θ]`，只是达不到「第 3 个候选」那个位置 |

另外 `cyime_datetime` **本身是正常的**：用 `/usr/libexec/` 里的引擎跑 `--redeploy`
时它不报错，只有拿 `build/` 下的构建产物跑才会报——因为构建产物的模块列表里没有
加载 t9。所以「四个组件缺失」其实是三个。

这三条报错留着会掩盖真正的问题（本次排查「输入不了中文」时就被它们干扰过）。
后续处理方向：要么在方案里删掉这三处引用，要么给它们写 Linux 实现。前者成本低、
不损失现有功能，倾向于前者；等真的需要「九键第 3 个候选」这类细节时再补实现。

### 整句模型（t9_ngram.lm）缺失，待模型管理功能补上

**现状**：`t9_pinyin` 方案里写了 `ngram_model: t9_ngram`，但仓库不带这个文件，
三个平台里**只有 Android 装了**。文件缺失时 Rime 自动退回原算法，不报错、不崩，
只是长句的词序偏好变弱（注意：`64486` → 「迷惑」不是缺模型造成的，那个键位本来就是
`mno ghi ghi tuv mno`；「你好」对应 `64426`，没有模型也能正确首选）。

**模型是公开可下载的**，`store/models/index.yaml` 里有登记：

```yaml
id: t9-ngram
name: 整句模型
version: v10d          # 2026-11-29
files:
  - name: t9_ngram.lm
    url: https://www.modelscope.cn/models/Cyletix/cyime-model/resolve/master/sentence-model-v10d.lm
    mirrors:
      - https://github.com/Cyletix/CyIME/releases/download/models/sentence-model-v10d.lm
    sha256: 1e213c5513247a14eac69d4c18e1d14838caba7700840ffbf8ada6635e8ce751
    sizeBytes: 190158296
```

两个源都实测可下（GitHub 镜像返回的 content-length 与 `sizeBytes` 一致）。

**各平台的做法**：

| 平台 | 是否随包 | 分发方式 |
|---|---|---|
| Android | 否 | App 内下载：读远端 `store/models/index.yaml`，装到 `rime/t9_ngram.lm`；首次装轻量版时有「下载整句模型」引导（`SentenceModelPrompt.kt`），完整/精简两档二选一 |
| Windows | 否 | 实测本机 `core/rime-data/` 下**没有** `t9_ngram.lm`，只有 `t9_sentence.onnx`（33.7 MB）。配置里 `ngram_model: t9_ngram` 同样指向缺失文件，也在走 fallback |
| Linux | 否 | 还没有模型管理功能，需要用户手工放 `~/.local/share/cyime-linux/rime/t9_ngram.lm` |

所以「Linux 打不出你好」不是移植缺陷，**Windows 端同样是这个状态**，只有 Android 装了。

**做「模型管理」功能时要补**（对应 M7 清单第 10 项「模型管理」）：

1. 面板里列出整句模型的状态（未安装 / 已安装 + 版本 + 大小）；
2. 从上面两个源下载，校验 `sha256` 与 `sizeBytes` 后落到
   `~/.local/share/cyime-linux/rime/t9_ngram.lm`；
3. 装完触发一次 `--redeploy`，让 Rime 重新读模型；
4. 完整版（181 MB）与精简版（105 MB）两档，与 Android 的界面口径一致；
5. **许可要先确认**：仓库文档写明「部分模型是 CC BY-NC-SA 等非商业许可，打包前
   逐项审计，不直接随安装包分发未确认的模型」。所以模型**不应打进 .deb**，
   只在面板里按需下载——Android 也是这个做法。

另外 `cyime_t9_english.dict.yaml` 也不在仓库里，部署时会报
`dictionary 'cyime_t9_english' failed to compile`，不影响中文九键；做词库管理时
一并处理。

#### 3. 系统与游戏兼容

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 修复键盘列表 | 补系统注册信息，把 CyIME 加入当前用户中文键盘列表 | 不适用（IBus 无此概念，`ibus list-engine` 即列表） |
| 当前系统名称 | 显示系统里的输入法名称 | 占位 |
| 游戏兼容名称 | 把输入法名改成「拼音输入法」，供 Dota2 等按名识别的游戏 | 占位 |
| 恢复 CyIME 名称 | 撤销上面的改名 | 占位 |

#### 4. 主题与定制

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 候选外观预览 | 实时预览当前配色的候选窗 | 已实现 |
| 显示模式 | 浅色 / 深色 / 跟随系统 | 已实现 |
| 配色方案 | 11 套预设，与 Android 同名同色 | 已实现 |
| 候选注释 | 隐藏 / 显示 | 已实现 |
| 候选注释内容 | 拼音 / 释义 / 双拼键位提示 | 已实现（拼音与键位；释义未做） |
| 注释位置 | 下面 / 右边 | 已实现 |
| 显示自造词角标 | 自己打过的词（基础词库原本没有的整词）右上角画小铅笔 | 已实现（两字以上、用户词典 `commit_count > 0` 且不在当前方案基础词典） |

**自造词角标**：设置项的 `candidate.show_created_badge` 由引擎在启动与配置重载时
传入候选窗；`learned_marks.cpp` 单独用仓库 fork 的 librime 头文件访问内部
`Session/Context/Candidate`：取真实候选（整词 `Phrase` 或单成分 `Sentence`），
要求 `commit_count > 0`、汉字不少于 2 个，并用当前方案 `translator/dictionary`
的逆查词典确认基础词典里没有这个词——否则常见词几乎全带角标。画法是
`candidate_renderer.cpp` 在字右侧预留一点宽度画小铅笔（`accent` 色），不压字；
关闭只是不画，学习照常。`reopen_for_redeploy()` 时会清掉逆查词典缓存。
内部接口的源文件只给自己加 fork include 目录，其它引擎代码仍编译 system 公开 API。

#### 5. 布局与显示

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 候选排列 | 横排 / 竖排 / 自动换行 | 已实现（横排） |
| 多行候选 | 展开成表格，方向键移动、数字选本行、空格上屏 | 占位 |
| 每页候选数 | 1–9 或按窗口宽度 | 已实现 |
| 注释位置 | 横排/竖排下不同策略 | 已实现 |

#### 6. 悬浮工具栏

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 显示悬浮工具栏 | 桌面常驻浮动条，可拖动、停靠、锁定 | 已实现（独立进程 `cyime-linux-toolbar`，仅输入框有焦点时显示；默认底部居中） |
| 靠边停靠 / 锁定位置 / 贴底候选长条 | 工具栏吸附与形态 | 已实现（贴底是居中横条；Windows「打字时与候选窗合并成一条」未做） |
| 避开输入区域 | 只避开光标左侧已输入文字 | 已实现（引擎写 `cursor.json`，工具栏轮询后临时挪开） |
| 透明度 | 工具栏与候选窗共用透明度，默认 85% | 已实现（`toolbar.opacity` 同时应用到候选窗） |
| 空闲淡出 | 闲置 10 秒后淡到 20% | 已实现（光标文件 mtime 判断是否在打字） |
| 剪贴板按钮 | Windows 剪贴板 / CyIME 浮窗 两种模式 | 已实现（浮窗结构对齐 Windows：全部/已固定筛选、右键插入/仅复制/固定/删除；系统剪贴板读 Gtk.Clipboard 后发 Ctrl+V，带提示） |

**悬浮工具栏的实现（2026-12-14；图标与交互对齐 Windows 2026-12-15）**

- **进程与自启**：`cyime-linux-toolbar`（GJS + GTK3）是独立进程，装到
  `/etc/xdg/autostart`，随桌面登录启动。`toolbar.enabled` 为 false 时窗口隐藏但
  进程常驻，面板一开开关就显示，不用重新登录。进程独立的好处是卡死/崩溃不会
  把 IBus 引擎拖下水。
- **配置分两处**：`config.json` 的 `toolbar` 段放设置
  （enabled/dock/locked/bottom_bar/avoid_input/opacity/idle_fade_seconds/
  clipboard_mode/expanded）；窗口位置与停靠状态放
  `~/.config/cyime-linux/toolbar-state.json`。分开放是因为面板保存会整份重写
  config.json，位置混进去会被面板用旧值覆盖。
- **窗口**：`Gdk.WindowTypeHint.UTILITY`、无边框、`keep_above`、`skip_taskbar`。
  拖动自己处理 `button-press-event` / `motion-notify-event` /
  `button-release-event`，松手时靠近左右边吸附成竖条（`docked: left/right`），
  贴底时变居中横条（`docked: bottom`）；默认位置是底部居中。换方向后窗口尺寸
  要等一轮布局才更新，所以定位不写在 `applyPosition` 里、也不在初始化时按默认
  的 200×200 尺寸夹一次（会把 state.y 永久改成 652），而是靠 `size-allocate`
  信号延迟重定位，state 只在拖动结束时落盘。
- **松手定位**：拖动过程中 `onMotion` 用「根坐标 - 按下时的偏移」移动窗口；松手时
  `onRelease` 用松手事件的指针坐标反推窗口位置（不用 `win.get_position()`，刚
  move 完可能还是旧值），并且在 `snapAfterDrag` 里先把 `state.x/y` 写成松手位置、
  再调 `applyPosition()`——否则 `applyPosition()` 会按拖动前的旧 state 把窗口拉
  回去，表现就是「松手后跳一下」。
- **圆角与停靠预览**：`.toolbar-root` 圆角 8px（原来 14px 在竖条上两端变成半圆，
  看着太圆）。拖动靠近左右边（或贴底长条开启时的底边）会弹出一个透明窗口画
  蓝色圆角轮廓（`.dock-preview`，44×176 示意竖条），松手即停靠并隐藏；对齐
  Windows 的「靠近边缘出现蓝色轮廓」。
- **收起/展开**：用 Fluent 的 Chevron Left / More Horizontal 图标，不再是文字
  字形 ‹ / ⋯（字形和图标中线对不齐）。
- **标点盒宽 22px**：15px 的「。,」墨迹约 15.5px 宽，16×16 的框刚好贴边，竖排时
  被裁；给宽一点的框并居中。
- **只在输入框里显示**：引擎在 focus_in/focus_out 与 set_cursor_location 时把
  `focused` / `has_cursor` 写进 cursor.json。IBus 对任何窗口焦点都会 focus_in，
  GTK 的非文本窗口（看图器）还会报一个 0×0 的光标；工具栏要求
  `focused && has_cursor && h > 0` 才显示。实测：编辑器里显示、图片查看器聚焦时隐藏。
- **显示窗口不要用 `show_all()`**：聚焦时工具栏「闪一下」的根因就是它——`show_all()`
  会把之前被 `set_visible(false)` 收起的按钮全部重新显示，窗口瞬间从 125px 变宽到
  323px（逻辑像素）；如果工具栏在屏幕右边，窗口管理器会因右缘超出屏幕把它挤到另一
  个 x 坐标，随后 `syncExpandedButtons()` 收回按钮、80ms 后的 `schedulePosition()`
  又挪回原位，于是看到一次「变宽→被挤走→缩回→跳回」。现在子控件只在 `buildToolbar`
  里 `root.show_all()` 一次并按配置同步按钮可见性，显示时走 `win.show()`；隐藏时窗口
  未映射，`applyPosition()` 用 `win.get_preferred_size()`（此时 `get_size()` 还是
  GtkWindow 默认的 200×200，会算错夹边位置）先在隐藏状态摆到最终位置，再 `show()`
  ——映射时就是正确尺寸和位置，不再有过渡帧。
- **图标用 Fluent UI System Icons（MIT），不是系统图标主题**：笑脸 Emoji、剪贴板
  Clipboard、圆环 Circle、月牙 Weather Moon、麦克风 Mic、齿轮 Settings、收起 Chevron Left / 展开 More Horizontal，全部取 `24_regular`；从 SVG 展平成 24×24 多边形存
  `linux/toolbar/icons.json`，工具栏用 Cairo 按 `size/24` 缩放绘制。
  （最初用的是 Windows 程序集内嵌的 Path 几何 + Segoe MDL2 字形轮廓；MDL2 属于
  微软字体、许可上不宜随项目分发，换成 MIT 的 Fluent，形状非常接近。）
  - 图标（DrawingArea）和按钮都设了 `valign/halign CENTER`；不设的话 16px 图标
    会画在按钮内容区左上角，看起来比文字/别的按钮高。
  - 全/半角按钮的图标在 `moon`（Weather Moon）和 `ring`（Circle）之间切换，
    不再用文字字形 ☾/○（字形比图标细、小一截）。
  - 标点「。 ,」/「. ,」用 Pango 画并按墨迹中心对齐（`makePunctIcon`）：直接用
    Gtk.Label 时「。」「，」贴着基线，视觉中心比图标低半格；用 Pango rise 抬
    会把行高一起撑大，工具栏变高。
- **按钮**（顺序对齐 Windows，图标全是 Fluent）：拖动柄 中/英（moon↔ring 全半角）
  。, / .,（标点） 表情 语音 剪贴板 设置 chevron（收起）；收起后只留
  拖动柄 中/英 语音 more（展开）。拖动柄的 2×3 点阵是 Cairo 画的。
  - 中/英：点击切换中英文；右键弹输入方案菜单（10 种方案 + 小键盘九宫格 + 繁体输出）。
  - 全半角 / 标点：点击切换，图标变化，并弹出状态提示「拼音 · 全角 · 中文标点」。
  - 表情：弹出 emoji 网格（取自 opencc 词表的 emoji），点击写入剪贴板并 Ctrl+V。
  - 语音：Linux 端语音转文本尚未移植，按钮保留（对齐图标），点按提示未移植。
  - 剪贴板：CyIME 浮窗 / 系统剪贴板两种模式，右键切换。
  - 设置：启动面板；收起/展开：写 `toolbar.expanded`。
- **GJS 1.80 的两个坑**（改这里容易踩）：
  - `Gdk.Event` 是 union 包装，`event.button` / `event.x_root` 全是
    `undefined`，要 `event.get_button()`（返回 `[ok, button]`）、
    `event.get_root_coords()`（返回 `[ok, x, y]`）。
  - 没有 `Gdk.SELECTION_CLIPBOARD`，取剪贴板要
    `Gtk.Clipboard.get(Gdk.Atom.intern('CLIPBOARD', false))`。
- **避开输入区域**：引擎每次按键/光标更新写
  `~/.cache/cyime-linux/cursor.json`（光标矩形 `x/y/w/h`、光标左侧已输入文字的
  近似宽度 `left`、`focused`、`has_cursor`、当前方案、毫秒时间戳 `ts`）。工具栏每秒
  读：与工具栏矩形重叠就临时挪到光标右侧，放不下再下移；临时挪动只改窗口位置、
  不改 state，所以不会动到保存的位置；`ts` 超过 5 秒视为过期，自动回到原位。
  `left` 用 preedit 字符数 × `font_size` 估算。
- **透明度**：`toolbar.opacity` 同时传给候选窗（`CandidateWindow::apply_opacity`
  → `GtkShell::set_opacity`）。没有合成器的桌面上窗口管理器会忽略，此时设置不报错、
  只是看不出效果。
- **空闲淡出**：光标文件 mtime 一变就当作在打字（也会消掉候选窗的空闲状态），
  鼠标移到工具栏/点击按钮同样恢复。淡到 0.2。
- **剪贴板按钮**：两种模式，右键按钮切换，与 Windows 一致。
  - `cyime`（CyIME 浮窗）：浮窗结构照 Windows 做——标题「剪贴板」+ 全部/已固定
    两个筛选 + 右侧三个按钮（Windows 剪贴板 / 管理 / 关闭），列表每条是主文本加
    时间（MM-DD HH:MM），底部提示「点击插入到当前输入框 · 右键更多操作」，右键菜单
    为插入到输入框 / 仅复制 / 固定（取消固定）/ 删除。宽度固定 372px（Windows 的
    尺寸），高度 340px 滚动。**数据走引擎的 CLI**（`--clipboard-history
    list|pin|remove`）而不是直接读写 JSON：引擎那边有锁，直接改会和它的剪贴板轮询
    线程打架。
  - `system`（Windows 剪贴板）：读系统剪贴板再发 Ctrl+V。**读用 `Gtk.Clipboard`
    而不是 `xclip -o`**——`xclip` 依赖 owner 进程还活着，很多程序交出内容后就退出，
    这时 `xclip` 报「target STRING not available」，看起来像剪贴板是空的（这正是
    「选系统剪贴板没反应」的原因）。粘贴后给一个「已粘贴 xxx」的短提示，剪贴板为空
    时提示「剪贴板为空」，不再静默失败。
- **显示范围**：每 2 秒跑 `ibus engine`，不是 `cyime-linux` 就隐藏；另外按上面的
  焦点条件判断。
- **已知未做**：Windows 的「贴底候选长条」在打字时会和候选窗合并成一条（候选在左、
  按钮在右），Linux 端目前是底部居中的独立横条；语音只有按钮没有后端。

#### 7. 语言与输入方案

### 方案体系与 CyIME 未对齐（2026-12-13 核实）

**这是一处需要纠正的认识错误。** 之前一直把 `rime_ice`（雾凇拼音）当成"上游默认方案"，
凡说"上游方案没有某个 filter"都是在这个错误前提下得出的。实际情况是：**CyIME 不用
雾凇作为默认方案，它有一整套自己的方案体系。**

#### CyIME 的方案体系

Windows 版 `core/rime-data/default.yaml` 的 `schema_list` 有 **77 个方案**：

- **11 种输入法**：全拼、九键、小鹤双拼、五笔、自然码、郑码ABC、加加、搜狗、微软、仓颉、速成
- **每种 7 个档位**：`_3` 到 `_9`，数字是 `menu/page_size`（每页候选数），
  同一输入的 7 个档位只有 `page_size` 和 `schema_id` 不同
- 默认第一个是 **`cyime_pinyin_3`**（CyIME 全拼，每页 3 个候选）

而 Linux 当前的活动方案是 `rime_ice`（雾凇）——**这就不对齐**。

#### 方案依赖的私有资产

`cyime_pinyin_3.schema.yaml` 的 engine 段：

```yaml
engine:
  filters:    [cyime_nine_filter, cyime_datetime, simplifier@emoji,
               simplifier@cyime_symbols, cyime_greek,
               simplifier@traditionalization, uniquifier]
  processors: [ascii_composer, key_binder, speller, selector,
               navigator, express_editor]
  translators: [table_translator@en_exact, table_translator@abbrev,
                script_translator, cyime_nine_date,
                table_translator@english, table_translator@mixed]
```

依赖清单与 Linux 现状：

| 依赖 | 类型 | Linux 是否有 |
|---|---|---|
| `cyime_nine_filter` | 组件 | ❌ 未实现 |
| `cyime_datetime` | 组件 | ✅ t9 插件已注册 |
| `cyime_greek` | 组件 | ❌ （现在是 lua `cyime_greek_letters`，不是同一个） |
| `cyime_nine_date` | 组件 | ❌ 未实现 |
| `cyime_candidate_policy` / `cyime_mixed_input` / `cyime_mixed_order` / `cyime_pins` | 组件 | ✅ 在 `librime_jni` 里，但**没编进 Linux** |
| `cyime_abbrev` / `cyime_english` / `cyime_en_exact` | 字典 | ❌ 不在仓库 |
| `cylm`（`cylm_model.lm`、`cylm_lexicon.cylx`） | 语言模型 | ❌ 不在仓库 |
| `grammar: wanxiang-lts-zh-hans` | 语法模型 | ❌ 不在仓库 |
| `cyime_symbols.json` / `cyime_emoji.json` | opencc | ✅ 在 `app/src/main/assets/rime_chinese/opencc/` |
| `t9_pinyin` 等 13 个方案 | 方案 | ✅ 在 `app/src/main/assets/rime_chinese/` |

**结论**：Linux 缺的不是"某个 filter"，而是 CyIME 整套方案体系——77 个方案模板、
4 个自建组件、3 个字典、语言模型和语法模型。

#### 因此之前几个开关结论要重新看

| 开关 | 之前结论（基于 rime_ice） | 应在 CyIME 方案上重测 |
|---|---|---|
| 繁体输出 | ✅ 有效 | 待测（`simplifier@traditionalization`，应该有效） |
| 显示表情 | ✅ 有效 | 待测（`simplifier@emoji`） |
| 打符号名出符号 | ❌ 无差异 | 待测（`simplifier@cyime_symbols` 是方案自带的） |
| 希腊字母 | ❌ 无差异 | 待测（方案用 `cyime_greek` 组件，不是 lua） |
| 时间日期候选 | ❌ rime_ice 上关不掉 | 待测（方案用 `cyime_datetime`，它读 `_cyime_datetime_off`，**应该能关**） |
| v 模式 | ❌ rime_ice 上关不掉 | 待测（CyIME 方案里没有 `v_filter`，v 模式的实现方式可能不同） |

也就是说：**这些功能很可能是"接上去就能用"，前提是先把方案对齐**。

#### 待办

1. **拿到方案源文件**（已确认可拿）。Windows 安装包的 `core/rime-data/` 下有
   **82 个 `cyime_*.schema.yaml` 源文件**（不带 `__build_info`，第一行注明
   `Generated by scripts/generate-rime-schemas.py (CyIME Windows)`）。
   生成脚本本身不在安装包里，但方案文件够了。`build/` 那份才是部署产物，不要用。
2. **补齐 4 个缺失组件**：`cyime_nine_filter`、`cyime_greek`、`cyime_nine_date`，
   以及把 `librime_jni` 的 4 个组件编进 Linux（它们现在是 Android 专用）。
3. **补齐字典与模型**：`cyime_abbrev`、`cyime_english`、`cyime_en_exact`、
   `cylm_*`、`wanxiang-lts-zh-hans`。
4. 改 Linux 的默认方案：从 `rime_ice` 换成 `cyime_pinyin_3`，并让方案列表按
   11 种输入法 × 7 档位呈现（而不是现在这样 13 个零散方案）。

在此之前，Linux 的 `rime_ice` 只能算"能用雾凇拼音的移植版"，不是 CyIME 的
方案体系。这点必须在文档里说清楚，避免后续继续按错误前提做判断。

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 中文输入方案 | 全拼 / 双拼 / 五笔 / 仓颉 / 速成 切换 | 已实现（经 Rime 方案） |
| 新应用默认中文 | 新窗口默认中文模式 | 占位（IBus 无对应接口，见「系统与游戏兼容」的说明） |
| 繁体输出 | 候选与上屏都转繁体（五笔不变） | 已实现（Rime option `traditionalization`；顺带修了 `s2t.json` 缺 `segmentation` 的 bug，见下） |
| 打符号名出符号 | 打「加号」「摄氏度」出 +、℃ | 部分（开关与代码就位，但 rime_ice 上无可见差异，需 CyIME 自带方案，见下） |
| 候选里显示表情 | 打「开心」「生日」出 emoji | 已实现（Rime option `emoji`） |
| 希腊字母 | xita 出 θ、pi 出 π | 部分（第 3 个候选达不到，rime_ice 上只影响第 5 个，见下） |
| 时间日期候选 | 打「时间」出当前时间、日期、星期 | 已可用（rime_ice 常开 `date_translator`，`rq`/`sj`/`xq` 实测正常，无需开关） |
| v 模式 | 全拼里打 v 进入数字/算式/日期模式 | 已可用（方案自带 `lua_filter@*v_filter`，没有独立开关语义） |
**中文输出四项开关的实测结果（2026-12-12）**

「语言与输入方案 › 中文输出」新增四个开关。四个都是 Rime option，改开关即时生效
（不用部署、不用重启）。但**只有当前方案声明了对应的 simplifier/filter 才看得见效果**。

| 开关 | option 名 | rime_ice（默认方案）实测 |
|---|---|---|
| 繁体输出 | `traditionalization` | ✅ 有效（`电脑`→`電腦`，`点那`→`點那`） |
| 候选里显示表情 | `emoji` | ✅ 有效（`kaixin` 候选里多出 `😄`） |
| 打符号名出符号 | `cyime_symbol_names` | ⚠️ 无可见差异（见下） |
| 希腊字母 | `cyime_greek_letters` | ⚠️ 差异很弱（见下） |

**这轮最重要的收获是修了一个数据 bug。**

`app/src/main/assets/rime_chinese/opencc/s2t.json` 缺 `segmentation` 段，
而系统 opencc 1.1.7 要求必须有它。缺了之后 `opencc_open` 直接失败，而 librime 的
`Simplifier::Apply` 里是这么写的：

```c
if (!opencc_) {
    return translation;   // 静默返回原文，不报错、不打印日志
}
```

所以繁体开关「设了 option、部署也正常、就是没反应」。修复是补上 `segmentation`：

```json
"segmentation": {
  "type": "mmseg",
  "dict": {
    "type": "group",
    "match_policy": "union",
    "dicts": [
      { "type": "ocd2", "file": "STPhrases.ocd2" },
      { "type": "ocd2", "file": "STPhrases_GeneratedFromRegionalPhrases.ocd2" }
    ]
  }
}
```

排查时用 `opencc_open()` 直接加载各配置对比，一眼就能定位：`s2tw.json` 能转、
`s2t.json` 不能，两者差别就在这个段。

**剩下两项为什么效果不佳**

`cyime_symbols` 和 `cyime_greek_letters` 是 CyIME 自己方案里的 filter，上游的
`rime_ice` 没有声明。用 patch 手动挂上去（`rime_ice.custom.yaml` 里
`engine/filters/@before 0` / `@after last` + 补 `cyime_symbols` 段）能挂成功，
但实测：

- **符号名**：开关前后候选完全一样。`jiahao` 的第 2 个候选本来就是 `+`，那是
  Rime 自己的符号表提供的，不是 `cyime_symbols` 的功劳。也就是说在 rime_ice 上
  这个开关即使接上了也没有额外价值；
- **希腊字母**：只有第 5 个候选从 `洗` 变成 `θ`，前 4 个不变；而 CyIME 文档说的
  是「第 3 个候选是 θ Θ」——在 rime_ice 里达不到这个效果。

结论：这两项要真正可用，得让用户切到 CyIME 自带方案（t9_pinyin 等），或者把
CyIME 的整套 filter 链搬进 rime_ice（会改变上游方案的排序，风险大，暂不做）。
面板里这两项的说明文字已经写明「需要方案声明对应 filter」。

**时间日期候选不需要开关。** rime_ice 已经常开 `date_translator`，实测 `rq`→
`2026-12-12`、`sj`→`23:00`、`xq`→`星期六`，功能本来就可用，所以没做开关。

**v 模式也不需要开关。** 它是全拼方案的 speller 行为（`lua_filter@*v_filter`），
打 `v` 开头自然是数字/符号模式，没有独立的开关语义。


#### 8. 词库管理

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 与手机共用词库 | 导入 CyIME JSON / 搜狗 SCELL / 百度 / QQ / Gboard zip / 微软 dctx | 已实现文件导入（与手机版共用这批格式）；在线词库/手机同步未做 |
| 导入词库 / 应用词库 / 导出我学到的词 | 三个动作按钮 | 已实现：导入并在列表勾选、点「应用词库」生效、导出学习词为文本 |
| 内置词库 | 明日方舟 / Dota2 / CS2 / 抽卡游戏 / 原神 / 崩坏 等 19 个开关 | 已实现：开关生成 pack 并部署生效 |
| 我的短语（自定义短语） | 编码 + 短语、添加、搜索、导入导出 | 已实现新增、编辑、删除、搜索、UTF-8 文本导入/导出 |
| 词条计数 | 每个内置词库显示「分类 · N 词」 | 已实现：按 `.dict.yaml` 条目实时计数 |
| 在线词库 / 候选管理 | 搜狗分类词库；删除与恢复、九键不再推荐 | 占位 |

**扩展词库 / 导出我学到的词（第 3 阶段）**

- 面板卡片「扩展词库 › 与手机共用词库」：导入词库 / 应用词库 / 导出我学到的词。
  导入的词库列在卡片下半部分，每行有复选框、名称、「N 个词 · 已应用/未应用」和「移除」。
  勾选只改选择（`dictionaries.json` 的 `selected`），点「应用词库」才写 pack、部署并改
  `applied`；已应用的词库要先取消勾选并应用后才允许移除。
- 解析在 `linux/engine/src/dictimport.cpp`，从 Android `TxtCellDictionary` /
  `ScelDictionary` / `DictionaryImportFormats` / `JsonCellDictionary` 移植了这些格式：
  - 文本：`词 拼音`、`拼音 词`、`词<TAB>拼音<TAB>权重`（也认 Rime 用户库快照里的 `c=N`）；
    拼音可带空格、撇号、`|`、声调数字或连写（`nihao` → `ni hao`，用 413 音节表 DP 切分，
    音节数必须等于字数）。编码支持 UTF-8、UTF-16（带 BOM）和 GB18030。
  - Rime `.dict.yaml`：读 `...` 表头后的正文，支持 `columns: text/code/weight`（缺省 0/1/2），
    权重可为小数（四舍五入）。
  - CyIME JSON（`format: cyime.dictionary.v1`，`zh`/`pinyin`）、搜狗 SCEL（≤16 MB / 25 万条）、
    微软拼音 `.dctx`（去掉声调数字）、Gboard 导出的 zip（取 `dictionary.txt` 或首个 `.txt`）。
  - 没有拼音的行跳过并计入 `skipped`；纯英文词也先跳过（Android 的英文候选/注音未移植）。
  - 实测：6 种格式各生成一个测试词库均解析成功；文本词库有一条「入口测试 / ru kou ce shi」，
    应用后输入 `rukouceshi` 候选首位是「入口测试」。
- 存储：规范化词表放 `~/.local/share/cyime-linux/dictionaries/cell_local_<sha256前24位>.dict.yaml`，
  状态文件 `~/.local/share/cyime-linux/dictionaries.json`（`imports` / `selected` / `applied`）。
  应用时把 applied 的词表拷进用户 Rime 目录为 `cell_local_<id>.dict.yaml`，和内置词库共用
  `user_cyime_builtin_cells` pack（`import_tables` 依次列出启用的内置词库和导入词库）。
  应用导入词库时若内置词库还没有 `cyime-builtins.json`，先按当前 `cyime.dict.yaml` 的内置项
  （当前是明日方舟）落一份状态，再统一受管。
- CLI：`--dictionary import <file>`（stdout 返回 `{id,name,count,skipped}`）、
  `select-import <id> <0|1>`、`remove-import <id>`、`apply`；`status` 增加 `imports` 和
  `imports_pending`。只有 `apply` 会部署并写 reload 标记；`select/remove/import` 很快，不部署。
- 导出我学到的词：`--dictionary export-learned <out.txt>` 把
  `~/.local/share/cyime-linux/rime/cyime.userdb` 复制成缓存快照，用 LevelDB C API 遍历、
  `rime::UserDbValue::Unpack` 取 `commits > 0` 的词，按 `词<TAB>拼音<TAB>次数` 降序写 UTF-8
  文本；同一个「词 + 编码」的次数相加。当前导出的是 `cyime.userdb`（全拼/双拼/九键共用的主
  词典用户库），其它方案的用户库不导出。为此 Linux 构建链接了 `libleveldb`。
- **调试坑**：用 `--dictionary` 部署必须用安装版 `/usr/libexec/cyime-linux/cyime-linux-engine`。
  构建目录的 `build/cyime-linux-engine` 链接系统 librime 1.10，而安装版用
  `/usr/libexec/cyime-linux/librime.so.1`（fork 1.17）；用构建版部署后运行中的引擎会报
  `Error loading prism for dictionary 'cyime'`、无法出候选。调试时先 `install-engine.sh`，
  再一律走安装版 CLI。

**内置词库（第 2 阶段）**

- 目录、名称、分类与 Android `CellDictionaryCatalog` 一致（19 个）。资产由 CMake
  安装到 `/usr/share/cyime-linux/schemes/cell_dictionaries/`。
- 启用列表存在 `~/.local/share/cyime-linux/cyime-builtins.json`。首次没有状态文件时，
  从用户 `cyime.dict.yaml` 的 `import_tables` 检测已内置的 `cell_builtin_*`（当前安装包含
  明日方舟），所以首次打开显示明日方舟开启、其余关闭，和既有输入行为一致。
- 切换开关后，引擎 `--dictionary set-builtins <json>` 把选中的 `cell_builtin_*.dict.yaml`
  拷进用户 Rime 目录，生成 `user_cyime_builtin_cells.dict.yaml`（`import_tables` 列出选中的
  词库），并在使用 `cyime` 主词典的方案（全拼、各双拼、九键）`*.custom.yaml` 的受管块里加
  `translator/packs/+: ["user_cyime_builtin_cells"]`。首次受管时从用户 `cyime.dict.yaml`
  摘掉 `cell_builtin_arknights`，让明日方舟和其它内置词库统一由 pack 控制；全部关闭时移除 pack
  与该补丁。五笔、仓颉、速成不受影响。
- 实测：启用 Dota2 后 `majina` 候选首位出现「马吉纳」。
- Android 的 `.en.txt` 英文词表与英文候选尚未接入（只拷/导入中文 `.dict.yaml`）。

**我的短语（第 1 阶段）**

- 存在 `~/.local/share/cyime-linux/rime/cyime_phrases.txt`（Rime table：
  `词汇<Tab>编码[<Tab>权重]`）。**没有**复用 `custom_phrase.txt`：那是 rime-ice 模板，
  自带 35 条示例短语（`u` → 有、`ig` → 一个），直接启用会改变正常输入。因此短语翻译器用
  `user_dict: cyime_phrases` 的 stabledb；旧 `custom_phrase.txt` 原样保留。
- 面板：编码（1–32 位小写字母）+ 短语文本；添加、编辑、删除、按短语或编码搜索；首次是空列表
  （与 Windows「0 条短语」一致）。编辑已有短语时保留原权重，新加的短语不写权重。
- 保存后引擎 `--dictionary set-phrases <json>` 写 `cyime_phrases.txt`，并给使用 `cyime`
  主词典的方案在 `*.custom.yaml` 受管块里注入
  `engine/translators/@before 0: table_translator@custom_phrase` 与 `custom_phrase` 配置；
  短语清空时移除该翻译器。
- 编码按**实际键入的输入码**匹配：全拼直接填全拼编码；双拼/九键没有移植 Android
  `keyedPhrases` 那种把全拼编码自动转换成双拼/九宫格编码的逻辑。
- 导入与导出（面板「导入与导出」区块，Windows 同名）：UTF-8 文本，每行
  `编码<Tab>短语`，最多 1,000 条。`--dictionary export-phrases <txt>` 把当前短语按
  `编码<TAB>短语` 写出（不含权重）；`--dictionary import-phrases <txt>` 严格校验：
  编码为 1–32 个小写字母、每行必须有 Tab、短语非空且不含多余的 Tab/换行、文件不超过
  4 MB；支持 UTF-8（可带 BOM），跳过空行和 `#` 注释行。任意一行格式有错即整批拒绝，
  不改现有数据；按（词, 编码）去重后追加合并到现有短语，合并后超过 1,000 条也整批拒绝；
  新增短语不带权重。成功（或有新增时）会 reconcile、部署并写热重载标记，返回
  `{"added":N,"total":M}`；`added=0` 仍算成功。实测导入 2 条、重复合并只新增 1 条、
  非法 Tab/大写编码被拒且原文件 hash 不变、998+3 条超限被拒。
- 实测：`zzztest` →「新短语」排第一候选；面板添加后候选立即生效。

**实现要点 / 坑**

- 引擎新增 `--dictionary status | set-phrases <json> | set-builtins <json>`
  （`linux/engine/src/wordbook.{h,cpp}`）。`set-*` 修改文件后在同一个进程里用
  `RimeEngine::initialize()` 做完整部署；`initialize()` 已经 `start_maintenance(True)`，
  不要再调 `redeploy()` 做第二遍（实测 15s → 7.8s）。部署完成后写
  `~/.cache/cyime-linux/rime-reload` 标记。
- 运行中的引擎每 300 ms 检查该标记；**正在组码时不打断**，等用户选完词（组码清空）再重载。
  重载走 `RimeEngine::reopen_for_redeploy()`：`api_->finalize()` → `rime_get_api()` →
  `setup/initialize`（不再跑 maintenance）→ `load_t9_hooks()` →
  `refresh_deployed_schemas()` → `ensure_session()` → `select_schema(previous)`，然后主循环
  `apply_config(g_config)` 恢复选项。只 `select_schema` 同一个 id 不够：librime 的
  ConfigComponent 按配置 id 缓存已编译的 schema，新短语/词库不会出现（实测要重启引擎才生效）。
  整个 Rime 重开不重启 IBus 进程；改短语、开关词库后即时生效（实测）。
- 方案补丁写在 `<schema>.custom.yaml` 的受管块
  `# >>> CYIME MANAGED DICTIONARY PATCH` … `# <<< CYIME MANAGED DICTIONARY PATCH` 里，
  保留用户其它内容；受管块为空且只剩 `patch:` 时删除该 custom 文件。
- 设置面板用 `Gio.Subprocess.communicate_utf8_async` 异步调引擎 CLI，部署期间禁用控件并显示
  「正在应用词库，编译时请暂缓输入…」；完成后重读 `--dictionary status` 并重建页面。页面初始
  从 `--dictionary status` 读取数据，不解析 Rime 配置。
- 实测中的部署日志会打印 `lock cyime.userdb/LOCK: Resource temporarily unavailable`（运行中
  引擎持有用户库锁），不影响部署与生效。

#### 9. 智能联想

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 上屏后显示联想 | 本地公共语料 + 个人学习，只读当前输入位置 | 占位 |
| 连续联想 | 选一次后继续提供下一个词 | 占位 |
| 记录个人学习 | 仅记录成功上屏的文字 | 占位 |
| 个人学习权重 | 滑条，默认 70% | 占位 |
| LCCC 本地基础模型 | 1919 组上下文、29245 条续词 | 占位 |
| 个人续词方案 / 神经网络模型 | profile 条目、ONNX 小模型 | 占位 |

#### 10. 模型管理

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 管理联想 | 打开智能联想页 | 占位 |
| 模型存放位置 | 显示并可改路径 | 占位 |
| 语音模型状态 | 缺哪些模型、哪些可用 | 占位 |
| 下载 / 使用已有文件 / 来源与许可 | 每个模型的三个动作 | 占位 |
| **整句模型（t9_ngram.lm）** | 配置里指向它，但本机实测未装，走 fallback | 未装，走 fallback。模型公开可下，**做这个页面时一并补上**，详见下文「整句模型（t9_ngram.lm）缺失」 |

#### 11. 语音转文本

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 当前语言 | 中文 / 其他 | 占位 |
| 识别模型 | Paraformer / Zipformer / SenseVoice | 占位 |
| 二次修正 | SenseVoice 自动识别并纠正中英文 | 占位 |
| 输入设备 | 选麦克风 | 占位 |
| 声音处理 | Windows 系统降噪 / 声卡处理 | 不适用（Linux 走 PipeWire/PulseAudio） |

#### 12. 手机与电脑互联

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 连接状态 | 等待重连 / 已连接，记住上次设备 | 占位 |
| 同步剪贴板 | 开关 | 占位 |
| 同步方向 | 双向 / 单向 | 占位 |
| 我的设备 | 设备列表、开关、更多菜单 | 占位 |
| 连接新手机 / 高级设置 | 扫码配对与高级项 | 占位 |

> 注：跨网络剪贴板同步已由 M6 的 WebDAV 通道实现，本项要补的是**局域网直连**那条路。

#### 13. 剪贴板（已完成，见下节）

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 工具栏剪贴板按钮 | 两种模式 | 占位（随「悬浮工具栏」做） |
| 保存剪贴板历史 | 开关 | 已实现 |
| 数量上限 / 保留时间 | 300 条 / 30 天，同步来的另有 100 条 | 已实现 |
| 搜索 / 全部 / 已固定 | 筛选 | 已实现 |
| 添加当前剪贴板 / 清空未固定 | 动作 | 已实现 |
| 条目操作 | 复制 / 固定 / 编辑 / 删除 + 复选框批量删除 | 已实现 |
| 手机与电脑（同步当前剪贴板） | 连接设置 | 占位（随「手机与电脑互联」做） |
| 图片与文件类条目 | 支持图片 | 未做 |

#### 14. 备份与恢复

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 导出配置和短语 | 键盘、主题、候选设置与自定义短语 | 已实现：ZIP 含 `config.json` 与 `rime/cyime_phrases.txt` |
| 包含个人词库与学习数据 | 导出时带扩展词库与打字记录 | 已实现：开关 `config.backup.include_personal`（默认开）；带 `*.userdb`、扩展词库状态/文件、内置词库开关，恢复时与本机合并 |
| 恢复已有备份 | 恢复前自动备份当前配置 | 已实现：自动备份到 `backups/before-restore-*.zip`；配置/短语替换，个人数据合并；恢复后 reconcile + 部署 + 热重载 |
| 词库管理 / 学习管理 | 跳转各自页面 | 词库管理跳转已实现；学习管理跳到智能联想占位页（该页未移植） |
| 云备份 | 尚未接入 | 页面显示「尚未接入云端备份服务。」 |

**Linux 本地备份（v1）**

- 备份包是 ZIP（stored，不压缩）：`cyime_backup/manifest.json`（`format: cyime.linux.backup.v1`、
  `created_at`、`includes_personal`）、`config.json`（`~/.config/cyime-linux/config.json`）、
  `rime/cyime_phrases.txt`（我的短语；即使为空也写，恢复时会清空）。
  勾选个人数据时另带 `dictionaries.json`、`dictionaries/*`、`cyime-builtins.json`
  和 `rime/userdb/<name>/...`（所有 `*.userdb` 目录，跳过 LOCK/LOG）。
- 不备份：剪贴板历史（`clipboard-history.json`）、模型文件、`webdav.json`/连接凭据、
  `toolbar-state.json` 等运行时状态。`config.json` 本身不含凭据。
- CLI：`cyime-linux-engine --backup export <zip> [0|1]`、`--backup restore <zip>`，
  stdout 返回 JSON（`auto_backup`、`userdbs_merged` 等）。设置页「导出备份 / 选择备份并恢复」
  异步调用它们；导出默认名 `CyIME-backup-YYYYMMDD-HHMM.zip`。
- 恢复流程：
  1. 校验 ZIP 路径安全（拒绝绝对路径、`..`、反斜杠）、manifest、`config.json` 和词库状态 JSON；
  2. 先在 `~/.local/share/cyime-linux/backups/before-restore-YYYYMMDD-HHMMSS.zip`
     自动备份当前状态（若要恢复的备份含个人数据，自动备份也带个人数据）；
  3. 写回设置文件和我的短语；
  4. 个人数据：Rime userdb 与本机逐库合并（同一 key 的次数相加、`dee` 取较大者、
     所有词刷新到新的 tick；本机和备份独有的词都保留）；扩展词库状态与内置词库开关取并集，
     备份里的规范化词表并入本地 `dictionaries/`；
  5. `wordbook::reconcile()` 重新生成 `.custom.yaml`/pack，`RimeEngine::initialize()`
     完整部署并写 reload 标记；运行中的引擎会重开 Rime（关闭旧 userdb、打开合并后的新库），
     配置文件由引擎的 config monitor 重载。
- 合并/恢复时踩过的坑：LevelDB 的 `LOCK` 不能复制（数据库关闭后可能已经消失，会让复制
  误判失败）；新 userdb 必须先在旁边准备成完整 staging 目录，成功后再替换旧库——曾经的
  顺序是「先删旧库、再复制新库」，复制失败会丢掉当前学习词库（测试时用恢复前自动备份救回）。
  `leveldb_open` 新建输出库前，父目录要先 `mkdir -p`。
- 设置面板恢复成功后会重新 `loadConfig()`、更新三路合并的 `baselineConfig` 基线并刷新主题，
  避免面板下一次保存把恢复前的内存值写回；部分页面的控件显示需要重新打开面板才完全刷新。
- 同一份个人备份恢复两次，次数会相加（例如 `的` 275 → 550）——这是「与本机合并」的语义。
- 联想学习目前 Linux 未移植；Windows 的 `learning*.tsv` 不在 Linux 备份范围。

#### 15. 扩展与插件

| 功能点 | Windows 行为 | Linux 现状 |
|---|---|---|
| 桌面插件加载器 | 尚未接入 | 占位 |
| 输入方案 / 模型 / 插件市场 | 分别核验来源与版本 | 占位 |

#### 建议的实现顺序

按「日常使用价值 ÷ 工作量」排序，前四项做完基本可以日用：

1. **键盘与输入**里的纯 Rime 配置项（成对符号、全角、实体小键盘九宫格）——不涉及新窗口，
   改 `config.json` 与 Rime 的 `key_binder` / `punctuator` 即可，成本最低；
2. **语言与输入方案**的开关类功能（繁体、符号名、表情、时间日期、v 模式）——同样是 Rime
   配置层的能力，Linux 端已有 `config.json` 通道；
3. **词库管理**（导入/导出/内置词库开关）——复用 Rime 的用户词库目录；
4. **备份与恢复**——纯文件操作，无外部依赖；
5. **智能联想**——需要先定联想词库的格式与存放位置；做完才能接「键盘与输入」里的
   「上屏后的联想」和「没有对应编号」；
6. **悬浮工具栏**——工作量最大，涉及新窗口、拖动、吸附、透明度与淡出动画；剪贴板按钮
   和「键盘与输入」里的工具栏入口都挂在它下面；
7. **语音转文本 / 模型管理**——依赖 ONNX 与音频栈，Linux 端要另选后端；快捷键里的
   Ctrl+Shift+H、语音单键、Ctrl+Shift+Alt+F9 都依赖这一项；
8. **手机与电脑互联**——局域网直连 + 配对协议；
9. **系统与游戏兼容 / 扩展与插件**——前者多为 Windows 专属，后者等上游接口稳定。

**关于快捷键**：Windows 那组全局快捷键（语音、字幕、打开设置）在 Linux 上不宜由输入法进程
自己抢——IBus 引擎不该注册全局热键。合理做法是让用户用桌面环境的「自定义快捷键」绑定到
`cyime-linux-settings` 或未来的语音开关命令，面板里只做说明与检测。中英文切换则本来就由
IBus 的 `Super+Space` 承担，「Ctrl+空格」「单按 Shift」「单按 Ctrl」这三项需要先确认 IBus
能否拦截单键，再决定是否实现。

### M6 的实现来源与后续对齐

M6 的同步协议**参照 Android 端实现**，不是自创的格式：

| 依据 | 位置 |
|---|---|
| 同步码格式、加密信封 | `app/src/main/java/com/kingzcheung/xime/clipboard/sync/ClipboardRelay.kt` |
| 中转目录布局 | `.../clipboard/sync/WebDavRelayStore.kt` |
| WebDAV 客户端与 PROPFIND | `app/src/main/java/com/kingzcheung/xime/webdav/WebDav.kt` |
| 明文传输（早期方案） | `.../webdav/WebDavClipboardTransport.kt` |
| 序号规则 | `.../clipboard/sync/ClipboardClock.kt` |

字段名、`hash` 算法（SHA-256 小写 hex，以文本重算）、AES-256-GCM 的 AAD
（`"CYR1\n<组>\n<设备>"`）、路径分段编码都逐字节对齐，所以同一账号下手机、
Windows 端和 Linux 端能直接互通，网盘上只有密文。

**后续对齐计划**：**Android 端是功能最完整的一侧**（语音、手写、OCR、字幕、整句模型
等只在那边）。Linux 端逐项对齐的是 **Windows 版**，原因是它同为桌面端——键盘、鼠标、
多窗口、系统级输入法框架都能一一对应，Android 那套触屏与移动端假设搬不过来。
对齐 Windows 版是形态选择，不是因为它功能最多。当前已知的差距记录在
[development.md](development.md) 的「当前限制」里。

### 当前技术路线

| 层 | 现状 | 目标 |
|---|---|---|
| 输入引擎 | librime + IBus，方案清单由 `schemes` 模块管理 | 保持不变 |
| 候选窗内容 | cairo + pango 渲染层，已与工具包解耦 | 保持，视觉迭代只改渲染层 |
| 候选窗外壳 | GTK3 弹窗（`candidate_shell_gtk`） | M9 换 XCB 覆盖窗口，输入路径不再依赖 GTK |
| Wayland | 无 | M8 新增 `WaylandShell`，复用同一渲染层 |
| 设置面板 | GJS + GTK3 + 独立 CSS | M9 迁 GTK4 + libadwaita，控件与主题交给框架 |
| 方案分发 | `.deb` 内置 37 MB 方案资源，可用 `--uninstall` 卸载 | 保持 |

候选窗之所以不继续押在 GTK3 上：它在输入路径上，工具包会带来启动、主题和
输入法循环依赖的成本；fcitx5 自绘、GNOME Shell 用 Clutter/St 都是这个原因。
GTK3 只作为「第一个可用的外壳」，分层完成后替换成本已经收敛到
`candidate_shell_*` 三个文件。

### M4 遗留问题（已在 M5 中修复）

发布 v0.1.0 之后实测发现一个打包缺陷，v0.1.1 已修复，记录如下备查：

**`.deb` 的数据依赖写错，干净系统上会装出一个“哑巴”输入法。**

- 声明的是 `Recommends: librime-data`，但该包只有 changelog/copyright，
  **不含任何词库文件**（`/usr/share/rime-data` 由其它包提供）
- 真正的词库是：`rime-prelude`（`default.yaml` 等，必需）、`rime-essay`、
  `rime-data-luna-pinyin`（会拉入 `rime-data-stroke`），压缩合计约 12 MB、
  装完约 34 MB
- 后果：在没有这些包的机器上 `dpkg -i` 成功后，`ibus list-engine` 能看到
  `cyime-linux`、也能选中，但**打任何拼音都没有反应，且不报错**

空数据目录下的实测结果（共享目录指向空目录）：

```text
create_session   -> 成功
get_schema_list  -> ok=0 size=0      # 0 个方案
select_schema    -> 1                # 竟然返回成功
commit after 输入 -> (none)          # 打不出字
```

修复情况：

1. `build-deb.sh`：`Recommends: librime-data` 改为
   `Depends: rime-prelude, rime-essay, rime-data-luna-pinyin` ✅
2. 引擎启动时检查数据目录，缺失即写 ERROR 并提示要安装哪些包 ✅
3. 「语言与输入方案」页在方案数为 0 时显示「未找到任何输入方案」+ 安装命令 ✅

已在真实 `dpkg` 安装路径下复核依赖可解析。

## 12.5 候选窗分层

早期实现把窗口、布局、绘制、事件混在一个 `CandidateWindow` 里，导致换窗口后端
等于重写。现在拆成三层：

```text
CandidateWindow        门面：持有内容与样式，调度重绘，不含任何工具包类型
├── Renderer           cairo + pango 绘制成位图，并回报可点击矩形
└── Shell              平台窗口：放图、转发指针事件
    ├── GtkShell       当前实现（GTK3 override-redirect 弹窗 + GtkImage）
    ├── XcbShell       计划：XCB 覆盖窗口，无工具包依赖
    └── WaylandShell   计划：M8，input-popup / layer-shell
```

| 文件 | 职责 |
|---|---|
| `candidate_model.h` | 内容、样式、命中矩形，纯数据 |
| `candidate_renderer.{h,cpp}` | cairo/pango 绘制与测量，无 GTK |
| `candidate_shell.h` | 窗口接口 + `Shell::create()` 工厂 |
| `candidate_shell_gtk.{h,cpp}` | GTK3 外壳 |
| `candidate_window.{h,cpp}` | 门面 |

约束：

- 渲染层不 include gtkmm，外壳不 include rime，门面不 include gdk
- 缩放因子由外壳提供（`scale_factor()`），渲染层按设备像素出图，
  外壳用 `cairo_surface_set_device_scale` 交给窗口系统；走 GdkPixbuf
  会丢掉缩放信息，HiDPI 下弹窗会按 2 倍绘制
- 命中矩形由渲染层产出，外壳只做「坐标 → 矩形」的查表

### 为什么当初选 GTK3，以及它的边界

GTK3 的价值在于**快速把 Windows 版的视觉做出来**：Pango 文本整形、CSS 圆角、
现成的输入事件。它不是输入法候选窗的常规选择——fcitx5 自绘、GNOME Shell 用
Clutter/St，原因都是候选窗属于输入路径，工具包在路径上会带来启动、主题、
输入法循环依赖等成本。

因此定位是：GTK3 外壳是**能用的第一个后端**，不是终点。分层完成后，
XCB 外壳可以只做「覆盖窗口 + 贴图 + 事件」三件事，去掉 GTK；
Wayland 同理。设置面板则是另一个问题：它低频、独立、需要标准控件，
适合迁 GTK4 + libadwaita。

## 13. 风险与未决

- **Wayland 定位**：GTK3 只解决 X11；Wayland 需要 input-popup 协议或 IBus panel 回退，工作量要单独估。
- **GTK3 维护状态**：功能稳定但不再新增。候选窗已按「渲染层 / 窗口外壳」分层，
  换成 XCB 或 Wayland 外壳不需要动引擎；设置面板低频、独立，计划迁 GTK4 + libadwaita。
- **GJS 运行时**：GNOME 默认带 GJS，KDE/最小安装不一定；打包时显式依赖 `gjs`，启动失败要给出明确提示。
- **C++ UI 成本**：候选窗用 gtkmm3，开发/迭代速度比 GJS 慢一些；如果 UI 迭代成为瓶颈，可以把候选窗拆成独立的 GJS/GTK3 进程，通过 Unix socket 通信，但这是备选，不是当前目标。
- **上游 Linux 进度**：官方站点显示 Linux 处于“开发验证”，社区还有 PyQt6 预览分支；本项目是独立非官方实现，需持续注意命名、包名和功能重叠，不冒充官方。
- **Lua 方案兼容**：CyIME 方案大量使用 `lua_translator` / `lua_filter`，发行版 librime 的版本和插件行为可能和 Android 不一致；出现差异时切换到仓库内 pinned 的 librime + librime-lua。
- **模型与词库许可**：部分模型是 CC BY-NC-SA 等非商业许可，打包前逐项审计，不直接随安装包分发未确认的模型。
- **最终命名**：应用名、包名、版本号尚未定；发布前必须避开官方 `com.cyletix.cyime`、官方版本号和官方签名。
- **Fcitx5**：首版不做；引擎层避免和 IBus 绑定过深，为以后留接口，但不为未实现的目标过度设计。
- **雾凇拼音（M5）**：rime-ice 依赖 `lua_translator` / `lua_filter` 和较新的 librime。
  发行版的 librime 版本可能不够，届时二选一：要求安装 `librime-plugin-lua`
  并给出最低版本，或随包提供 pinned 的 librime。另外 rime-ice 词库体积会明显
  增大安装包，需要决定是随包分发还是作为数据包单独提供。
- **剪贴板同步与 WebDAV（M6，已实现，两处与最初设想不同）**：凭据没走
  libsecret/keyring，而是单独放在 `~/.config/cyime-linux/webdav.json`（权限 0600）——
  keyring 在无桌面会话的机器上不一定可用，0600 文件是更稳的基线，后续可以再加
  keyring 作为可选后端。冲突策略是「远端覆盖本地、按 hash 去重」而不是时间戳比较：
  两端只有一份 `current.json`，谁最后写入谁生效，`applied_hash` 防止拉下来的内容
  被回推。离线队列还没做，推送失败只记日志、下次剪贴板变化时重试。
  剪贴板内容属于敏感数据，默认关闭同步。

## 14. 参考

- [IBus](https://github.com/ibus/ibus)：输入法框架与 panel；
- [librime](https://github.com/rime/librime)：Rime 引擎；
- [GTK3 文档](https://docs.gtk.org/gtk3/)：窗口、CSS、Gdk；
- [gtkmm3](https://www.gtkmm.org/)：C++ GTK3 绑定；
- [CyIME 上游](https://github.com/Cyletix/CyIME)：词库、方案和交互参考；
- [CyIME 官方站点各平台进度](https://cyletix.github.io/CyIME/#platforms)：官方 Android/Windows/Linux 状态；
- [tuxKOH/CyIME Linux 预览分支](https://github.com/tuxKOH/CyIME/tree/feat/linux-desktop-preview)：社区 IBus + PyQt6 预览，仅作参考。
