<div align="center">

  <img src="desktopApp/assets/icon.svg" alt="墨记 InkMemo Logo" width="76" height="76" />

  <h1>墨记 · InkMemo</h1>

  <p>
    <strong>面向墨水屏、桌面与 iPhone 的高对比轻量背词与默写本</strong>
  </p>

  <p>
    <img src="https://img.shields.io/badge/Kotlin_Multiplatform-Shared_Core-000000?style=flat-square" alt="KMP" />
    <img src="https://img.shields.io/badge/Android-E--Ink_Compose-000000?style=flat-square" alt="Android E-Ink" />
    <img src="https://img.shields.io/badge/Desktop-Electron_%2B_React-000000?style=flat-square" alt="Desktop" />
    <img src="https://img.shields.io/badge/Scheduler-FSRS--6-000000?style=flat-square" alt="FSRS-6" />
    <img src="https://img.shields.io/badge/Sync-WebDAV_Incremental-000000?style=flat-square" alt="WebDAV" />
  </p>

  <br />

  <img src="docs/mockup.png" alt="墨记 InkMemo 桌面端与阅星瞳 S4 双端协同展示" width="100%" />

</div>

---

## 为什么做「墨记」？

**墨记（InkMemo）** 是一套 **本地优先（Local-First）、零动画残影、无任何第三方追踪** 的跨端背词与默写系统。最初为 **阅星瞳 S4（4.3 寸 Android 墨水屏）** 量身打造，并通过 **Kotlin Multiplatform（KMP）** 共享内核扩展至 Windows、macOS 和 iOS。

- **Style B × Style A 纯黑白高对比设计**：以圆角打孔索引卡为骨架（Style B），词卡正文与回顾弹窗采用纸质辞典排版（Style A：`2.5dp` 纯黑左竖线例句、衬线大字、右上角纯矢量图标）。禁用滑动转场、淡入淡出、水波纹与低对比浅灰细线，点击统一瞬时反色。
- **KMP 单一事实来源内核**集中维护 FSRS-6 调度、分桶学习顺序、双轨默写、词库解析与冲突合并，源代码位于 [`shared/`](shared/)，供 Android、Electron 和 SwiftUI 共用。
- **数据完全归你所有**：无账号体系、无服务器绑架，全部词库（`library.json`）与离线发音（`word-audio.zip`）保存在本地，支持随时导出完整备份或通过自有 **坚果云 WebDAV** 增量同步。

---

## 核心特性

**两人听写**时，点牌组名称 →「已学单词」，就能看到这个牌组历次评过分或已斩的词。最近认词的排在前面，也可以点「打乱」随机报词。点喇叭听发音，点词条核对释义和例句。回顾不会改变学习进度。

### 1. 科学记忆调度与「认词 + 默写」双轨闭环
- **FSRS-6 算法**：支持 4 档评分（`重来` / `困难` / `记得` / `很熟`）、同日短期稳定性与评分撤销（撤销同步恢复新词计数与解锁状态）。
- **严格分桶队列**：到期旧词永远排在今日新词之前；旧词按 `重学中（保序）→ 已逾期（桶内随机）→ 今日到期（桶内随机）` 分桶，新词开启随机时全量抽样。
- **双轨默写闭环**：认词首次通过后按需解锁默写任务；**日语假名与英语单词均支持「拼块 / 键盘」双模式自由切换**，拼错或查看提示后强制照答案纠错并安排隔 4 项无提示回测，每完成 10 项展示「✓ 阶段印章」小结。

### 2. Android 墨水屏端（[`androidApp/`](androidApp/)）
- **单手盲操优化**：支持映射实体音量键 / 翻页键（翻面、评分），卡片底部操作栏贴合索引卡底边，告别多余按钮干扰。
- **离线发音与软键盘体验**：优先播放本地 `word-audio.zip` 录音，缺失时自动回退系统日语 / 英语离线 TTS；键盘默写模式提供显式收起键盘图标按钮。
- **无系统文件管理器兼容**：内置全屏文件选择器，支持三档字号（`1.0x` / `1.15x` / `1.3x`）、自由练习、收藏练习、跨牌组搜索与一键备份至 `Download`。

