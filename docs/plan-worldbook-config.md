# 世界书配置三级覆盖（R3 / #7 #8 #10）· 设计稿

> 2026-11-30。开工前先写这一页；实施按 §5 的分步来，每步都能单独编译/出包。
>
> **进度（2026-11-30 完成）**：第 1–5 步已实施（模型/解析、prefs 编解码、扫描接线、
> 会话与卡的书单页 + 条目页）；第 6 步部分完成：卡配置旧「内嵌世界书」页暂留（仍可用），
> `ConfigKind.WorldBook` 的旧选择页保留未删。UI 词表已补两页。
> 现状与缺口见 [plan-req-2026-11-30.md](plan-req-2026-11-30.md) 的 #7/#8/#10。

## 1. 现状（代码为证）

| 层 | 全局书 | 卡内嵌书 |
|---|---|---|
| 书级开关 | `WorldBookRepository.setEnabled`（每本一个开关） | 无（整本总是参与） |
| 条目开关 | `disabledEntries` / `forcedEntries`（按书存，相对文件 `disable`） | `CardBookOverride`（按卡存，`off` / `forcedOn` 相对文件 `enabled`） |
| 会话层 | `ConfigOverride.worldBookNames`（只选**哪些全局书**参与） | **完全没有入口** |
| 卡层 | `ConfigOverride.worldBookNames` | 即 `CardBookOverride` |

生效逻辑在 `scanWorldInfo`：卡内嵌书先按 `bookDisabled/bookForced` 过滤，全局书按
`effectiveWorldBookNames ?: book.enabled` 过滤。**没有条目级的会话/卡级覆盖**，也没有"整本内嵌书
不参与"的开关。

## 2. 目标

会话 > 角色卡 > 全局/文件，**书级 + 条目级**都能覆盖；界面与全局设置同一套（每本书右侧开关、
点进去逐条开关）。内嵌书在会话配置里也要能配（#8/#10）。

## 3. 数据模型

`core/model` 新增纯值类型（`ConfigOverride` 的一个字段）：

```kotlin
/** 一本书的覆盖。enabled = null 表示跟随；entries 缺席 = 跟随，true = 强开，false = 强关。 */
data class BookOverride(
    val enabled: Boolean? = null,
    val entries: Map<Int, Boolean> = emptyMap(),
)

/** 键：全局书用书名；内嵌书用常量 [CARD_BOOK_KEY]（"@card"，书名不会长这样）。 */
const val CARD_BOOK_KEY = "@card"
```

`ConfigOverride` 加：

```kotlin
val bookOverrides: Map<String, BookOverride>? = null
```

语义沿用现有纪律：**null = 跟随；非 null 的 map 里没有的那本书/那条 = 跟随该层**。
`worldBookNames` 保留（书级选择的紧凑表示），但**新界面的书级开关写 `bookOverrides`**；
解析时两者都看：`bookOverrides[key]?.enabled ?: (worldBookNames 里有没有它) ?: 下一层`。
（`worldBookNames` 是空集 = 明确全不要，这个语义不能丢。）

## 4. 生效解析（纯函数，`core/lorebook`）

```kotlin
data class BookLayers(
    val session: BookOverride?,   // 会话层
    val card: BookOverride?,      // 卡层（内嵌书由旧 CardBookOverride 迁移/合成）
)

/** null = 用文件/书自身的默认值。 */
fun effectiveBookEnabled(layers, fallback: Boolean): Boolean
/** null = 用文件里的 disable 字段。 */
fun effectiveEntryEnabled(layers, uid: Int): Boolean?
```

- **内嵌书**：`fallback`（书级）= true；条目 fallback = 文件 `enabled`。
  卡层由 `CardBookOverride(off, forcedOn)` **读时合成**：`off → false`、`forcedOn → true`；
  写时只写新字段（旧字段留作迁移来源，不再写）。
- **全局书**：书级 fallback = `book.enabled`；条目 fallback = 文件 `disable` 再叠加仓库里已有的
  `disabledEntries/forcedEntries`（那是"全局层"，不搬家）。
- 会话层/卡层的 `entries` 缺席就是"跟随"，**不预填整本书的快照** —— 只存用户真正改过的条目，
  不然一本书 200 条会整份抄进 prefs。

## 5. 实施分步

1. **模型 + 解析 + 单测**（无界面）：`BookOverride`、`bookOverrides`、`effective*` 纯函数；
   单测覆盖"跟随 / 覆盖 / 空集 / 两层都有 / 旧 CardBookOverride 合成"。
2. **持久化**：`PreferencesConfigOverrideRepository` 增加 `KEY_BOOK_OVERRIDES` 编解码
   （记录用 `\u001F` 分隔，记录内字段用 `\u001E`；书名里不可能出现这两个控制字符）。
   老数据零迁移（`worldBookNames` 与 `CardBookOverride` 原样能读）。
3. **扫描接线**：`scanWorldInfo` 用解析结果过滤内嵌书（书级 + 条目级）；
   全局书按 `worldBookNames`/`bookOverrides.enabled` 过滤，条目级覆盖交给 core 的 `WorldInfoInputs`
   （把"每本书的条目覆盖"作为输入传进去，core 只管过滤）。
4. **会话界面**：会话配置 →「世界书」从"选全局书"的 `ConfigPicker` 换成**书单页**：
   卡内嵌书（有才显示）+ 每本全局书，行尾开关（生效值），点进去是条目页（同一套
   `WorldBookEntryRow`，三态开关写会话层）。页头右上菜单给「恢复全部跟随」（清这一层的覆盖）。
5. **卡界面**：详情 → 配置 → 世界书同样换书单页；条目开关写卡层（新字段），
   旧 `CardBookOverride` 读时合成、首次写新字段。
6. **清理**：`ConfigKind.WorldBook` 的旧选择页入口删掉（或保留给"快速多选"？不保留，避免两套）；
   `docs/ui-map.md`、`app/AGENTS.md` 同步；`check-ui-map` 绿。

每步一个提交；第 3 步之后就能出包看"条目真的进/出了"。

## 6. 风险与边界

- **prefs 体积**：只存 "改过的条目"，不是整本快照；删会话/删卡时已有的清理逻辑要带上新字段
  （`deleteSession` / 卡配置清理处各加一行）。
- **两张表并存**：`CardBookOverride` 短期还在（读时合成）。旧数据不清空；如果以后要删，
  先写一次迁移把所有卡合成到新字段，再删旧 key。
- **全局书的条目覆盖**仍然在书仓库里（那是全局层），本设计只加会话/卡两层；
  不把全局层搬进 `ConfigOverride`，避免"一份数据两个家"。
- **UI 一致**：开关显示的是**生效值**（会话覆盖 > 卡 > 全局），但用户点了写的是**当前层**；
  「恢复跟随」是页头菜单，不在每行加第三态 —— 行里塞第三态会把 56dp 行撑坏
  （和世界书条目的三态结论一致：行里只放两态开关）。
