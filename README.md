<div align="center">
  <img src="app/src/main/res/drawable-nodpi/desk_icon.png" alt="SpatialHelm Icon" width="96" />
  <h1>SpatialHelm · Agent 主控台</h1>
  <p><strong>面向 PICO Space Pro 的原生空间 AI Agent 控制中心</strong></p>
  <p>
    <img alt="Version" src="https://img.shields.io/badge/version-0.5.1-4273B8?style=flat-square" />
    <img alt="Platform" src="https://img.shields.io/badge/host-macOS%20tested-111111?style=flat-square&logo=apple&logoColor=white" />
    <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0.0-7F52FF?style=flat-square&logo=kotlin&logoColor=white" />
    <img alt="PICO Spatial SDK" src="https://img.shields.io/badge/PICO%20Spatial%20SDK-6.3.4-00A4FF?style=flat-square" />
    <img alt="Android" src="https://img.shields.io/badge/Android%20API-35-3DDC84?style=flat-square&logo=android&logoColor=white" />
    <img alt="Node.js" src="https://img.shields.io/badge/Node.js-26-339933?style=flat-square&logo=nodedotjs&logoColor=white" />
    <img alt="License" src="https://img.shields.io/badge/license-MIT-blue?style=flat-square" />
  </p>
  <p>
    <a href="#核心特性">核心特性</a> ·
    <a href="#架构一览">架构一览</a> ·
    <a href="#支持的引擎">支持的引擎</a> ·
    <a href="#快速开始">快速开始</a> ·
    <a href="#权限模式">权限模式</a> ·
    <a href="#日常使用">日常使用</a> ·
    <a href="#安全与隐私">安全与隐私</a>
  </p>
</div>

---

**SpatialHelm** 是一款为 **PICO Space Pro** 打造的原生空间应用（Kotlin 2.0 + Compose + PICO Spatial SDK 6.3.4），配合每台电脑上运行的轻量 **Node.js 桥接服务**（无第三方 npm 依赖），让你在空间环境中统一查看、分组、审批和续接本机上的多个编程 Agent 会话。

> [!NOTE]
> - **平台说明**：电脑端桥接服务、钩子配置与 USB 配对安装流程**目前仅在 macOS 上测试过**（Windows / Linux 尚未实测）。
> - 本仓库仅提供源码和合成测试数据。配对配置、运行日志、会话内容、开发工具链和签名文件均由使用者在本地管理。

---

## 核心特性

- **多引擎统一看板** — 同时接入 **Claude Code**、**Codex**、**Antigravity** 与 **DeepSeek Harness**，按项目横向滑动管理，每个项目列自动将**最新有消息的对话置顶**，支持多台 Mac（最多 3 台）合并到同一头显。
- **空间多窗口与眼手交互聚焦** — 打开应用直入分体式主界面（左侧设备/用量/设置、上方通知栏、中间项目列、底部筛选与新建）；点开会话或设置时，独立窗口直接在主界面**正前方**弹出（最多同时 3 个，可自由拖拽与缩放）。针对眼动追踪 + 捏合手势提供系统进程外高对比度注视聚焦边框，采用零动画极速渲染。
- **细粒度权限与退出即归还控制权** — 提供「跟随电脑 / 需我批准 / Auto / 只读」四档策略，按会话 → 引擎默认 → 全局默认逐级覆盖；审批按钮解锁前需等待 `0.7s`。**关闭头显应用、切回桌面或摘下头显休眠时，桥接服务会自动立即释放所有挂起会话，将控制权无缝交回电脑。**已经点过的「停下」仍会生效，直到那一轮真正停住。
- **轻量、零外部桥接依赖** — 桥接层纯使用 Node.js 内置模块与权限为 `0600` 的本机 Unix 套接字；头显与电脑之间通过证书固定（Certificate Pinning）的 HTTPS 局域网通道通信。

---

## 架构一览

```mermaid
flowchart LR
  H["PICO Space Pro<br/>SpatialHelm App"] <-->|"Pinned HTTPS :8796<br/>Token + Nonce 校验"| B["Node.js 桥接服务<br/>bridge/server.mjs"]
  B <-->|"Hook / Unix Socket"| C["Claude Code"]
  B <-->|"app-server / 索引"| X["Codex"]
  B <-->|"transcript / agy / Hook"| A["Antigravity"]
  B <-->|"Cordis 插件 / headless"| D["DeepSeek Harness"]
  B -.->|"可选 · 默认关闭"| S["火山方舟豆包摘要"]
```

---

## 支持的引擎