### 3. 桌面端工坊（[`desktopApp/`](desktopApp/)）
- **词库总览与打卡热力图**：KPI 统计卡片、12 周纯黑白墨点打卡热力图、左侧可折叠文件夹/牌组目录树。
- **高效词库工坊**：`@tanstack/react-virtual` 虚拟滚动列表支持海量词条秒开，支持筛选、批量移动 / 收藏 / 删除、弹窗词卡编辑器、窗口级拖拽导入与废弃孤立音频扫描清理。
- **键盘高速刷词**：完整绑定桌面快捷键：

| 快捷键 | 动作 | 快捷键 | 动作 |
| :--- | :--- | :--- | :--- |
| `Space` | 显示答案（翻面） | `1` / `2` / `3` / `4` | 重来 / 困难 / 记得 / 很熟 |
| `R` | 朗读当前词条 | `S` | 收藏 / 取消收藏 |
| `M` | 默写切换「拼块 / 键盘」 | `H` | 默写查看提示 |
| `Z` | 撤销上次评分 | `E` | 打开弹窗编辑当前词卡 |
| `Ctrl / ⌘ + K` | 全局搜索词条或牌组 | `Esc` | 关闭弹窗 / 返回词库 |

### 4. iOS 端（[`iosApp/`](iosApp/)）

- 原生 SwiftUI 词库、今日、收藏与设置，采用 01 号打孔索引卡、卡底评分栏、日英双模式默写与 12 周黑白打卡。
- 支持 iOS 16.0 及以上。可从「文件」或 AirDrop 导入 Anki 兼容旧版牌组、TXT、CSV 与墨记备份，也可分享完整备份和牌组文件。
- 本地录音优先，缺失时使用系统日语或英语语音。坚果云 WebDAV 支持词库与进度、离线音频分别同步。

---

## 安装与下载

