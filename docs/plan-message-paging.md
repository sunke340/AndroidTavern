# 消息分页（B6）技术设计

> 状态：**S1 / S2 / S3 全部实施完毕**（S1：`47fb653` / tag `apk-m242`；S2：`daf4676` + 修 `bb8e59a` /
> tag `apk-m244`；S3：收尾，未单独出包）。真机：**S1 与 S2 都验过**（见 §10.5）。本文是设计稿 + 实施记录。
>
> S1 的四个值（2026-11-29）：commit `47fb653`｜tag `apk-m242`｜sha256
> `4516c01748dbaf8cabf69a754a540eba7c29f08acb26c31cb40c90237c77a9b5`（本机复算一致）｜
> `BUILD_ID` = `47fb6531c444828b9149deedb873ae232f485ed0`（`classes17.dex`）；签名 `55:E0:C6:…:0B:E7` 一致。
> 来源：[plan-chatviewmodel-split.md](plan-chatviewmodel-split.md) 的 B6 一节和 ADR 0003 的「分页仍要做」。
> 依据：`data/chat/*`、`ChatViewModel` 的会话/发送链、`ChatScreen` 的列表与跟随机关。

## 审核修订（2026-11-29，逐条对着代码复核之后）

设计稿本身是 AI 写的，下面这几处是复核时改正的，**实施以修订后的为准**：

1. **D1 的事实全部复核成立**：`PromptBuilder.build` 把整份 `history` 原样拼进 messages（无预算）、
   `LorebookScanner.MAX_SCAN_DEPTH = 1000`、全量读只有 3 个调用点、生成链只有 `beginCompletion`
   （三条入口：`send` / `regenerateLast` / `continueLast`）。S1 已按此实施。
2. **D4 仍是推断，不是已保证**：能确认的只有"新页插到 `rows` 头部 = `displayRows.asReversed()` 的尾部、
   已有项的下标与 key 都不变"；Compose 在 `reverseLayout` 下到底按 item 还是按内容高度锚定，
   **没读源码验证**。所以：真机先验，证伪再上兜底，别提前写补偿。
3. **§8.1 的触发方式原先写错了**：`derivedStateOf` 只适合算条件，副作用必须落 `LaunchedEffect`。
   S2 按这个形态落地：`derivedStateOf` 算 `nearHistoryTop`，`LaunchedEffect(nearHistoryTop, rows.size,
   hasMore)` 里调加载（`rows.size` 变化让"连续翻页"与"加载完继续"都能重新触发），VM 用
   `historyLoading` 兜一层防重入、按 `dbId` 去重。
4. **§5 第 5 条（切会话）的范围要扩大**：旧 paging job 落地时除了 `rows`，还会写
   `historyLoading` / `historyHasMore`。**三个字段都要按 `st.sessionId == sessionId` 门住** ——
   只保护列表的话，新会话会卡在"加载中"或"没有更多"。
5. **D7 的推论不能当数据层不变量**：`importSession` 可以把"只有助手消息"的历史导进来，所以
   "没有用户消息 ⟹ 至多一条"只在**正常使用**下成立。判据必须是 `firstMessageId`（这一行是不是会话第一条），
   `hasUserMessage` 只决定"要不要出现翻页箭头"；"窗口第一条"只在"它确实是会话第一条"时才可用。
6. **F 的边界已在本机跑过**（2026-11-29，用 Python 内建 sqlite3 + 与 `TavernDatabase` 相同的 schema/索引，
   不是"看着对"）：`limit+1` 探测 → 多了就**丢掉最旧那条**再反转成升序。实测结果：

   | 库里有 | 页数 | 最终加载 | 完整性 |
   |---|---|---|---|
   | 0 / 1 / 49 / 50 | 1 | 0 / 1 / 49 / 50 | ✅ |
   | 51 | 2 | 51 | ✅ |
   | 100 | 2 | 100 | ✅ |
   | 101 | 3 | 101 | ✅ |

   `EXPLAIN QUERY PLAN` 是 `SEARCH messages USING COVERING INDEX idx_messages_session
   (session_id=? AND id<?)` —— 一条索引同时满足过滤、排序、取列，**不需要迁移**、也不用回表。
   删掉中间一段（40..60）再从头翻：80 条、顺序连续、没有 40..60，**不重不漏**。
   ⚠️ 这是 SQLite 引擎的行为（Android 用的是同一个引擎），**不是**在 Android 上跑过。