| 引擎 | 自动发现与接入方式 | 用量来源 | 已知限制 |
| --- | --- | --- | --- |
| **Claude Code** | 在 `PATH` 和 Mac 桌面版内置目录中查找命令；读取项目 JSONL，结合全局钩子处理审批、计划、问题、步骤和轮末唤醒 | 命令行 `/usage` 报告（不耗额度）；未登录时回退桌面端 `plan-usage-history.json`（每 5 分钟读取） | 内置 CLI 可能需要单独登录（`claude auth login`）；长轮询结束后由 CLI 续接；`plan-usage-history.json` 非公开接口，超 40 分钟仅在设置中注明时间 |
| **Codex** | 通过 `app-server` 的 `thread/list` 与索引、日期目录按 ID 合并；新建持久线程，空闲外部线程支持 `thread/resume` 续接 | `app-server` + 日志实时更新（每分钟核对） | 已在其他客户端运行的轮次仅能观察；只有当前服务拥有的轮次能收审批、插话和中断 |
| **Antigravity** | 读取桌面、IDE 与 CLI 的 `transcript.jsonl`，结合命名钩子；优先使用 `PATH` 或 `.tools/bin/agy` | `agy usage` 返回的第一组（每 5 分钟读取） | 缺少 `cwd` 的历史记录保留在未归类；新建与续接走官方 `agy`，未接入无公开契约的 `ConversationService` |
| **DeepSeek Harness** | 读取 `workspace`、投影缓存、锁和压缩日志；CLI 使用 headless，桌面插件使用 Cordis 审批事件、权限预设与 `sessionController` | — | 不在命令行启动 desktop；`never` 拒绝需额外授权的动作；仅投影可见的问题与审批需在电脑处理 |

---

## 快速开始

### 环境准备

- **macOS**（目前仅在 Mac 上测试过）
- **Node.js** 26
- **JDK** 17（`JAVA_HOME`，仅本地从源码编译 APK 时需要）
- **Android SDK** 35 与 ADB（`ANDROID_HOME`，仅需 ADB 即可安装 Release 预编译包）
- **Gradle** 8.10.2（加入 `PATH`，仅本地编译时需要）
- 已授权的 PICO Space Pro（`swan`）及同一局域网环境

> 若使用 GitHub Release 中附带的同签名预编译包，可将 `SpatialHelm-v0.5.1-debug.apk` 与 `SpatialHelm-v0.5.1-release.apk` 分别放入 `app/build/outputs/apk/debug/app-debug.apk` 和 `app/build/outputs/apk/release/app-release.apk`，跳过步骤 1 的 Gradle 编译直接配对安装。首次从源码构建请去掉 `--offline` 以下载依赖。

### 1. 测试与构建

```sh
node bridge/test.mjs
./build.sh --offline :app:assembleDebug :app:assembleRelease
```

### 2. 配对头显

首次配对时建议使用不含个人信息的设备别名：

```sh
node bridge/pair.mjs <电脑IPv4> <头显IPv4> [显示名]
```

> 现有配对无需重复生成。HTTPS 仅接受已配对头显的地址和令牌，客户端固定信任对应证书（有效期 365 天）。令牌采用固定时间比较，同一服务进程按 nonce 缓存最近 1000 次动作结果。**请勿将 `8796` 端口映射到公网。**

### 3. 安装 APK 到头显

```sh
./install.sh          # 默认安装 release 版（动画更流畅）；配对有变时自动先用调试版写入
./install.sh --pair   # 强制重新写入配对信息
```

脚本仅接受已授权的 `swan` 设备，并通过 USB 将配对写入应用私有目录。

### 4. 安装引擎钩子

在项目根目录执行（安装前会自动备份到 `.private/backups/`，再合并带 `pico-desk` 标记的条目）：

```sh
node bridge/setup-agents.mjs --status
node bridge/setup-agents.mjs --install
node bridge/setup-agents.mjs --uninstall
```

涉及的三个配置文件：`~/.claude/settings.json`、`~/.gemini/config/hooks.json`、`~/.dsh/profiles/desktop/cordis.patch.yml`（Codex 无需全局配置）。

- 首次安装、卸载或更新插件后，重启对应桌面程序一次。
- 若原配置没有其他变更，卸载会按字节恢复；若用户后来手动编辑过，卸载会保留其他条目。
- 移动或删除项目目录前请先卸载。

### 5. 启动主控台

- 在 Mac 上双击 **`启动主控台.command`**，保持电脑唤醒并保留命令行窗口。
- 脚本会先列出四个引擎的命令与钩子状态；若提示端口已占用，请确认是否已有服务在运行。
- 停止服务时先处理挂起操作，再按 `Control-C`。未送达的排队文字、一次性审批和等待唤醒状态仅保存在内存。

---

## 权限模式