前往本仓库的 [**Releases 页面**](https://github.com/goodnighttt335/InkMemo/releases) 下载对应平台安装包：

- **Android（阅星瞳 S4 等墨水屏设备）**：下载 `InkMemo-*-android.apk` 直接安装。
- **Windows**：下载 `InkMemo-*-win-x64-portable.exe`（免安装便携版）或 `InkMemo-*-win-x64-setup.exe`（安装版）。
- **macOS（Apple Silicon）**：下载 `InkMemo-*-arm64.dmg` 拖入「应用程序」。由于未使用付费 Apple 开发者证书公证，首次打开若提示「Apple 无法验证」，请任选一种方式放行：
  - **系统设置（推荐）**：弹窗点「完成」→ 打开 **系统设置 → 隐私与安全性** → 拉到底部点 **「仍要打开」**。
  - **终端命令**：拖入「应用程序」后执行 `xattr -cr /Applications/InkMemo.app`。
- **iOS 16.0+** 下载 `InkMemo-*-ios-unsigned.ipa`，使用 SideStore 自签安装。分支验证产物可在 [Actions](https://github.com/goodnighttt335/InkMemo/actions/workflows/release.yml) 对应运行的 `ios-unsigned-ipa` 中下载。

---

## 词库导入与开源词库推荐

支持窗口拖拽或文件选择器导入以下格式（同牌组按正面词面增量合并，**保留已有学习进度**；合并离线音频包时**只增不减，绝不覆盖已有同键录音**）：

- **Anki `.apkg`**：自动提取子牌组目录结构、词汇字段与内嵌 `.mp3` 发音。
- **`.txt` / `.csv`**：纯文本支持 `词面 :: 释义` 或多行 `Q: / A:` 格式；CSV 默认第一列为正面、第二列为背面。
- **`library.json` / `word-audio.zip`**：直接恢复或迁移墨记 / 旧版 `Cards` 完整备份。

### 推荐开源词库
- **日语核心 1.5k（含例句与离线发音）**：[**Kaishi 1.5k 官方 Releases**](https://github.com/donkuri/Kaishi/releases) — 遵循开源协议，下载 `.apkg` 后可直接拖入墨记桌面端或通过 S4 内置文件选择器一键导入。

---

## WebDAV 双轨增量同步

- **词库与进度同步**：采用动静分离 Gzip 分片（`catalog.json.gz` + `progress.json.gz`）配合 `ETag` 条件拉取与墓碑删除标记，秒级完成同步并实时显示传输文件大小。
- **离线音频包同步**：独立按需触发，兼容单包（`word-audio.zip`）与分包清单（`audio-manifest.json.gz`），仅传输缺失条目。

---

## 项目结构

```text
InkMemo/
├── shared/          # Kotlin Multiplatform 共享内核（FSRS-6、学习队列、默写、解析、同步合并）
│   ├── commonMain/  # 100% 平台无关核心逻辑
│   ├── jvmMain/     # Android / JVM 平台实现（UUID、SHA-256、Gzip、ZIP）
│   ├── jsMain/      # Node.js / Electron 平台实现与 @JsExport 门面
│   └── iosMain/     # Apple 平台原语、ZIP 容器与 Swift 调用门面
├── androidApp/      # Android 原生端（Jetpack Compose · 阅星瞳 S4 适配）
├── desktopApp/      # 桌面端（Electron + React 18 + TypeScript + Vite）
├── iosApp/          # iOS 原生端（SwiftUI + XcodeGen）
├── prototype/       # 交互原型归档（index.html / desktop.html / apple.html）
├── specs/           # 平铺领域规范文档（架构、调度、同步存储、UI、版本控制）
└── docs/            # 产品展示图等文档资源
```

---

## 本地构建与运行

> 本项目 Gradle Daemon 要求 **Java 21**（Windows 下若系统默认为 JDK 17，可临时指定 Android Studio 自带 JBR 21：`$env:JAVA_HOME = "D:\Program Files\Android\Android Studio\jbr"`）。

### Android 端（S4）
```bash
# 运行共享内核与 Android 单元测试
./gradlew :shared:jvmTest :androidApp:testDebugUnitTest

# 构建 Debug APK
./gradlew :androidApp:assembleDebug
```

### 桌面端（Windows / macOS）
```bash
cd desktopApp
npm install

# 编译 KMP JS 内核并运行单元测试
npm test

# 启动桌面端开发/预览
npm run start

# 打包 Windows 便携版 / 安装版（产物位于 desktopApp/release/）
npm run dist:portable
npm run dist:installer
```

### iOS 端（macOS、Xcode 与 Java 21）

```bash
./gradlew :shared:assembleInkMemoCoreReleaseXCFramework
brew install xcodegen
cd iosApp
xcodegen generate
xcodebuild -project InkMemo.xcodeproj -scheme InkMemo -configuration Release \
  -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath build \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY=''
```

选择 iOS 模拟器可在 Xcode 调试。设备版无签名 IPA 由 Release 工作流打包，`v*` 标签将产物挂入 Release。

---

## 路线图（Roadmap）

- [x] **一期**：KMP 共享内核搭建、Style B×A 墨水屏 UI、离线朗读与 `.apkg` 导入、坚果云 WebDAV 增量同步
- [x] **二期**：Electron 桌面端（词库工坊、键盘刷词、双模式默写、黑白打卡热力图、音频清理）与双端真机同步闭环
- [x] **三期 iOS**：SwiftUI 客户端、静态共享内核与 Actions 无签名 IPA 构建
- [ ] **后续扩展**：S4 端补齐打卡热力图与废弃音频清理、卡片配图二值化/抖动渲染、macOS DMG 启动验证

---

## 致谢

- 记忆调度算法基于开源项目 [open-spaced-repetition / FSRS](https://github.com/open-spaced-repetition)。
- 项目最初基于 [mrgrtapk/Cards](https://github.com/mrgrtapk/Cards) 演化重构并独立升级为多端 KMP 架构。