## 0. 一句话

列表只加载**最近 N 条**并向上翻页；**生成路径（提示词 + 世界书扫描）改为发送时从库里读全量历史**，
不再依赖"界面上那条时间线必须是全量"。这两件事必须**一起做**，只做前者会把提示词和历史一起截断。

## 1. 现状（已验证）

| 事实 | 证据 |
|---|---|
| 存储是手写 `SQLiteOpenHelper`，`messages(id INTEGER PRIMARY KEY AUTOINCREMENT, session_id, is_user, is_system, content, send_date)` | `data/chat/impl/TavernDatabase.kt` |
| 索引 `idx_messages_session(session_id, id)` **已存在** → 分页查询走索引，**不需要 schema 迁移** | 同上 |
| 读法是**一次全量**：`messages(sessionId)` → `ORDER BY id ASC` | `SqliteChatRepository.messages` |
| 全量读只有 3 个调用点：开会话、导出、换开场白 | `ChatViewModel` 的 `openSessionInternal` / `exportChat` / `selectGreeting` |
| 打开会话时把结果整体映射成 `rows`（`uiKey = "m"+id`、`dbId = id`） | `openSessionInternal` |
| 列表是 `reverseLayout = true` + `itemsIndexed(displayRows.asReversed())`，key = `uiKey` | `ChatScreen` |
| 消息操作**已按 `uiKey`/`dbId`**，不存在"UI 下标 ↔ 库行号"耦合 | `deleteMessageAt` / `rewindToMessage` / `setSwipe` |
| swipe 备选只在**最后一条助手消息**上，且开会话时按 `MAX(id)` 那条取 | `openSessionInternal` 的 `savedSwipes` |
| 生成用的历史 = `rows` 直接映射（`ChatMessage(role, content)`），**没有上下文预算、没有截断** | `beginCompletion` 里的 `val history` |
| 世界书扫描也吃同一份 `history`，内部按 `MAX_SCAN_DEPTH = 1000` 取尾部 | `LorebookScanner` |
| 入场动画只给 `u*/p*` 开头的行；`m{dbId}` 的 `bornSeq` 恒 -1 → **从库里来的行永远不播入场** | `ChatScreen.bornSeq` |

## 2. 决定清单

| # | 决定 | 一句话理由 |
|---|---|---|
| **D1** | 生成路径改为**发送时读全量历史**（新私有方法 `loadPromptHistory`），`rows` 只服务显示 | 提示词/世界书扫描不能跟着"窗口"走；见 §4 |
| **D2** | 首屏 **N = 50**（含最后一条），`hasMore` 用 `limit + 1` 探测 | 不用 offset，不依赖 `messageCount` 是否新鲜 |
| **D3** | 游标 = **已加载窗口中最小 `dbId`**；查询 `id < ? ORDER BY id DESC LIMIT ?`，回来反转成升序 | 删除留空洞不影响；ADR 0003 的签名就是 `(sessionId, limit, beforeId)` |
| **D4** | 新页**追加在 `rows` 头部**（反排列表的尾部 = 视觉上方），**不做锚点补偿** | key 稳定 + 已有项下标不变 → 视口天然不动；待真机验（§8.2） |
| **D5** | 触发条件：最后一个可见项下标 ≥ `总项数 - 4`，且 `hasMore && !loading` | 反排列表里"上方"= 下标大 |
| **D6** | 防重入：`loading` 标志；结果按 `dbId` 去重；切会话 `pagingJob.cancel()` + 落地前校验 `sessionId` | 三件事都不贵，缺一样就会串会话 |
| **D7** | 开场白判据改为**会话级事实**（`firstMessageId` + `hasUserMessage`），不再用"窗口第一条" | 分页后窗口第一条不是会话第一条；见 §9 |
| **D8** | 删除 / 撤回 / 重新生成 / swipe / 导出**保持现状**（尾巴永远是完整的） | 它们只动"最新那一段"；见 §9 第 5 条 |
| **D9** | 不做：双向分页、消息搜索、按 `send_date` 排序、把分页规则塞进 `core`、虚拟化/回收 `rows` | 没有需求；`core` 里没有可测的纯逻辑（ADR 0003 已划归 `data`） |
| **D10** | 顺手修 `ChatRepository.messages` 那句与 ADR 相反的注释 | 现在写着"分页等长聊天出现再加"，ADR 说"不许整表载入" |