初始全局默认是 **「跟随电脑」**，全局默认与各引擎默认按电脑保存，优先级为：**单会话设置 > 引擎默认 > 全局默认**。设置中的「全部跟随电脑」和「全部需我批准」会清除所有在线电脑的单独设置。

| 模式 | 行为说明 | 适用场景 |
| --- | --- | --- |
| **跟随电脑** | 不替电脑做决定，仅在原工具自身弹窗问人时于头显显示。Codex 不覆盖审批与沙盒；Antigravity 不向外部暴露模式，仍会逐条询问 | 默认推荐，尊重原工具配置 |
| **需我批准** | 比电脑更严：拦截写入、命令和其他有副作用的请求等待确认；已识别的普通读取和搜索直接放行；超时交回原客户端（Codex 超时按拒绝处理） | 敏感仓库或高风险操作 |
| **Auto** | 在引擎要问人时自动允许，后续仍受本地引擎、沙盒和组织策略限制；额外目录、网络或权限扩展不自动授予，计划与问题仍需人工回答 | 仅限可信任务 |
| **只读** | 拒绝桥接层看到的写入和命令（已发出的调用无法撤销）。Codex / DeepSeek headless 收紧权限时在下一轮或中断后切换 | 纯阅读、审查与调研 |

> [!WARNING]
> 若会话页显示「这个会话只能看」，头显当前无法接收其审批。下线桥接服务会移除头显的额外拦截，请同时合理配置原工具本身的权限。

---

## 日常使用

<details>
<summary><strong>界面布局与眼手交互操作</strong></summary>

- **直入分体式主界面**：打开应用直接呈现主界面——左侧放标志、设备筛选、各家用量与设置；顶部是通知栏；中间横向滑动浏览项目列；底部放筛选与「新会话」，支持三种配色（晴空 / 墨蓝 / 冰川）。关闭主界面即一并收起子窗口并立即把会话控制权交回电脑。
- **眼手交互聚焦**：所有按钮、菜单选项、题卡、筛选标签与会话卡片均带有进程外眼动注视高亮描边（最小触控尺寸 `48`），视线盯住即可清晰确认聚焦目标，再捏合手指触发。
- **会话卡片、最新置顶与项目分组**：每个项目列按最新消息或实时活动时间降序排列，最新有消息的对话始终位于列顶。每张卡片右侧半圆指示状态（主色：运行中 / 步骤进度；暖色：等你；浅蓝：待验收）。长按拖动可跨项目归类（拖至左右边缘自动滚动，拖至下方虚线框新建项目），仅改变分组，不移动实际工作目录。已通过会话会在项目内收起；点击项目名可改名。
- **新建会话**：点击右下角「新会话」或项目名旁的「＋」可预选归属。可在检测到的目录中选择，或输入可信绝对路径；也可在本地服务配置中增加 `workspaces` 路径数组后重启服务。

</details>

<details>
<summary><strong>通知栏、正前方独立窗口与对话视图</strong></summary>

- **通知栏排序**：优先显示可当场处理的审批，其次是其他待处理项，最后是刚完成的任务。命令可完整展示时支持直接允许/拒绝，否则仅显示「看命令」。下拉可查看全部通知（最多 60 条），按钮解锁需等待 `0.7s`，审批前请核对来源、原因和命令。
- **正前方独立会话窗口**：点击卡片会在主界面正前方弹出独立窗口（最多同时保留 3 个；再开会关闭最早窗口并保留未发送草稿），可单独拖拽移动、缩放与关闭。
- **简洁对话视图**：默认仅显示你与助手的对话，隐藏工具调用、系统提醒、环境说明与 Codex 内部审查线程。每轮用不同颜色框区分；过程短句合并为「过程中说了 N 句」，超长提示词自动折叠。运行中支持排队、切换发送时机与撤回；停止仅中断后续工作，已落盘改动保留。步骤、改动与子任务各有独立标签页。

</details>

<details>
<summary><strong>多电脑合并配对（最多 3 台）</strong></summary>

每台电脑独立配对后，将另一台的 `.private/hosts.json` 安全转移到安装机的 `.private/host.json`（**不要转移服务器私钥或对外发送配对文件**）：

```sh
node bridge/pair.mjs --merge .private/host.json
./install.sh
```

目前仅在 macOS 上测试过（缩略图生成同样依赖 macOS 的 `sips`）。

</details>

<details>
<summary><strong>DeepSeek Web 与可选豆包摘要</strong></summary>

