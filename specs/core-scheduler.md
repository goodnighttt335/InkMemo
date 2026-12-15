# 核心调度与学习闭环规范

## Purpose

定义记忆调度算法（FSRS-6）、每日学习队列顺序以及「认词 + 默写」双轨学习闭环。

## Requirements

### Requirement: FSRS-6 记忆调度与三档评分

`Fsrs`（`core/Fsrs.kt`）负责计算卡片间隔与稳定性，支持同日复习短期稳定性：
- 客户端认词固定提供 3 档评分：`AGAIN`（不认识）、`HARD`（模糊）、`GOOD`（认识）；共享内核保留 `EASY` 枚举以兼容历史数据与调度接口。
- 仅 `AGAIN` 将卡片标记为 `relearning = true` 并在当前会话隔 3 项重考；`HARD` / `GOOD` / `EASY` 直接移出本轮认词队列。
- 本轮可撤销最近一次认词评分，恢复原队列、认词进度和该次评分解锁的默写状态。如果这次评分首次学习该词，撤销同时归还该日和该牌组的新词名额。撤销保留期间的收藏和文字编辑。

### Requirement: 先复习后新学与分桶随机队列

`LibraryData.studyQueue` 与 `orderByDueBuckets`（`core/Library.kt`）MUST 严格遵守以下顺序：
1. **到期旧词永远排在今日新词之前**，不因开启随机而把新词混入复习区。
2. **到期旧词分 3 桶**：
   - 桶 A（重学中）：`relearning == true`，按 `due` 升序排列，**不参与随机**；
   - 桶 B（已逾期）：`!relearning && now - due >= 1 天`，按 `due` 升序，开启随机时仅桶内打乱；
   - 桶 C（今日到期）：`!relearning && now - due < 1 天`，按 `due` 升序，开启随机时仅桶内打乱。
3. **今日新词全量随机抽样**：
   - `shuffle = false`：按词库顺序取前 `newLimit` 张；
   - `shuffle = true`：先对全部未学新词洗牌，再取前 `newLimit` 张。

#### Scenario: 开启随机时队列边界校验
- GIVEN 牌组包含重学中旧词、已逾期旧词、今日到期旧词与 10 张新词（`newLimit = 3`）
- WHEN 以 `shuffle = true` 构建队列
- THEN 队列前段依次为重学中（原序）、已逾期（内部随机）、今日到期（内部随机），最后 3 项为从 10 张新词中随机抽取的新卡

### Requirement: 双轨默写与会话闭环

`Learning.kt` 与 `LearningSession.kt` 维护认词与默写两套独立 `ReviewState`（`review` 与 `spellReview`）：
- **到期默写穿插**：`interleaveSpelling` 将开启「学习中默写」牌组的到期默写按 `orderByDueBuckets` 排序后，仅穿插在旧词区间内（不溢出到新词区），并尽量保持同卡认词与默写间距。
- **按需解锁**：认词首次通过（非 `AGAIN`）解锁未考核 `spellReview`（`reps = 0`），隔 4 项插入队列；评 `EASY` 则安排至次日（`now + DAY_MS`）。
- **强制纠错与单次提交**：默写失败或查看提示后 MUST 照答案重新拼对，照抄纠错不提交 FSRS 成功，之后隔 4 项无提示回测；失败 3 次转为待巩固退出循环。每完成 10 项展示阶段小结。
- **斩（已掌握跳过）**：`Card.mastered = true` 的卡片与 FSRS 解耦（保留原有 `review` / `spellReview` 以便随时恢复），在认词、默写、待复习与今日新词配额抽选中一律跳过，不消耗今日新词目标；学习页通过顶栏右上角 `☰` 下拉菜单（及桌面端快捷键 `X`）触发并支持立即撤销，已斩卡片计入「已掌握/已学」统计。