## 3. 分步实施（每步独立可回归、独立 tag）

| 步 | 做什么 | 怎么验 | 回退 |
|---|---|---|---|
| **S1** ✅ `e939f4d` | 生成路径的历史来源从 `rows` 换成 `loadPromptHistory()`（DB 全量，排除被重生成那一行改用 `dbId`）。**不动分页** | 请求预览与旧版逐字相同：发送 / 重新生成 / 继续 / 世界书命中（同一会话同一条消息） | 一个 commit（`git revert e939f4d`） |
| **S2** ✅ `daf4676` + `bb8e59a` | 数据层分页 API（`messagePage` / `firstMessageId` / `hasUserMessage`）+ 首屏 50 + 上滑加载 + `GenState` 四个新字段 + 会话级开场白判据 | 300+ 条会话：首屏、上滑不跳、撤回/删除/重生成/切会话 | `git revert bb8e59a daf4676` |
| **S3** ✅ | 收尾：失败态改成"读取失败，点一下重试"那一行（不再弹一闪而过的提示、也不自动重试）、首屏对账日志、文档 | 断网下上滑：出现重试行、点它才重试；日志 `补一页 … cursor=… hasMore=…` | 一个 commit |

**S1 必须先做**：它把"时间线必须是全量"这条隐含依赖拆掉；有了它，S2 才只是"显示变少"，而不是"提示词跟着变少"。

## 4. D1：生成路径的历史来源（最关键的一条）

**问题**：今天 `beginCompletion` 直接把 `rows` 映射成 `history` 交给 `PromptBuilder` 和 `scanWorldInfo`。
分页后 `rows` 只剩 N 条 → 提示词少一半、世界书扫描深度 1000 也够不着（`MAX_SCAN_DEPTH`）。

**候选**：

| 方案 | 做法 | 代价 | 判断 |
|---|---|---|---|
| **A（推荐）** | 发送时 `withContext(IO) { chatRepository.messages(sessionId) }` 读全量，映射成 `history`，再交给现有的后台组装 | 一次全量读（本来就是这么读的，只是从"开会话时"挪到"发送时"）；长会话有峰值内存 | **选它**：行为与今天**逐字相同**，分页只影响显示 |
| B | 按 token 预算从尾部往前读（`messagesBefore` 循环） | 会**截断**历史 → 提示词内容变化 → 需要夹具 + 用户拍板 | 不在 B6 做，见下 |

**为什么 A 可以接受**：ADR 0003 的"不许整表载入"说的是**显示**不该整表载入（长聊天 OOM 指的是
一直把整场聊天放在内存里并参与重组）。生成必须看到全量，是因为 `PromptBuilder` **没有上下文预算**、
`MAX_SCAN_DEPTH = 1000` —— 那是另一个缺口（原版按 `openai_max_context` 截断），不是分页这一步能顺手修的。

**B 的后续**：真要做，入口只有 `loadPromptHistory` 一处；要先录夹具（原版的 context 截断行为）、
要用户点头，才算一次兼容性变更。设计上给 B 留位，不实现。

⚠️ 重新生成要"当作被改写那一行还没生成过"：今天用 `uiKey` 排除，改读 DB 后要用 **`dbId`** 排除
（`replace?.dbId`）。`dbId` 为 null（本轮刚发起、还没落库）时不用排除——那时它也不在库里。

## 5. 逐条回答 plan 页的 9 个问题

