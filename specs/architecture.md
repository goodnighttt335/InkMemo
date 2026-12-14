# 多端架构规范

## Purpose

定义 **墨记（InkMemo）** 的多端分层边界，解决原 `Cards` 仓库 Kotlin 与 TypeScript 双份手工维护导致的逻辑漂移问题，同时保证 Android 墨水屏端获得 100% 原生控制力。

## Requirements

### Requirement: KMP 共享内核单一事实来源

核心业务逻辑（FSRS-6、学习顺序队列、双轨默写状态机、词库解析、同步编解码与合并）MUST 集中维护在 `shared/` 模块，作为唯一事实来源，不在各端 UI 层重复实现调度或合并算法。

- `shared` 支持 JVM、Kotlin/JS Node.js 与 iOS（`iosArm64`、`iosSimulatorArm64`）。桌面通过 `InkMemoJsBridge` 调用共享逻辑，`jsNodeProductionLibraryDistribution` 生成 CommonJS 和 TypeScript 声明。
- iOS 通过静态 `InkMemoCore.xcframework` 的 `IosBridge` 调用共享 JSON 门面。iOS 平台原语使用 Foundation、CoreCrypto 和 zlib，ZIP 容器由 Kotlin 实现。

### Requirement: 各端原生外壳职责划分

- **Android 墨水屏端（S4 主力，一期重点）**：使用原生 Kotlin + Jetpack Compose，负责墨水屏零动画渲染、EPD 刷屏策略（后续可扩展厂商 SDK）、物理按键映射、本地录音播放与离线 TTS。
- **桌面端（`desktopApp/`）**：Electron 主进程调用 KMP Node.js 包，负责本地文件、Anki 数据库、音频和 WebDAV。TypeScript 预加载脚本只暴露指定的 IPC 方法，React 18 界面通过该桥访问数据。Windows 提供 x64 便携和安装目标，macOS 预留 DMG 目标。
- **iOS 端（`iosApp/`）** 使用 SwiftUI，支持 iOS 16.0 及以上。`Documents/` 原子写入词库、音频与设置，WebDAV 应用密码存入 Keychain。原生外壳负责 Files/AirDrop、SQLite3 Anki 导入、离线录音与系统 TTS。同步通过 URLSession 发送带版本条件的请求，词库冲突合并仍由共享内核处理。

### Requirement: 包名与目录边界

- 独立包名：`com.liangye.inkmemo`（核心模块迁移完成后逐步将原 `app.kompakt.flashcards.core` 包名重构为 `com.liangye.inkmemo.core`）。
- `core` 包内代码 MUST NOT 引入 Android SDK（`android.*`、`androidx.*`）或 Compose UI 依赖，确保纯平台无关单测可在本地 JVM 秒级运行。

### Requirement: 桌面端构建与校验

- Kotlin/JS 复用 PATH 中的 Node.js 和 npm。Windows 本仓库可临时设置 `$env:JAVA_HOME = "D:\Program Files\Android\Android Studio\jbr"`。
- 在 `desktopApp/` 执行 `npm ci` 和 `npm exec install-electron`，再执行 `npm start`。本地检查使用 `npm test`、`npm run build`、`npm run test:electron`。Electron 测试以独立临时词库和模拟 WebDAV 响应覆盖导入、编辑、评分、撤销、默写、同步、导出。
- Windows 便携版用 `npm run dist:portable` 构建，安装版用 `npm run dist:installer`，产物位于 `desktopApp/release/`。便携版默认与安装版共用系统用户数据目录（`%APPDATA%/inkmemo-desktop`）；仅当同目录已存在 `InkMemoData/` 时优先使用该便携目录。

### Requirement: iOS 构建与无签名分发

- 在 macOS 使用 Java 21 执行 `./gradlew :shared:assembleInkMemoCoreReleaseXCFramework`。`iosApp/project.yml` 由 XcodeGen 生成工程，Debug 与 Release 共用生成的 Release XCFramework，Xcode 工程文件由本机生成。
- Release 工作流使用 `macos-latest` 构建设备版 `InkMemo.app`，按 `Payload/InkMemo.app` 打包为 `InkMemo-<版本>-ios-unsigned.ipa`。手动触发可下载 Actions 产物，`v*` 标签触发时同时挂入 GitHub Release。IPA 供 SideStore 自签安装。
- `feat/ios-scaffold` 的推送验证可使用 `macos-26-intel` 分担 Apple Silicon 运行器队列，构建目标仍为 iPhone ARM64。首次成功打包已核验 IPA 的最低系统版本、ARM64 可执行文件与无签名状态。[构建记录](https://github.com/goodnighttt335/InkMemo/actions/runs/48763557900)

### Android 应用内更新

Android 标签发布需在 GitHub Actions 配置 ANDROID_KEYSTORE_BASE64、ANDROID_STORE_PASSWORD、ANDROID_KEY_ALIAS、ANDROID_KEY_PASSWORD 四个 Secrets。使用固定私钥，禁止提交密钥文件。公开发布建议独立正式密钥。旧安装只有同签名才能覆盖，请先备份。每次提高 androidApp/build.gradle.kts 的 versionCode、versionName，标签必须对应 v主.次.修。变量 ANDROID_MIN_VERSION_CODE 默认 1，可设为本次版本号强制旧版升级。工作流生成 version.json（版本号、最低版本号、标签、SHA256、更新说明）及签名 APK。仅支持已带检查器的版本。

启动异步检查 GitHub 最新稳定发布，网络失败沿用缓存的最低版本，首次离线可学习。可重新检查以获取降低门槛的新策略。下载上限 150 MiB，校验哈希、包名、版本和签名后调用系统安装器。

### 桌面端与 iOS 轻量更新检查

- **桌面端（Electron）**：启动后静默检查并在设置页提供手动检查入口，读取同一份 `version.json` 对比当前版本号；发现新版时弹窗展示更新说明，点击「前往下载」调用系统浏览器打开对应 Release 页面覆盖安装。
- **iOS 端（SwiftUI）**：按分发渠道隔离实现。默认侧载构建（`#if !APP_STORE`）读取 `version.json` 并在发现新版时提示跳转 Release 下载；未来上架 App Store（`#if APP_STORE`）时编译裁剪掉所有 GitHub / 侧载入口，仅查询商店版本并跳转 `itms-apps://` 商店页。
