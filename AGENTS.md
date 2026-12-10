# AGENTS.md — 墨记（InkMemo）协作与开发规范

本文件约定 **墨记（InkMemo）** 仓库的研发、Git 提交、规范维护、测试验证与墨水屏适配准则，所有 AI 与协作者在改动代码或提交前必须阅读并遵守。

---

## 一、项目定位与设备

- **项目名称**：墨记（**InkMemo**）
- **核心定位**：原生为墨水屏而生、兼顾多端（Android 墨水屏 / Windows / iOS）的轻量背词与默写本，自己用得舒服、好玩、零过渡动画残影。
- **GitHub 账号**：`goodnighttt335`
- **主力真机**：**阅星瞳 S4**（Android 11 Go，`armeabi-v7a`，4.3 寸墨水屏，无系统 `DocumentsUI`），ADB 设备号 `S4AB03CN2611026506X`
- **辅助调试**：MuMu 模拟器（`127.0.0.1:16384`）
- **Obsidian 看板**：`D:\WorkSpace\Obsidian\良夜笔记(ndh)\看板-墨记.md`

---

## 二、规范入口（Specs First）

- 项目主规范位于平铺目录 [`specs/`](specs/README.md)，由 AI 随代码变更直接维护。
- **改前必读**：修改任意功能前，先阅读对应的 `specs/<domain>.md`；实现、验证与规范更新在同一次工作中完成。
- **提交前必读**：执行任何 Git 提交或分支操作前，必须先核对 [`specs/version-control.md`](specs/version-control.md)。

---

## 三、Git 提交与分支纪律（核心摘要）

1. **Conventional Commits 中文提交**（账号 `goodnighttt335`）：
   - 格式：`<type>: <简洁中文描述>` 或 `<type>(<scope>): <简洁中文描述>`
   - 允许前缀：`feat` / `fix` / `refactor` / `perf` / `style` / `docs` / `test` / `build` / `ci` / `chore` / `revert`
2. **每个小功能点及时提交**：完成一个独立小功能、修复或文档/配置里程碑后立即提交，不把多个无关改动囤成一大坨再提交。
3. **按需开分支（不挤一条、也不强开）**：
   - 独立特性、架构重构或探索性改动（如 `feat/kmp-scaffold`、`feat/s4-eink-ui`、`feat/webdav-sync`）从 `main` 拉新分支开发，验证通过后合并回 `main`；
   - 单点小修、文档微调或轻量配置更新可直接提交到当前主干或对应特性分支，不为极小改动强行开分支。

---

## 四、架构与墨水屏约定

1. **共享内核优先**：核心算法与数据协议（FSRS-6、学习顺序、双轨默写、词库解析、WebDAV 同步）集中在 `shared/` 纯 Kotlin 模块，不依赖 Android/UI；现阶段已从原 `Cards` 完整迁入 `core` 基础代码。
2. **UI 基准风格**：正式确立 **Style B（实体索引卡 · 纯黑白高对比无横格线版）** 为 S4 墨水屏落地设计方案（圆角索引卡、打孔圆点 `○`、纯黑虚线分隔、胶囊开关、零阴影、零动画、瞬时反色）。
3. **原型先行为工作流**：产品交互原型归档于 [`prototype/index.html`](prototype/index.html)。后续新增核心页面或做较大 UI 改版时，**先在 `prototype/index.html` 更新原型确认效果，再同步实现到客户端与 `specs/eink-ui.md`**。
4. **数据与媒体安全**：导入或迁移词库时保留并合并已有 `word-audio.zip`，禁止无意覆盖；同步继续兼容动静分离 Gzip + `ETag` + 时间戳合并。
5. **验证与文档整洁**：只声称实际运行通过的测试与构建结果；阶段性工作完成后同步更新 Obsidian 看板 `看板-墨记.md`。