| # | 问题 | 结论 |
|---|---|---|
| 1 | 首屏 N 条是否包含生成中的占位行？ | **不包含**。占位/流式行在 `gen.inflight`，由列表在合成层 `rows + inflightRow`，分页只塑造 `gen.rows`。首屏 = 库里最后 N 条已提交消息 |
| 2 | `reverseLayout` 下向上加载是头插还是尾插？锚点怎么办？ | **尾插**（`rows = page + rows`，反排列表的尾部 = 视觉上方）。**不需要锚点补偿**：key 是 `uiKey`、已有项下标不变、新项落在视口之外 → 视口不动。`scroll` 那套补偿是"跟底方向"，这里一行都不用改。**真机必须验**（§8.2） |
| 3 | 快滚如何防重入 / 重复游标？ | `loading` 标志挡住并发；落地时按 `dbId` 去重（同一窗口被请求两次也不会重复插入）；游标每次从**当前的** `rows` 头部取，不缓存"请求时的游标" |
| 4 | 加载中删除消息，游标越过被删行怎么办？ | `id < cursor` 是**区间**查询，不是分页偏移：游标那条被删了，它之前（更小 id）的消息照样能查出来，**不会漏也不会重**。这是选 id 游标而非 offset 的直接收益 |
| 5 | 切会话如何取消旧的分页请求？ | `pagingJob?.cancel()` 在 `openSessionInternal` 开头（和停流同一位置）；落地前再比一次 `_state.value.sessionId == id`，双保险 |
| 6 | 删除/撤回/重生成是否始终用稳定 id？ | 是，且**不用改**：三者都作用在"最新那一段"，而尾巴任何时候都是完整的。撤回的 `rows.take(index)`/`drop(index)` 仍然正确——被撤回那条在窗口里，比它新的必定也在 |
| 7 | 分页期间新消息到达，尾部合并规则？ | 两个方向互不干扰：新消息只往尾部 append（id 更大），更早的页只从头部 insert（id 更小）。不变式：`rows` 恒为**连续尾段** `[oldestLoadedId, 最新]`，中间不留洞 |
| 8 | id 游标会不会漏/重？ | **不会**。`AUTOINCREMENT` 单调，删除只留空洞；`id < cursor ORDER BY id DESC LIMIT n` 再反转 = 紧邻的更早一段。导入的会话也是按插入顺序拿 id，与 `send_date` 无关 |
| 9 | 导入的旧会话（`send_date` 重复/坏行已丢）还能按 id 排吗？ | 能。今天就是 `ORDER BY id ASC`，分页后仍是 `ORDER BY id`；`send_date` 只用于导出，不参与排序（这条写进不变量） |

## 6. 数据层 API（`data/chat`）

```kotlin
interface ChatRepository {
    /**
     * 一页消息（**升序**返回）。`beforeId = null` 表示"最新的一页"。
     * 内部按 `id < beforeId ORDER BY id DESC LIMIT limit+1` 查，反转后丢掉探测用的那一条。
     */
    fun messagePage(sessionId: String, limit: Int, beforeId: Long?): MessagePage

    /** 会话的两端事实：第一条消息 id（没有消息 = null）+ 有没有用户消息。开场白判据用。 */
    fun historyEdges(sessionId: String): HistoryEdges
}

data class MessagePage(val messages: List<StoredMessage>, val hasMore: Boolean)

data class HistoryEdges(val firstMessageId: Long?, val hasUserMessage: Boolean)
```

要点：

- **签名与 ADR 0003 对齐**（`messages(sessionId, limit, beforeId)` 的语义），只是叫 `messagePage` 并带
  `hasMore` —— `limit + 1` 探测，不额外查 `COUNT(*)`；
- 页内 SQL 走已有索引；**不新增表、不改 schema、不写迁移**；
- `historyEdges` 一条 SQL 两个聚合（`MIN(id)` / `MAX(is_user)`），比"读全量再看"便宜且不随聊天变长；
- 顺手把 `messages()` 的注释改成"全量读只给导出/生成用；显示走 `messagePage`"（D10）。

## 7. VM 状态与游标

`GenState` 新增四个字段（都属于"这一条时间线"的事实，跟着 B5-4 的分组走）：

| 字段 | 含义 |
|---|---|
| `historyHasMore: Boolean = false` | 还有更早的没加载 |
| `historyLoading: Boolean = false` | 有一页在路上（挡住重复触发） |
| `firstMessageId: Long? = null` | **会话第一条**消息的 id（不是窗口第一条） |
| `sessionHasUserMessage: Boolean = false` | 全会话有没有用户消息（开场白判据） |

