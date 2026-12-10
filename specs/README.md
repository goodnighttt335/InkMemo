# 墨记（InkMemo）项目规范

本目录是 **墨记（InkMemo）** 当前行为、架构边界和约束的唯一主规范目录，采用**平铺结构**（所有规范直接放在 `specs/` 下，不为单个领域建子目录），由 AI 随代码变更直接维护。

## 维护方式

- 修改功能前阅读相关规范；实现、验证与规范在同一次工作中同步更新。
- 只记录当前有效的行为、边界和必要约束，不把尚未实现的计划写成既成事实；尚在规划中的阶段性目标须明确标注「规划中」。
- 保留现有领域划分；新增稳定功能时按需增加 `specs/<domain>.md`，不为极小改动强制新建文档。
- 不创建提案、任务清单、changes 或 archive，不依赖额外规范工具。
- 使用清楚、简洁的中文表述，关键约束可用 `MUST` / `SHALL` / `SHOULD` 与 `Scenario` 明确边界。

## 规范索引

| 领域 | 规范文档 | 说明 |
| :--- | :--- | :--- |
| 版本控制与分支 | [version-control.md](version-control.md) | Conventional Commits 中文提交、小步提交与按需开分支规则 |
| 多端架构 | [architecture.md](architecture.md) | KMP 共享内核 + Android(S4) / Windows / iOS 分层边界 |
| 核心调度与学习闭环 | [core-scheduler.md](core-scheduler.md) | FSRS-6、学习顺序分桶、全量随机新词与双轨默写状态机 |
| 存储、导入与同步 | [sync-storage.md](sync-storage.md) | 词库格式、音频包保护、WebDAV 增量同步与旧版 Cards 迁移 |
| 墨水屏 UI 设计系统 | [eink-ui.md](eink-ui.md) | Style A+D 纸质辞典/文库留白规范、零残影与 S4 交互约定 |
