# 项目状态快照（2026-11-30 · 需求批 R1–R8 全部实施，等真机验收）

> **这一页只写"现在是什么状态"**。每次更新**整篇重写**，不堆历史 ——
> 历史看 git 提交与 [pitfalls.md](pitfalls.md)，规则看 [AGENTS.md](../../AGENTS.md) 与
> [app/AGENTS.md](../../app/AGENTS.md)，进度看 [compat-matrix.md](../compat-matrix.md)，
> 需求批的口径与实施记录看 [plan-req-2026-11-30.md](../plan-req-2026-11-30.md)。
> **接手先读接手卡 [2026-11-30-after-r8.md](../handoff/2026-11-30-after-r8.md)**。
> 与 AGENTS.md 冲突时**以 AGENTS.md 为准**；这里不是规范，别当硬性要求引用。

## 当前基线

| | |
|---|---|
| 代码 | HEAD `2999656`（`main` = `origin/main`）；**本地可能多一个纯文档提交**（交接卡/本页），按"不出 APK 不推"的规矩没推 |
| 最新交付 | 2026-11-30 需求批 **R1–R8 全部实施**，最终验收包 **`apk-m254`** |
| 真机回执 | R1 的 #1 收键盘 / #2 输入框字号 / #11 正则 `{{user}}` **已验通过**；R1 #4 发送钮修好后**未复验**；**其余全批尚无真机回执** |
| CI | 铁律（文档链接 / UI 词表 / 棘轮）/ 纯 JVM 单测 / debug APK 三 job；`apk-m254` 两个 run 全绿 |
| 本机测试 | `tools/test-core.sh` **10 模块 208 条**（`data` 的 4 条本机无 SDK，SKIP，由 CI 跑） |
| 尺寸棘轮 | `ChatViewModel.kt` 非空行 **3369** / `ChatState.kt` **536**（见 `tools/viewmodel-budget.txt`，含 R2/R3/R7/R8 的真实增长说明） |
| 规模 | `app` 58 个 kt；`data` 23 个；`core` 45 main + 49 test；`feature/` 仍是空目录；DB **v5** |
| 夹具 | `fixtures/expected/` **38 份**（本批新增 `P0-5-macros`、`P1-6-history-trim`，都是原版 1.19.1 实录） |
| 工具链 | Kotlin 2.1.20 / AGP 8.7.3 / Compose BOM 2024.12.01（=1.7.6）/ minSdk 26 / targetSdk 35 |

## 最终验收包（`apk-m254`）

- commit `2999656`；本地文件 `artifacts/app-v205-2999656.apk`（gitignore 挡住，不进库）。
- 15,575,014 字节，`sha256 fe7d3a24…a936c1e64`（与 release digest 一致）。
- `BUILD_ID = 2999656397eeff201f980578262224b15aab485a`（`classes17.dex`）。
- 签名 `55:E0:C6:…:0B:E7`，与仓库固定 debug key 一致 → 可直接覆盖安装。

## 本批交付（一句话版，细节在 plan 页）

| 批 | 内容 | 证据 |
|---|---|---|
| R1 | 卡编辑保存前收键盘 / 输入框字号跟随气泡 / 发送钮收起态居中且多行不漂 / 正则 `{{user}}` 用人设名 | #1 #2 #11 真机通过；#4 修好待复验 |
| R2 | 上下文长度接预设 `openai_max_context` + 档案可覆盖（DB v5），世界书预算不再钉死 3795 | 单测 `ContextBudgetTest`；溢出语义保持原版 |
| R3 | 世界书三级：会话 > 卡 > 全局/文件，书级 + 条目级；会话/卡书单页与条目页 | 单测 `BookSelectionTest`；设计稿 [plan-worldbook-config.md](../plan-worldbook-config.md) |
| R4 | `<USER>/<BOT>/<CHAR>/<CHARIFNOTGROUP>` 全铺（卡字段/示例/世界书/开场白） | 实录夹具 `P0-5-macros` + `MacroGreetingFixtureTest` |
| R5 | 聊天页短内容也能回弹；一次手势只锁一个方向，不两头抽搐 | 无夹具（交互），待真机 |
| R6 | 胶囊菜单真几何形变：按钮矩形 → 菜单矩形（两页共用宿主） | 待真机看观感 |
| R7 | 新建角色卡 / 世界书条目改增删 / 预设提示词改增删 / 世界书原始 `.json` 导出 | 单测 `WorldBookPatchTest`、`PresetPatchTest`、`CustomPromptTest` |
| R8 | ST 式历史裁剪：预算 = 上下文 − 回复，从最新往旧放、放不下就停 | 实录夹具 `P1-6-history-trim` + `HistoryTrimFixtureTest` |

## 还没做

1. **整批真机验收**：用户会逐项测；回执要按批记（哪条过、哪条不过、不过的现象）。
2. **网页上删两个废 release**：`apk-m249`（铁律红但出包绿，release 建在旧提交上）与 `apk-m243`（撞名失败留下的空 release）。本机没有删 release 的凭据。
3. 群聊 **P2-1** 仍是独立大件（夹具与提示词组装已就绪，数据模型/DB/界面未做），要用户点头；
   聊天列表 P4 只剩「删除/撤回位移动画」；B4 档案写入默认不做。

## 已知风险

- **这批全部只有"CI 编译通过 + 单测/夹具通过"**，没有真机回执：R5/R6 是观感与手感，R3/R7 的界面流程也只在纸面上走过。
- 世界书条目编辑只开放**全局书**；卡内嵌书要改卡 PNG，没做。
- **老会话开场白的气泡显示**仍可能是原始的 `<user>`：新会话落库时已替换、老会话只在提示词里替换。
- `data` 层新增的写回（世界书/预设）在 CI 编译通过，但**本机没有 `data` 单测**，真机是第一次跑。
- 本页之前的版本停在 B6（`apk-m245`），数字与状态都已过时；本次已整篇重写。

## 已作废 / 别再提

- **行数 KPI 作废**；不造 Manager/Helper/Facade；不为降行数硬拆。
- **B4 档案写入默认不做**；群聊要用户点头。
- **世界书溢出语义保持原版**（预算满就停，不改"跳过超大条目"）。
- **B6 分页口径**：`id` 游标、不做双向分页/搜索/虚拟化/`rows` 回收、失败不自动重试。
- 语音输入已删（输入法自带语音转文字）。
- **不出 APK 不推 GitHub**（2026-11-30 用户定）。