游标**不单独存**：`rows.firstNotNullOfOrNull { it.dbId }` 就是"当前最小已加载 id"，每次请求现取 ——
少一个要与 `rows` 手工同步的状态（删/撤回/切会话都不必记得改它）。

`loadOlderHistory()` 的形状：

```
if (historyLoading || !historyHasMore) return
if (rows 的头没有 dbId) return            // 极端：新会话还没落库
把 historyLoading 置 true
job = viewModelScope.launch {
    page = IO { messagePage(id, 50, rows 的头 dbId) }
    落地前校验 sessionId
    合并：rows = page.messages(过滤掉已存在的 dbId) + rows
    hasMore = page.hasMore；loading = false
}
```

失败：`historyLoading = false`、`hasMore` **不动**（可重试），`notify("更早的消息没读到")`。

## 8. 界面（`ChatScreen`）

### 8.1 触发与指示

- 触发用 `derivedStateOf` 读 `listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index`（反排里越大越靠上），
  `>= totalItems - 4` 时调 `viewModel.loadOlderHistory()`；
- 顶部的加载指示是一个**只有高度和转圈的 item**（放在列表最末，即视觉最上方），`historyLoading` 时为真。
  界面不写解释性文案（`app/AGENTS.md`）；读完了就**不占位**（item 不出现），不留空白条；
- 失败只弹 `Snackbar`（现有 `notice` 通道），不停自动重试。

### 8.2 为什么"不跳"（要真机验证的那一条）

反排列表的锚是 `firstVisibleItemIndex`（= 当前**最靠下**的可见项）+ 它的偏移。把头插一页（= 列表尾部追加）
既不改变已存在项的下标，也不改变这两件事 → 视口不动。**但**这条推论依赖
「Compose 在 `reverseLayout` 下确实按 item 锚定而不是按内容高度锚定」，与现有那套跟底机关无关，
所以 §10 的真机清单第 2 条专门验它（日志 `tag=scroll 补页 idx=… 项数=… 首可见=…`）。

若真机证伪，兜底方案是**记录锚点 `uiKey` + 偏移，插入后用 `scrollToItem` 回填**（一行 `scroll` 日志可判）；
再不行才考虑"先测高再插入"。**不到必要不写兜底**。

## 9. 被打破的假设清单（改代码时照着对）

| # | 位置 | 现在假设 | 分页后 |
|---|---|---|---|
| 1 | `beginCompletion` 的 `val history` | `rows` 就是全部 | 改读 DB（D1） |
| 2 | `scanWorldInfo(history=…)` | 同上 | 同上（同一份 `history`） |
| 3 | `selectGreeting` | `rows.any { isUser }` 判断"聊过没有"；`rows.mapIndexed { i==0 }` 改第一条 | 用 `sessionHasUserMessage` + `firstMessageId`；**并去掉那次全量读** |
| 4 | `ChatScreen` 开场白 | `canSwitchGreeting` / `shownGreeting` / `isFirstSettled` 都基于"窗口第一条" | 用 `!sessionHasUserMessage` 门住：**没有用户消息的会话，时间线最多只有一条**（开场白）——助手消息只能由"用户说过话"长出来，撤销也只会把它之后的删掉。这条推论在 S2 真机上用一条日志核对（`开场白判据 行数=… 有用户消息=…`）；显式用 `firstMessageId` 判"是不是第一条" |
| 5 | `deleteMessageAt` / `rewindToMessage` / `regenerateLast` / `setSwipe` / `continueLast` | 只用"最新那一段" | **不用改**（D8） |
| 6 | `exportChat` | 全量读 | **不用改**（导出必须全量） |
| 7 | `ChatScreen` 入场动画 `bornFloor` | 窗口里的 `m*` 行不播动画 | 分页进来的一律是 `m*` → **不用改** |
| 8 | `ChatScreen` 回底 effect（`LaunchedEffect(rows.size, roundId)`） | size 变了就考虑回底 | 上滑加载也会改 size。现有分支 `!mine && !roundStarted && !atBottom → return` 挡住"读者在往上翻"的情形；**贴底时理论上也可能触发**（列表不满一屏时全部可见，末项下标天然 ≥ total-4），此时它只做 `scrollToItem(0)`，而人已经在 0 → 空操作。**不用改**，S3 在日志里核对一次 |
| 9 | `ConfigSheets.hasUserMessage(state)` | 读 `transcript` | 已确认**没有调用方**（死代码）→ S2 顺手删掉，别留着误导 |