- **DeepSeek Web**：单独运行 `node bridge/dsh-web.mjs`（仅绑定 `127.0.0.1:3080`，附加插件补丁，不修改原有 Web 进程，保留网关身份校验）。验证可用 `node bridge/dsh-web.mjs --check` 在隔离目录短暂启动。
- **可选豆包摘要（默认关闭）**：关闭时不发起任何云请求。若需开启，在启动环境提供 `ARK_API_KEY` 与 `ARK_MODEL`，并在头显设置中开启「让豆包写摘要」。开启后仅将新完成且已接入会话的最后一段助手回复（最多 1800 字符）发往火山方舟北京区兼容接口。**切勿将凭据写入仓库或命令历史。**

</details>

<details>
<summary><strong>会话扫描与数据保存说明</strong></summary>

初次读取大 JSONL 会取首 `32 KiB` 与尾 `64 KiB`（近 48 小时会话若尾部不足 12 句，会向前扩展至最多 `2 MiB`），随后按字节增量扫描。默认显示活跃及近 48 小时有变化的会话；停更的运行态按超时衰减。项目、目录、手动归属、通过记录、策略和可选摘要保存在本地 `.private/state.json`。

</details>

---

## 项目结构

```text
SpatialHelm/
├── app/                     # PICO Space Pro 原生空间应用 (Kotlin + Compose)
│   └── src/main/java/space/picoagent/desk/
│       ├── Desk.kt          # 入口、空间窗口配置与生命周期同步
│       ├── Board.kt         # 项目看板、最新消息置顶与拖拽分组
│       ├── Panels.kt        # 会话窗口、审批与设置面板
│       ├── Controls.kt      # 空间控件、按钮与眼手注视聚焦框 (FocusBox)
│       ├── Motion.kt        # 零动画即时状态容器与分段指示
│       ├── Notice.kt        # 通知栏与排序
│       ├── Rich.kt          # 富文本渲染
│       ├── Formula.kt       # LaTeX 公式渲染 (JLatexMath)
│       └── Link.kt          # 证书固定 HTTPS 客户端与离开信号
├── bridge/                  # 本地 Node.js 桥接服务（零外部依赖）
│   ├── server.mjs           # HTTPS 服务与路由
│   ├── scan.mjs             # 会话扫描与增量读取
│   ├── policy.mjs           # 权限策略与审批逻辑
│   ├── pair.mjs             # 配对证书生成与多机合并
│   ├── setup-agents.mjs     # 引擎钩子安装/卸载/状态检查
│   ├── dsh-web.mjs          # DeepSeek Web 插件启动器
│   ├── adapters/            # Claude / Codex / Antigravity / DSH 适配器
│   ├── hooks/               # 钩子客户端与处理器
│   ├── dsh-plugin/          # DeepSeek Harness Cordis 插件
│   └── test.mjs             # 合成事件单元测试
├── tools/icon.mjs           # 图标生成脚本
├── build.sh                 # Gradle 构建脚本
├── install.sh               # APK 安装与配对下发脚本
└── 启动主控台.command         # macOS 一键启动脚本
```

---

## 安全与隐私

- `node bridge/test.mjs` 会在临时目录中使用合成事件测试扫描、权限、队列、插件、图片与配对；真实设备与引擎请在各自环境中验证。
- 当前用户的会话内容、工作目录和部分改动会通过局域网同步到已配对的头显，处理敏感工作时请留意。
- 提交代码前请先检查 `git diff --cached`，不要强制添加 `.private/`、会话导出、日志或截图。公开分享源码建议通过 `git archive` 从已审核的提交导出。

---

## 许可证

本仓库源码基于 [MIT License](LICENSE) 开源。外部依赖（构建时拉取，未随仓库分发）各自遵循其原有协议，包括但不限于：

- `ru.noties:jlatexmath-android:0.2.0`（GPL-2.0-or-later，附 Classpath 例外）— 未经修改地打包在预编译 APK 中，源码见 [noties/jlatexmath-android](https://github.com/noties/jlatexmath-android)，自带字体各自遵循其原有许可
- `com.pico.spatial:*:6.3.4`（PICO Spatial SDK，专有协议）

---

## 参考与致谢

- [PICO Spatial SDK Sample (SpatialUI)](https://github.com/Pico-Developer/PICO-Spatial-SDK-Sample-SpatialUI)
- [Claude Code Hooks](https://code.claude.com/docs/en/hooks) · [Codex App Server](https://learn.chatgpt.com/docs/app-server)
- [Antigravity Hooks](https://antigravity.google/docs/hooks/) · [agy CLI Reference](https://antigravity.google/docs/cli/reference/)
- DeepSeek Harness 安装包内的审批与会话控制文档
- [JLatexMath-Android 0.2.0](https://github.com/noties/jlatexmath-android)（公式渲染依赖，GPL-2.0）
