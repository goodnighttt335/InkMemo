# 多端架构规范

## Purpose

定义 **墨记（InkMemo）** 的多端分层边界，解决原 `Cards` 仓库 Kotlin 与 TypeScript 双份手工维护导致的逻辑漂移问题，同时保证 Android 墨水屏端获得 100% 原生控制力。

## Requirements

### Requirement: KMP 共享内核单一事实来源

核心业务逻辑（FSRS-6、学习顺序队列、双轨默写状态机、词库解析、同步编解码与合并）MUST 集中维护在 `shared/` 模块，作为唯一事实来源，不在各端 UI 层重复实现调度或合并算法。

- 当前状态：已搭建 KMP 工程骨架（`shared` + `androidApp`），并将原 `Cards` 的 14 个核心 Kotlin 文件抽离为纯 `commonMain` 代码（通过 `Platform.kt` / `Platform.jvm.kt` 提供 `expect/actual` 平台能力）；`shared:jvmTest` 与 `androidApp:assembleDebug` 已跑通。
- `shared` 同时支持 JVM 和 Kotlin/JS Node.js。桌面端通过 `InkMemoJsBridge` 的 JSON 门面调用共享逻辑，`jsNodeProductionLibraryDistribution` 生成 CommonJS 和 TypeScript 声明。
- 后续构建阶段（规划中）：
  - **三期移动端（iOS）**：`shared` 编译为 `XCFramework`，外层使用原生 SwiftUI 界面（通过 GitHub Actions 云端打包）。

### Requirement: 各端原生外壳职责划分

- **Android 墨水屏端（S4 主力，一期重点）**：使用原生 Kotlin + Jetpack Compose，负责墨水屏零动画渲染、EPD 刷屏策略（后续可扩展厂商 SDK）、物理按键映射、本地录音播放与离线 TTS。
- **桌面端（`desktopApp/`）**：Electron 主进程调用 KMP Node.js 包，负责本地文件、Anki 数据库、音频和 WebDAV。TypeScript 预加载脚本只暴露指定的 IPC 方法，React 18 界面通过该桥访问数据。Windows 提供 x64 便携和安装目标，macOS 预留 DMG 目标。
- **iOS 端（规划中）**：共享 `shared` 编译出的 `XCFramework` 内核，外层使用原生 SwiftUI 保持 iOS 手感。

### Requirement: 包名与目录边界

- 独立包名：`com.liangye.inkmemo`（核心模块迁移完成后逐步将原 `app.kompakt.flashcards.core` 包名重构为 `com.liangye.inkmemo.core`）。
- `core` 包内代码 MUST NOT 引入 Android SDK（`android.*`、`androidx.*`）或 Compose UI 依赖，确保纯平台无关单测可在本地 JVM 秒级运行。

### Requirement: 桌面端构建与校验

- Kotlin/JS 复用 PATH 中的 Node.js 和 npm。Windows 本仓库可临时设置 `$env:JAVA_HOME = "D:\Program Files\Android\Android Studio\jbr"`。
- 在 `desktopApp/` 执行 `npm ci` 和 `npm exec install-electron`，再执行 `npm start`。本地检查使用 `npm test`、`npm run build`、`npm run test:electron`。Electron 测试以独立临时词库和模拟 WebDAV 响应覆盖导入、编辑、评分、撤销、默写、同步、导出。
- Windows 便携版用 `npm run dist:portable` 构建，安装版用 `npm run dist:installer`，产物位于 `desktopApp/release/`。便携版同目录的 `InkMemoData/` 存放数据。