## 10. 验证计划

**本机能跑的**：只有 7 个 check + `tools/test-core.sh`（core 单测）。分页在 `data` → core 覆盖不到。

**CI**：铁律 job（含棘轮）/ 纯 JVM 单测（会编 `:data`）/ 出 debug APK（会编 `:app`）。

**`data` 层怎么自证**（没有 instrumented test、本机也没有 SDK）：

1. SQL 逐字 review（ADR 0003 本来就要求"SQL 只在一个文件、逐字读过"）；
2. **debug 包自检日志**：每页落地后比一次 `SELECT COUNT(*)` 与"已加载条数 + 还剩多少"，
   不一致就打 `AppLog.e("chat", "分页对账失败 库=… 已加载=… 游标=…")`；只在 debug 包跑；
3. 真机清单见下。

**真机清单**（300+ 条会话；日志 `tag=chat` / `tag=scroll`）：

1. 打开 300+ 条会话：首屏 50 条、直接贴底、耗时（日志 `开会话 …ms`）；
2. **连续上滑到顶**：一页一页加载，**视口不跳**（这一条是 D4 的验证）、加载指示出现又消失；
3. 上滑到底之后**继续发一条**：新气泡照常出现、位置正确、不重复；
4. 加载中**切走再切回**：没有串会话的消息（日志里 `session=` 前缀对得上）；
5. 加载过的旧消息上**长按 → 撤回**：只删该删的（库里剩多少与界面一致）；
6. **重新生成 / 继续 / 切 swipe**：与分页前行为一致；
7. **导出**：内容仍然是全部（不是 50 条）；
8. 断网（飞行模式）下上滑：不崩、给提示、恢复网络后能再加载。

## 10.5 S2 实施记录（2026-11-29，`daf4676` + 修 `bb8e59a`）

**S2 的四个值**：commit `bb8e59a`｜tag `apk-m244`｜sha256
`5051f0d7e39053f9057a6b51a63ee9e92449454fa069752b75d01c03a2f61137`（本机复算一致）｜
`BUILD_ID` = `bb8e59ad0006de5965b32c78ee03531000eb02b8`（`classes17.dex`）；签名 `55:E0:C6:…:0B:E7` 一致。
（`apk-m243` 是同一个提交先用过的号，因 release 撞名废掉，见文末"出包事故"。）


**落地形态**（与上面设计的差异都是"照代码说话"）：

| 处 | 实际做法 |
|---|---|
| 数据层 | `messagePage` / `firstMessageId` / `hasUserMessage` 三个方法；SQL 就是 §6 的形状，`limit+1` 探测 |
| 首屏 | `openSessionInternal` 里 `messagePage(id, HistoryPageSize, null)`，`HistoryPageSize = 50` |
| 上滑 | `loadOlderHistory()`：游标现取 `rows` 头部 `dbId`；切会话时整页丢弃，`rows` / `historyLoading` / `historyHasMore` 三个字段都按 sessionId 门住 |
| 触发 | `derivedStateOf` 算 `nearHistoryTop`；`LaunchedEffect(nearHistoryTop, rows.size, hasMore)` 调加载 |
| 指示 | `historyLoading` 时在列表**末尾**（视觉最上方）加一个 `读取中…` 的 item，读完即消失 |
| 开场白 | `canSwitchGreeting` / `isGreetingMessage` 用 `sessionHasUserMessage` + `firstMessageId`；`selectGreeting` 不再整场读 |
| 会话级事实 | 打开会话时查一次；发送用户消息置 `true`；删除 / 撤回后重算 `hasUserMessage` 与 `firstMessageId` |

**S2 自己引入过一条回归（已修）**：`ChatScreen` 那条"新消息进列表就回底"的 effect 原来以
`state.gen.rows.size` 为 key —— 分页补页也会改 size，于是"用户正翻历史 + 回复还在流式"时会被拽回底部。
改成以 `rows.lastOrNull()?.uiKey` 为 key（尾部有新行才回底）。**这类 bug 编译期看不出来**，
只能靠"分页改了哪些 width/size 敏感的 effect"逐条过。

