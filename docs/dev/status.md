# 项目状态快照（2026-11-29 下午 · `apk-m240` 之后）

> **这一页只写"现在是什么状态"**。每次更新**整篇重写**，不堆历史 ——
> 历史看 git 提交与 [pitfalls.md](pitfalls.md)，规则看 [AGENTS.md](../../AGENTS.md) 与
> [app/AGENTS.md](../../app/AGENTS.md)，进度看 [compat-matrix.md](../compat-matrix.md)，
> 决策看 [docs/adr/](../adr/)，界面叫什么看 [ui-map.md](../ui-map.md)，
> 必须成立什么看 [ui-invariants.md](../ui-invariants.md)，**接手先读接手卡**
> [2026-11-29-after-m238.md](../handoff/2026-11-29-after-m238.md)。
> 与 AGENTS.md 冲突时**以 AGENTS.md 为准**；这里不是规范，别当硬性要求引用。

## 当前基线

| | |
|---|---|
| 代码 | HEAD 见 `git log -1`；回退点 `apk-m212` … **`apk-m240`** |
| 最新交付 | `apk-m240`：拆分 **B5-3** —— 切出 `ConfigState`（连接三项 + 采样五项 + 两级覆盖） |
| 在看的事 | **`ChatViewModel` 拆分**：B0 / B1 / B2 / B5-0 / B5-1 / B5-2a / B5-2b / B5-3 已交付（8 批），**下一步 B5-4 `GenState`** |
| 真机回执 | **`apk-m239`（v198）验过**：B5-2b 的四条下钻路径通过（2026-11-29 用户回执）。更早停在 v191（语音线，功能已删）。`apk-m240` **待装** |
| CI | 铁律（含文档相对链接、UI 词表）/ 纯 JVM 单测 / debug APK 三 job |
| 本机测试 | `tools/test-core.sh` **10 模块 187 条**（`data` 的 4 条本机无 SDK，SKIP，由 CI 跑） |
| 尺寸棘轮 | `ChatViewModel.kt` 非空行 **3127** / `ChatState.kt` **438**（`tools/check-viewmodel-size.sh`） |
| 规模 | `app` 52 个 kt；`data` 22 个 kt；`core` 40 main + 42 test；`feature/` 仍是空目录；DB **v4** |
| 夹具 | `fixtures/expected/` **36 份** |
| 工具链 | Kotlin 2.1.20 / AGP 8.7.3 / Compose BOM 2024.12.01（=1.7.6）/ minSdk 26 / targetSdk 35 |

## B5-3 的真机验收清单（`apk-m240`，未做）

本批把连接参数 / 五项采样 / 两层覆盖挪进 `ConfigState`，界面读这几项的路径全改过一遍。
五条覆盖那 36 个写点（**判据看「查看请求」里的实际值**，不是界面显示）：

1. 设置 → 模型：改 baseUrl / 模型 ID → 回聊天发一条，请求里 `model=` 是新值、不 401。
2. 设置 → 采样：五项各改一个值 → 请求里 temperature / max_tokens / top_p / 两个 penalty 跟着变。
3. 会话配置 → 模型：给这条会话选一个档案 → 发送用的是它的 baseUrl/Key；再点「跟随上级」→ 回到卡/全局。
4. 详情页「配置」：改卡级采样 / 预设 / 世界书 → 这张卡**新开**的会话按它走。
5. 聊天页左下角快速换模型抽屉：滑块与勾选圈**点了立刻跟手**（它读 `live` 那份状态，`e9cbb10` 就是这里红的）。

## 还没做

1. **`ChatViewModel` 拆分剩下的三批**（[plan-chatviewmodel-split.md](../plan-chatviewmodel-split.md)）：
   B5-3 `ConfigState`（连接参数 + 采样 + 三级选择，引用第二多）→ B5-4 `GenState`（行/流式/揭示/通知，
   引用最多，**做完重定棘轮基线**）→ B6 消息分页（**必须先出技术设计**，9 个未决问题在 plan 页）。
   B4 档案写入**默认不做**。
2. **群聊（P2-1）**：夹具 7 份 + 提示词组装完成；数据模型 / DB v5 / 接线 / 界面**未做**，要用户点头。
3. **后台生成 + 通知、桌面小组件**：要真机在线才做（权限 / `foregroundServiceType` 配错就是启动崩）。
4. **B 组没看过的**：作者注（深度/间隔/位置三档）、世界书 outlet、示例顶底 `EMTop/EMBottom`、
   `forbid_overrides`、打印中换档 / 不限速 / 系统「移除动画」/ emoji / 打印中切会话。
5. 不依赖真机也不动 DB 的活：人设描述 `TOP_AN`/`BOTTOM_AN`、作者注 `allowWIScan`、
   按角色锁定人设、`data` 层 `ConfigOverride` 编解码抽成纯函数。

## 已知风险

- **本机编不了 `:app`**：缺 import / 作用域错只能 CI 抓（v181–v187 共废 5 次；B5 各批有没有一次过没记）。
  所以每批必须小，diff 越小定位越快。
- **B5 各批没有真机回执**：行为应当不变（纯字段归属），但"应当"不是证据；上面那份清单是补这一刀的最小代价。
- 打印期"动作行/版本条只占位不显示"是**布局改动**："打完那一刻不跳"只在纸面上成立过，仍需真机确认。
- 顶层确认框的底片靠页面登记（`PageGlass`），转场期间谁最后登记没验过。
- `launchMode=singleTask` 改的是返回栈行为，只在分享路径上验过。
- 超长气泡不能整段一个节点；覆盖保存卡无备份（`.bak.png` 已删）；折叠屏/分屏下胶囊菜单落点没验。

## 已作废的口径（别再重新提）

- **行数 KPI**：~2,600 行目标不成立（要达成只能加三个抽象层）。验收是"行为不变 + 职责清晰 + 可测"。
- **不造 Manager / Helper / Facade**；不为了降行数硬拆职责。
- **`state.xxx` 373 处属性访问不需要机械替换**（只要字段名不变就不受影响）。
- **语音输入已删**（2026-11-28）：输入法自带语音转文字。历史方案留在
  [plan-voice-offline.md](../plan-voice-offline.md)（已标作废）。
- **B6 不许直接动数据层**：先出设计（游标用 `id` 不用 `send_date`；索引已存在；
  仓库接口按 ADR 0003 的 `messages(sessionId, limit, beforeId)`）。
- 揭示节奏的「用滞后换平滑」、点气泡 = 清游标补满、点停止 = 瞬移补满、退页回来不建游标
  —— 四条都已被 v179/v180/v183 的回执推翻。
- 卡库"分组"：原版 1.19.1 没有角色文件夹，靠标签归类。
