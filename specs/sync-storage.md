# 存储、导入与同步规范

## Purpose

定义本地词库存储、多格式词库导入、音频包保护、WebDAV 增量同步以及从原 `Cards` 项目迁移数据的约束。

## Requirements

### Requirement: 词库与进度分离的同步协议

`SyncCodec.kt` 与 `SyncMerge.kt` 负责多端同步编解码与冲突合并：
- 采用动静分离 Gzip 分片：`catalog.json.gz`（文件夹、牌组、卡片内容与牌组开关）与 `progress.json.gz`（`review` 与可选 `spellReview` 状态），配合 `ETag` 跳过未变更拉取。
- 合并策略：`review` 与 `spellReview` 分别按已学习优先、`lastReview` 时间戳较新、`reps` / `lapses` 规则独立合并；牌组 `spellEnabled` 按 `spellChangedAt` 较新者胜出。
- Android 本地词库继续存为单文件 `library.json`。WebDAV 首次同步兼容服务端旧版 `library.json`，将进度先于词库写入分片。
- 设置页保存 HTTPS 服务器、账号、第三方应用密码和远端目录。客户端仅在本地词库哈希匹配上次成功同步的记录时，使用缓存的 `ETag` 进行条件下载。更新远端分片时校验下载时的版本。
- 支持管理功能的墨记版本以牌组名称和卡片内容各自的修改时间合并编辑，以删除 ID 防止已删除的牌组与卡片被旧副本恢复。未记录修改时间和删除 ID 的旧词库仍可读取。
- 文件夹名称、牌组去向、卡片去向、收藏和斩（`mastered` / `masteredChangedAt`）各自按修改时间合并（`mastered` 随进度分片 `progress.json.gz` 同步），已删除的文件夹以删除 ID 保留。重置进度带独立于认词和默写状态的修改时间，避免旧排期覆盖重置。缺少这些字段的旧备份仍可读取。
- 撤销认词评分沿用进度修改时间。如果撤销了首次学习，同步会先纠正仍含该次学习记录的旧副本计数，再合并同日新学计数。

### Requirement: 音频包安全与只增不减合并

- 离线发音统一使用 `word-audio.zip`，按卡片正面+背面修剪后的稳定键索引。
- 导入 `.apkg` 或合并音频包时，MUST 保留并合并已有 `word-audio.zip` 中的录音条目，禁止覆盖或清空用户原有离线音频。
- Android 词库页可单独导入 Cards 的 `word-audio.zip`。已有录音优先，同键录音跳过，合并成功后原子替换音频包。
- 首页和设置页共用一次同步任务与结果。词库与进度完成后自动同步离线录音，显示新增、更新与传输条数，音频失败时保留已同步的词库与进度。
- 远端兼容单个 `word-audio.zip` 和 Cards 的 `audio-manifest.json.gz` 分包格式。单包同步在两端保留各自已有的同键录音，分包同步仅上传远端缺少的条目。

### Requirement: Android 多格式文件导入

- 词库页支持 Anki 兼容旧版 `.apkg`（`collection.anki21` / `collection.anki2`）以及 UTF-8 `.txt`、`.csv`。Anki 子牌组保留路径，卡片按词汇字段或通用文本字段导入，并提取引用的词条录音。
- 词库文件以追加方式导入。同牌组内按正面匹配卡片并保留学习进度，保留导入文件之外的卡片。
- 系统文件选择器不可用时，使用内置文件选择器。共享存储授权后从 Download 开始，可浏览上级目录及子目录。

### Requirement: 完整备份导出

- 设置页将带时间戳的备份 ZIP 写入 Download 目录。包内包含 `library.json` 和 `word-audio.zip`，没有离线录音时写入空音频包。ZIP 解压后可通过现有导入入口分别恢复词库和音频。
- 牌组 TXT、牌组 ZIP 和文件夹 ZIP 也写入 Download。TXT 使用词库导入格式，文件夹 ZIP 保留其中牌组的相对路径。

### Requirement: 旧版 Cards 数据零丢失迁移（一期重点）

- 墨记（InkMemo）一期实现本地持久化与导入时，MUST 兼容读取原 `Cards` 导出的 `library.json`、`catalog.json.gz`、`progress.json.gz` 与 `word-audio.zip`。
- 用户从旧版 `Cards` 迁移至墨记后，所有学习进度、双轨默写状态、每日新卡目标与离线发音 MUST 完整保留。

### Requirement: 桌面词库、音频与独立同步

- 桌面端原子更新 `library.json`、`settings.json` 与 `word-audio.zip`。词库和设置可从上一份可读的本地备份恢复。WebDAV 应用密码由系统凭据加密功能存储。
- 支持 Anki 兼容旧版 `.apkg`、UTF-8 `.txt`、`.csv`、`library.json`、离线音频包和完整备份导入。备份和旧词库导入按卡片 ID 与既有词库合并，保留认词与默写进度。可导出牌组 TXT、牌组或文件夹 ZIP，以及同时含词库和音频包的完整备份 ZIP。
- 词库与学习进度、离线录音支持独立触发同步。词库沿用分片条件下载和条件写入，音频兼容单包和 Cards 清单分包。对旧清单多记的条目，按实收录音合并。清理操作独立扫描本机无对应卡片的录音，并在确认后移除。

### Android 双同步方案

Android 允许保存 WebDAV 和 S3 各一套配置，一次启用一个，沿用原 WebDAV 存储。两者共用本地词库与录音，独立保存目录、凭据、ETag 和分包记录，凭据存于应用私有偏好且排除系统备份。切换后首次同步会合并两边数据，不能用来隔离不同用户。

S3 使用预建桶、HTTPS 服务根地址、路径式访问、SigV4、长期 AK/SK 和区域。服务需支持条件读写、ETag、UNSIGNED-PAYLOAD，授权限定目标前缀读写及判断对象不存在所需的 ListBucket 权限。没有建桶、删对象或重定向操作。词库与音频沿用 WebDAV 对象布局。