**出包事故（记一笔）**：S2 第一次打的 tag 是 `apk-m243`（指向 `daf4676`），CI 绿、release 已建；
补了回底 effect 的修复后**把同一个 tag 挪到新提交**再推 —— tag run 里
`softprops/action-gh-release` 报 `Too many retries.`（release 对象已存在），留下一个**空 release**。
改用新 tag `apk-m244` 才正常出包。教训：**别复用已发布过的 tag 名改指向**，要么起新号，
要么先在网页上删掉旧 release。

**真机回执（2026-11-29）**：S1 已在真机验过 —— 用一份 321 条的导入会话，世界书条目只由**第 1 条**
（不在首屏 50 条里）触发；把该条目的 `scanDepth` 调到 1000 后条目**成功激活**，请求里也看得到第 1 条。
这直接证明"提示词历史 = 库里全量"，不是界面窗口。

**S2 真机回执（2026-11-29）**：用户回执"分页已经通过了" —— 含最关键的 D4（反排列表向上加载
**视口不跳**，所以 §8.2 的兜底方案**没有用上**，也没写进代码）与"翻着历史时补页不拽回底部"。

**S3 收尾（同日）**：

- 失败不再只闪一次 Snackbar：`GenState.historyError` + 列表末尾一行「读取失败，点一下重试」，
  **只在点击时重试**（自动重试会在"一直断网"时变成失败循环）；
- 首屏对账：`!hasMore && 首屏条数 != session.messageCount` 时打 `AppLog.e("chat", "分页对账失败 …")`
  —— 不额外查库，用的是已经取到的计数；
- **没有单独出包**（按用户要求少跑 CI）；这三点会在下一次出包时一起验。

**验收状态（2026-11-29）**：`apk-m245` 真机回执通过 —— 正常分页不回归、导出日志里搜不到
「分页对账失败」。失败态那行（「读取失败，点一下重试」）没能在真机触发（补页读本地 SQLite，
断网不会失败），**只有代码审查**。`data` 层仍然没有自动化测试（SQL 只做过 sqlite3 边界实测与 review）。

## 11. 预算、风险、不做的事

**预算**（初估，实施时按实测记）：

| 位置 | 行数 |
|---|---|
| `ChatRepository` + `SqliteChatRepository` | +80~110（2 个方法 + 2 个 DTO + SQL + 注释） |
| `GenState` | +8~12（4 个字段） |
| `ChatViewModel` | +60~90（`loadOlderHistory` + `loadPromptHistory` + 开场白判据 + 日志） |
| `ChatScreen` | +15~25（触发 + 指示 item） |

⚠️ 棘轮**只降不升**，而 B5 收尾时基线刚重定（3138 / 453）。这一批是**真加逻辑**，不是搬家：
预算要按实测改一次，并在 `tools/viewmodel-budget.txt` 里写明"这是分页的真实成本"（和 B5 的
"脚手架"区分开）。若 VM 涨超 100 行，先怀疑是不是把仓库逻辑写进了 VM。

**风险**：

- 反排列表"尾插不跳"是**推断**（§8.2），真机若证伪要走兜底；
- 发送时全量读的长会话峰值内存**没有量过**（今天开会话时也全量读，量级相同）；
- `data` 层没有自动化测试，SQL 写错只能靠真机 —— 所以 S1/S2 必须分批、每批只动一条链。

**不做**（写清楚，免得下一个人重开）：

- 不做双向分页 / 不虚拟化 / 不回收 `rows`（回收会让 `uiKey` 与选区、swipe、撤回全乱）；
- 不做消息搜索（要搜索就另开一页，用 `LIKE` + 索引，别塞进这条链）；
- 不改 `send_date` 排序（导入的旧会话本来就靠 id）；
- 不把分页塞进 `core`（I/O 关注点，`core` 里没有可测的纯逻辑）；
- 不在这一批做"按上下文预算截断历史"（那是 D1 方案 B，需要夹具与用户拍板）。
