package app.tavern

import app.tavern.core.model.ChatMessage
import app.tavern.core.model.ChatRole
import app.tavern.core.model.ConfigOverride
import app.tavern.core.model.ModelProfile
import app.tavern.core.model.ModelProfiles
import app.tavern.core.preset.EffectiveConfig
import app.tavern.core.preset.GlobalDefaults
import app.tavern.core.preset.PresetDefaults
import app.tavern.core.preset.promptBudgetTokens
import app.tavern.core.preset.resolveContextTokens
import app.tavern.core.preset.PromptOrderEntry
import app.tavern.core.preset.SamplingPreset
import app.tavern.core.preset.SamplingTexts
import app.tavern.core.preset.resolveEffectiveConfig
import app.tavern.core.prompt.AuthorNote
import app.tavern.core.regex.BuiltinRegex
import app.tavern.core.regex.RegexScript
import app.tavern.data.cards.CardRef
import app.tavern.data.chat.ChatSession
import app.tavern.data.presets.PresetRef
import app.tavern.data.settings.Persona
import app.tavern.data.worldinfo.WorldBookRef

/**
 * 界面状态与它周边的值类型。
 *
 * 为什么单独成文件（2026-11-28，B5-0 的第一步）：这些类型原来是 `ChatViewModel` 的嵌套类，
 * 结果"看一个状态字段要翻 3,700 行的类"。它们本质是**数据**（不可变 UI 状态与其行/占位/草稿），
 * 和 ViewModel 的编排职责不是一回事。搬出来是纯搬迁：字段、默认值、getter 语义一律不动。
 *
 * 注意：`UiState` 的生效值 getter 只做"取用"，规则在 `core/preset/EffectiveConfig.kt`（B1）。
 */
/** 一本全局世界书的条目列表（设置页点进去看）。 */
data class WorldBookEntryView(
    val uid: Int,
    val title: String,
    val keys: List<String>,
    val preview: String,
    /** 生效状态 = 文件里的 disable **叠加** 应用里的手动开关。 */
    val enabled: Boolean,
    /** 文件里本来就是关的（界面要说明"文件里就是关的"）。 */
    val disabledInFile: Boolean,
    /** 应用内强制开启（文件里关着、被本机打开）。 */
    val forcedOn: Boolean,
)

/**
 * 会话/卡作用域下的某一本书（R3）：书级 + 条目级由该层的 `ConfigOverride.bookOverrides` 决定。
 *
 * [entries] 里的 `enabled` 已经是**该层生效值**（会话 > 卡 > 文件）；点开关写的是**当前层**。
 */
data class ScopedBookView(
    val scope: ConfigScope,
    val key: String,
    val title: String,
    val embedded: Boolean,
    val entries: List<WorldBookEntryView>,
)

/** 书单页的一行：哪本、几条、这一层生效的开关。 */
data class ScopedBookRow(
    val key: String,
    val title: String,
    val entryCount: Int,
    val enabled: Boolean,
    val embedded: Boolean,
)

data class WorldBookView(
    val name: String,
    val entries: List<WorldBookEntryView>,
    /** false = 还在读文件（界面显示"读取中"）。 */
    val loaded: Boolean = false,
    /** 搜索词（空 = 不过滤）。条目页顶部的搜索框读它。 */
    val query: String = "",
    /** 这本书原本有多少条（搜索时用来显示"N / M"）。 */
    val total: Int = 0,
)

/** 条目全文页（世界书条目与卡内嵌书条目共用）。 */
data class WorldBookEntryDetail(
    val title: String,
    val keys: List<String>,
    val content: String,
    val enabled: Boolean,
    /** 页头副标题：「书：名字」/「卡内嵌书：卡名」。 */
    val source: String,
    /** 可编辑的条目（全局书）：为 null 表示只读（卡内嵌书暂不支持在这里改）。 */
    val editableUid: Int? = null,
)

/**
 * 正在编辑的世界书条目（R7）：全局书条目的正文/关键字/顺序/开关。
 *
 * [uid] 为 null = 新增（保存时由仓库分配 uid）。卡内嵌书不进这个流程（要改 PNG，另说）。
 */
data class WorldBookEntryDraft(
    val bookName: String,
    val uid: Int?,
    val keysText: String,
    val content: String,
    val orderText: String,
    val enabled: Boolean,
)

/**
 * 正在编辑的预设提示词（R7）。[identifier] 为 null = 新增（保存时生成 `custom-<时间戳>`）。
 * 注入口（`chatHistory` 那些）没有正文，不会进这个流程。
 */
data class PresetPromptDraft(
    val presetName: String,
    val identifier: String?,
    val displayName: String,
    val content: String,
)

/** 一次性提示（导入/删除的结果），用 Snackbar 显示；`id` 保证同一条不会重复弹。 */
data class Notice(val id: Long, val text: String)

/**
 * 正在编辑的模型档案（草稿）。
 *
 * 为什么用草稿而不是直接改库里的那行：Key 与请求头是手打的，边打边落库会出现
 * "打了一半的 Key 已经把能用的 Key 覆盖掉"。只有点「保存」才写库。
 */
data class ProfileDraft(
    /** null = 新建。 */
    val id: String? = null,
    val name: String = "",
    val baseUrl: String = ModelProfiles.FALLBACK_BASE_URL,
    val model: String = ModelProfiles.FALLBACK_MODEL,
    /** 上下文长度（tokens）；空串 = 跟随预设/默认。只收数字，保存时再转 Int。 */
    val contextText: String = "",
    val apiKey: String = "",
    /** 「一行一条 Name: value」的原始文本。 */
    val headersText: String = "",
    val isDefault: Boolean = false,
) {
    val isNew: Boolean get() = id == null

    val canSave: Boolean
        get() = name.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank()
}

/**
 * 一条**已提交**的消息行。
 *
 * 身份不变量（K1–K5，改这里之前先读）：
 * - **K1**：`uiKey` 在行的存活期内**永不改变**（补 `dbId`、换正文、切 swipe、定稿都不变）；
 * - **K2**：只要求在**一次 ChatScreen 组合的生命周期内**唯一 → 不持久化、不落库；
 * - **K3**：命名空间不重叠 —— `m{dbId}`（库里读出来的）/ `u{seq}`（本次发的用户消息）/
 *   `p{seq}`（这一轮新生成的行）。重新生成**不新开 key**：它复用被改写那一行的 `m{dbId}`。
 * - **K4**：组合存活期内**不得从库里重建 `rows`**（撤回改成"按 dbId 删 + 就地移除行"）；
 *   重建会让本次新建的行换 key → LazyColumn 当新条目、重播淡入；
 * - **K5**：`dbId` **不参与 key**，它只用于 DB 操作与"是否已落库"。
 */
data class ChatRow(
    val uiKey: String,
    val role: ChatRole,
    val content: String,
    val dbId: Long? = null,
)

/**
 * 正在生成的那一轮（**至多一个**）。
 *
 * 它不进 [GenState.rows]：占位/流式/定稿都是"rows + 它"合成出来的，
 * 所以生成中的内容永远不会被误当成"已保存的消息"（也不进提示词、不进导出）。
 */
data class Inflight(
    val roundId: Long,
    val sessionId: String,
    /**
     * 这一轮在界面上的**行身份**。
     *
     * 新消息：这一轮自己新建的 key（`p{seq}`）；重新生成：**被改写那一行原来的 key**
     * （`m{dbId}`）—— 那一行从没离开 `rows`，这是一次性改写同一个条目，不是"换一条"。
     */
    val uiKey: String,
    /** 非 null = 就地改写这一行（重新生成）。 */
    val targetDbId: Long?,
    /** 已收到的正文（空 = 还没吐字）。收缩窗口里它一直是空的（见 [GenState.collapse]）。 */
    val text: String,
)

/**
 * 重新生成的**平滑收缩窗口**（r2 §13.1）。
 *
 * 非 null = 那一行的高度正被窗口的动画值夹着：这段时间新 token 只攒不推（C2）、
 * 桥接三件套全关（C3）。为什么窗口要有自己的一份状态而不是从 `inflight` 推：
 * 0 字停止 / 失败时 `inflight` 已经清掉了，可"旧正文涨回来"还得走完同一条动画（C4）。
 *
 * [roundId] 是守卫：同一行上一轮留下的定时器不许把这一轮的动画掐掉。
 *
 * [growBack] = 这个窗口是**收尾之后补开的**：起点是占位高度、终点是收缩前的高度
 * （涨回来）；否则是开场那个窗口（收缩前的高度 → 占位高度）。两者是相反方向的同一条动画。
 */
data class Collapse(
    val roundId: Long,
    val uiKey: String,
    val growBack: Boolean = false,
)

/**
 * 导航状态：现在在哪一页、哪个浮层开着（含详情页 → 二级页 → 全文页这条下钻上下文）。
 *
 * 为什么单独一组（B5-2，2026-11-28）：`Screen` 与其下钻上下文（详情页/设置二级页/选卡浮层/画廊）
 * 决定"看得见什么"，和聊天内容、配置值不是一类东西。只做归属调整，字段名与默认值不动。
 *
 * 分成两刀只是按引用量排队（B5-2a 顶层页面/浮层，B5-2b 下钻上下文），不是两类东西。
 */
data class NavState(
    val screen: Screen = Screen.Sessions,
    val chatOpen: Boolean = false,
    /**
     * 从卡详情页新建会话时置 true：关聊天时连详情页一起退掉。
     *
     * 为什么不在开聊天那一刻就关掉详情页：转场期间退场页渲染的是"它还是当前页时"的状态快照，
     * 数据一被清空，那 280ms 的退场页就成了空壳/别的页（2026-11-27 真机，详见 pitfalls「转场快照」）。
     */
    val returnToSessionsOnClose: Boolean = false,
    val settingsPage: SettingsPage? = null,
    val showCardPicker: Boolean = false,
    val galleryOpen: Boolean = false,
    /** 非 null 时显示角色详情页（覆盖在三栏之上，返回键先退它）。 */
    val detailCardId: String? = null,
    /**
     * 详情页停在哪个标签。存在这里而不是页面局部：进聊天/进配置二级页时详情页会被
     * 移出组合树，局部 `remember` 会归零（"从会话进来、返回停在简介"就是这么来的）。
     */
    val detailTab: DetailTab = DetailTab.Description,
    /** 角色卡配置的二级页（作用域：当前详情页那张卡）。 */
    val cardConfigPage: CardConfigPage? = null,
    /** 会话配置二级页（从聊天页 ⋮ 进）。 */
    val sessionConfigOpen: Boolean = false,
    /**
     * 三级配置的"选一项"页（模型 / 世界书 / 正则 / 预设）。
     *
     * 以前这些都做成底部抽屉（用户 2026-11-25：应该像设置页那样**跳二级页面**）。
     * 卡片里带作用域：会话级从「会话配置」进，角色卡级从详情页「配置」进。
     */
    val configPicker: ConfigPickerTarget? = null,
    /** 非 null 时显示某本全局书的条目列表。 */
    val worldBookView: WorldBookView? = null,
    /** 世界书条目全文页；非空 = 目的地是那一页。 */
    val worldBookEntry: WorldBookEntryDetail? = null,
    /** 会话/卡级世界书书单页（R3）；非 null = 目的地是那一页。 */
    val worldBookScope: ConfigScope? = null,
    /** 会话/卡级世界书条目页（R3）；非 null = 目的地是那一页。 */
    val scopedBook: ScopedBookView? = null,
)

/**
 * 编辑中的临时状态：草稿，以及"哪一页编辑器开着"。
 *
 * 为什么单独一组（B5-1，2026-11-28）：这些字段的生命周期是"打开编辑器 → 改 → 保存/取消"，
 * 和聊天、配置那些常驻状态不是一回事；混在 72 个字段里最容易被误改。
 * 本轮只做归属调整：字段名、默认值、语义一律不动。
 */
data class EditState(
    /** 非 null 时显示「预设提示词编辑」页（四级）：正文与增删（R7）。 */
    val presetPromptDraft: PresetPromptDraft? = null,
    /** 非 null 时显示「世界书条目编辑」页（四级）：正文/关键字/顺序/开关。 */
    val worldBookEntryDraft: WorldBookEntryDraft? = null,
    /** 非 null 时显示「档案编辑」页（三级）；null = 不在编辑。 */
    val profileDraft: ProfileDraft? = null,
    /** 编辑角色卡（从详情页 ⋮ 进）。 */
    val cardEditOpen: Boolean = false,
    /**
     * 这张卡是**刚从零建出来的**（R7 新建卡，2026-12-01 真机回执第 6 条）：
     * 它没有"原卡"，点 ✓ 直接写回这张，不该问「覆盖 / 另存」。
     * 第一次保存成功后清掉 —— 之后它和普通卡一样有三选。
     */
    val cardJustCreated: Boolean = false,
    /** 非 null 时打开"编辑预设"二级页（顺序开关与拖动都在那一页里）。 */
    val presetEditName: String? = null,
    /** 非 null 时显示「提示词全文」（从预设编辑页点进来）：值是 prompt identifier。 */
    val presetPromptDetail: String? = null,
)

/**
 * 连接参数、五项采样参数（全局这一层），以及三级继承里的会话级 / 角色卡级覆盖。
 *
 * 为什么单独一组（B5-3，2026-11-29）：这三样回答的是同一个问题——"发给模型什么"，
 * 和聊天内容、界面导航不是一类东西。**注意生效值不在这里**：请求只读 `UiState.effective*`，
 * 规则在 `core/preset/EffectiveConfig.kt`；这里存的只是各层的原始值（含用户的半截输入）。
 * 只做归属调整：字段名、默认值、语义一律不动。
 */
data class ConfigState(
    val baseUrl: String = "https://api.deepseek.com/v1",
    val apiKey: String = "",
    val model: String = "deepseek-chat",
    // ---- 采样参数（文本框保留原始输入，避免输入半截被强转） ----
    val temperatureText: String = "1.0",
    val maxTokensText: String = "0",
    /** top_p / 两个 penalty：空串 = 不指定（请求里不发）。用户 2026-11-25 第 2 条补齐五项。 */
    val topPText: String = "",
    val frequencyPenaltyText: String = "",
    val presencePenaltyText: String = "",
    /** 会话级覆盖（三级继承最内层）。字段为 null = 跟随角色卡。 */
    val sessionOverride: ConfigOverride = ConfigOverride(),
    /** 角色卡级覆盖（中间层）。字段为 null = 跟随全局。 */
    val cardOverride: ConfigOverride = ConfigOverride(),
)

/**
 * 生成 / 显示这一条时间线时用的状态：消息行、正在跑的那一轮、揭示节奏与一次性提示。
 *
 * 为什么单独一组（B5-4，2026-11-29）：这一组是**唯一会被"每个 token"改写的那一块**
 * （`rows` / `inflight` / `collapse` 在流式期间每帧都可能变），和会话列表、配置、导航
 * 的生命周期完全不同；混在一起时最容易被"顺手改一下别的字段"带坏。
 * 只做归属调整：字段名、默认值、语义一律不动。
 *
 * 不在这里的：`status`（状态栏文案）、`scrollToBottomSignal`（滚动信号）、
 * `requestPreview` / `showRequest`（请求预览）—— 它们是界面反馈，不是这一轮生成的状态。
 */
data class GenState(
    /** 已提交的消息行（时间线，旧→新）。生成中的那一轮**不在里面**。 */
    val rows: List<ChatRow> = emptyList(),
    /** 正在生成的那一轮；null = 没在生成。 */
    val inflight: Inflight? = null,
    /** 重新生成的收缩窗口；非 null = 那一行还挂着 `animateContentSize`（见 [Collapse]）。 */
    val collapse: Collapse? = null,
    // ---- 分页（B6）：时间线只装"最近 N 条 + 翻过的页"，下面是这几件事的事实 ----
    /** 还有更早的历史没加载（false = 已经到会话第一条）。 */
    val historyHasMore: Boolean = false,
    /** 有一页历史在路上：挡住重复触发（界面每滚一下都会问一次）。 */
    val historyLoading: Boolean = false,
    /** 上一页没读到。界面据此显示"点一下重试"；再滚一下不会自动重试（防失败循环）。 */
    val historyError: Boolean = false,
    /**
     * 会话**第一条**消息的 id；null = 这个会话还没有消息。
     *
     * 分页之后"窗口的第一条"不再等于会话第一条 —— 开场白判据（箭头贴在哪、翻的是哪一条）
     * 只能认这个字段。
     */
    val firstMessageId: Long? = null,
    /** 整个会话有没有用户消息（不是"窗口里有没有"）：开场白只在还没聊过时出现。 */
    val sessionHasUserMessage: Boolean = false,
    /**
     * 最后一条助手消息的 swipe 备选（对齐原版 `swipes[]`：**当前显示的那条也在里面**）。
     * 只有最后一条能翻 —— 原版 `isMessageSwipeable` 也是这么判的。
     */
    val lastSwipes: List<String> = emptyList(),
    /** 当前显示的是 `lastSwipes` 里的哪一条。 */
    val lastSwipeId: Int = 0,
    /** 流式回复的揭示节奏（码点/秒）。只影响显示，见 `docs/plan-reveal-pacing.md`。 */
    val revealSpeed: RevealSpeed = RevealSpeed.Default,
    val notice: Notice? = null,
)

data class UiState(
    val input: String = "",
    val status: String = "",
    val cards: List<CardRef> = emptyList(),
    /** 卡列表是否读完过一次（同 [sessionsLoaded]：没读完不能显示"还没有卡"）。 */
    val cardsLoaded: Boolean = false,
    val cardId: String? = null,
    val cardName: String = "",
    val sessions: List<ChatSession> = emptyList(),
    /** 会话列表是否**读完过一次**。false 时界面不能显示"还没有会话"（那只是还没读到）。 */
    val sessionsLoaded: Boolean = false,
    /**
     * 启动是否已经"可以看"了：首屏列表与头像都准备好之后才 true。
     *
     * 界面在 false 时整屏盖着背景色（什么都不画），true 时整块淡出 ——
     * 观感是"导航壳和列表一起浮现"，而不是壳先出现、列表再补上。
     */
    val booted: Boolean = false,
    val sessionId: String? = null,
    val requestPreview: String = "",
    val showRequest: Boolean = false,
    val importing: Boolean = false,
    /** 详情页的完整卡信息；打开详情后异步填上（开没开着看 [NavState.detailCardId]）。 */
    val detail: CardDetail? = null,
    /** 当前会话所属卡的样式覆盖；null = 跟随全局。 */
    val cardMessageStyle: MessageStyle? = null,
    /** 当前这张卡里被关掉的内嵌世界书条目（按条目 uid）。 */
    val bookDisabled: Set<Int> = emptySet(),
    /** 当前这张卡里被**强制开启**的内嵌世界书条目（卡里关着的那些，按 uid）。 */
    val bookForced: Set<Int> = emptySet(),
    /** 已导入的全局世界书。 */
    val worldBooks: List<WorldBookRef> = emptyList(),
    // ---- 预设（设置→预设） ----
    /** 导入的预设文件。 */
    val presets: List<PresetRef> = emptyList(),
    /** 当前选中的预设名；null = 内置默认预设。 */
    val activePreset: String? = null,
    /** 当前生效的 prompt_order（拖动与开关改的就是这一份）。 */
    val promptOrder: List<PromptOrderEntry> = emptyList(),
    /** 选中的预设里那些"纯文本提示词"，拼提示词时按 identifier 取。 */
    val presetPrompts: Map<String, String> = PresetDefaults.PROMPTS,
    /**
     * 预设里打了 `forbid_overrides` 的提示词：这些段的正文不许被角色卡顶掉
     * （夹具 `P0-5-forbid-overrides`）。空集 = 都可以被顶掉（原版默认）。
     */
    val presetForbidOverrides: Set<String> = emptySet(),
    /** 选中的预设带来的 top_p / 两个 penalty（温度与 max_tokens 仍走采样页那两个输入框）。 */
    val presetSampling: SamplingPreset? = null,
    /** 选中的预设里的上下文长度（`openai_max_context`）；null = 预设没写，用默认 4095。 */
    val presetMaxContext: Int? = null,
    /** 正则脚本（导入自 ST 的脚本数组）。 */
    val regexScripts: List<RegexScript> = emptyList(),
    /**
     * 内置显示正则里**关掉**的 id（`core/regex` 的 `BuiltinRegex`）。
     *
     * 内置规则是"默认正则"：只影响显示，关掉就等于没这条规则（原文照出）。
     */
    val builtinRegexDisabled: Set<String> = emptySet(),
    val messageStyle: MessageStyle = MessageStyle.Card,
    /** 人设列表（需求批 F）。[effectivePersona] 决定 `{{user}}` 与 `personaDescription` 那一段。 */
    val personas: List<Persona> = emptyList(),
    /** 全局默认人设；null = 没有默认，`{{user}}` 退回 "User"。 */
    val personaDefaultId: String? = null,
    /** 全局气泡字号（sp，聊天页气泡与输入框正文共用）。会话/卡级可在它之上覆盖。 */
    val bubbleFontSize: Float = DefaultBubbleFontSize,
    val themePreset: ThemePreset = ThemePreset.Violet,
    val themeMode: ThemeMode = ThemeMode.Follow,
    /** 二级页转场风格；见 [NavAnimation]。 */
    val navAnimation: NavAnimation = NavAnimation.Slide,
    /** 视觉效果档位；见 [VisualEffects]。 */
    val visualEffects: VisualEffects = VisualEffects.Off,
    /** 全部模型档案（只在"模型"页与发送时用）。 */
    val profiles: List<ModelProfile> = emptyList(),
    /** 当前生效的档案 id；null = 一条都没有（老版本首次启动的瞬间）。 */
    val activeProfileId: String? = null,
    /** 消息行 / 流式 / 揭示 / 提示：见 [GenState]。 */
    val gen: GenState = GenState(),
    /** 连接参数 / 采样 / 三级覆盖：见 [ConfigState]。 */
    val config: ConfigState = ConfigState(),
    /** 编辑中的临时状态（草稿 / 哪个编辑器开着）：见 [EditState]。 */
    val edit: EditState = EditState(),
    /** 导航状态（当前在哪一页 / 哪个浮层开着）：见 [NavState]。 */
    val nav: NavState = NavState(),
    /** 当前这张卡的全部开场白（第一条是 first_mes，其后是备选）。换开场白只读它。 */
    val greetings: List<String> = emptyList(),
    /**
     * 让聊天列表"跳回最底部"的一次性信号（每次 +1）。
     *
     * 撤回会把列表削短：如果用户当时正翻着旧消息，视口停在中段、下面留一片空白。
     * 视图层收到新信号就 `scrollToItem(0)`（反排列表的 0 就是最底部）。
     */
    val scrollToBottomSignal: Long = 0,
) {

    /** 已提交的正文（提示词、导出、开场白判据都读它）。生成中的那一轮不在里面。 */
    val transcript: List<ChatMessage>
        get() = gen.rows.map { ChatMessage(it.role, it.content) }

    /** 有在跑的生成轮次。 */
    val isStreaming: Boolean
        get() = gen.inflight != null

    /** 屏幕上正在长的正文（没有生成时为空串）。 */
    val streamingText: String
        get() = gen.inflight?.text.orEmpty()

    /**
     * 这一轮生成的轮次号；没有在跑时为 null。
     *
     * 收尾时"这条消息/这个状态栏还归不归我"全看它：写完库到提交界面之间，用户可能已经
     * 切了会话或开了新一轮，**旧轮不许碰新轮的界面**（见 `core/generation` 的纪律 3）。
     */
    val activeRoundId: Long?
        get() = gen.inflight?.roundId
    /** 聊天页实际用的样式：卡级覆盖优先，否则全局。 */
    val effectiveMessageStyle: MessageStyle
        get() = cardMessageStyle ?: messageStyle

    /** 生效人设；null = 一个都没选（或选的那个被删了）。 */
    val effectivePersona: Persona?
        get() = effectivePersonaId?.let { id -> personas.firstOrNull { it.id == id } }

    /**
     * 生效作者注：会话 > 卡（正文为空 = 这一层没有，继续往上找）。
     * 原版是按"每 N 条用户消息插一次"插进聊天历史的一段话，不是系统提示里的固定一段。
     */
    val effectiveAuthorNote: AuthorNote?
        get() {
            // 正文由 core 解析（空串归一、逐层继承，规则与测试都在 `core/preset`）；
            // 深度/角色/间隔/位置是**复合**（带默认值 + 角色名映射），留在这一层。
            val text = effective.authorNoteText ?: return null
            val depth = config.sessionOverride.authorNoteDepth
                ?: config.cardOverride.authorNoteDepth
                ?: 4
            val roleName = config.sessionOverride.authorNoteRole ?: config.cardOverride.authorNoteRole
            val role = when (roleName) {
                "User" -> ChatRole.User
                "Assistant" -> ChatRole.Assistant
                else -> ChatRole.System
            }
            val interval = config.sessionOverride.authorNoteInterval
                ?: config.cardOverride.authorNoteInterval
                ?: 1
            val position = config.sessionOverride.authorNotePosition
                ?: config.cardOverride.authorNotePosition
                ?: AuthorNote.IN_CHAT
            return AuthorNote(text = text, depth = depth, role = role, interval = interval, position = position)
        }

    /**
     * `{{user}}` 展开成什么。**只认生效人设的名字**；没人设时保持原来的 "User"
     * （原版未设置用户名时也是这个值，所以夹具里的旧断言不受影响）。
     */
    val effectiveUserName: String
        get() = effectivePersona?.name?.takeIf { it.isNotBlank() } ?: "User"

    // ---- 生效值（三级继承）：规则在 core/preset/EffectiveConfig.kt，这里只取用 ----
    // lazy(NONE)：copy() 会跑构造，两种写法语义都对；lazy 只对"真读过它"的实例算一次。
    // 新实例的 lazy 是全新的，所以不会拿着旧解析结果（UI 单线程，不需要锁）。
    private val effective: EffectiveConfig by lazy(LazyThreadSafetyMode.NONE) {
        resolveEffectiveConfig(
            session = config.sessionOverride,
            card = config.cardOverride,
            sampling = presetSampling,
            globals = GlobalDefaults(
                personaId = personaDefaultId,
                profileId = activeProfileId,
                presetName = activePreset,
                bubbleFontSize = bubbleFontSize,
                builtinDisabled = builtinRegexDisabled,
            ),
            texts = SamplingTexts(
                temperature = config.temperatureText,
                maxTokens = config.maxTokensText,
                topP = config.topPText,
                frequencyPenalty = config.frequencyPenaltyText,
                presencePenalty = config.presencePenaltyText,
            ),
        )
    }

    // 语义（null = 跟随、空集 ≠ null、maxTokens 0/负数 = 不限）都写在 core 的 EffectiveConfig 里，这里不重复。
    val effectivePersonaId: String? get() = effective.personaId
    val effectiveProfileId: String? get() = effective.profileId
    val effectivePresetName: String? get() = effective.presetName
    val effectiveReasoningEffort: String? get() = effective.reasoningEffort
    val effectiveWorldBookNames: Set<String>? get() = effective.worldBookNames
    val effectiveRegexIds: Set<String>? get() = effective.regexIds
    val effectiveBuiltinDisabled: Set<String> get() = effective.builtinDisabled
    val effectiveBubbleFontSize: Float get() = effective.bubbleFontSize
    val effectiveTemperature: Double get() = effective.temperature
    val effectiveMaxTokens: Int? get() = effective.maxTokens
    val effectiveTopP: Double? get() = effective.topP
    val effectiveFrequencyPenalty: Double? get() = effective.frequencyPenalty
    val effectivePresencePenalty: Double? get() = effective.presencePenalty

    /** 生效档案（档案层就是"全局"那一层）。 */
    val effectiveProfile: ModelProfile? get() = profiles.firstOrNull { it.id == effectiveProfileId }

    /** 这一轮真正可用的上下文长度：档案 > 预设 > 4095。 */
    val effectiveContextTokens: Int
        get() = resolveContextTokens(effectiveProfile?.contextLength, presetMaxContext)

    /** 提示词可用的 token：上下文减最大回复。世界书预算与（将来的）历史裁剪都读它。 */
    val effectivePromptBudgetTokens: Int
        get() = promptBudgetTokens(effectiveContextTokens, effectiveMaxTokens)

    val effectiveRegexScripts: List<RegexScript>
        get() {
            val only = effectiveRegexIds ?: return regexScripts
            return regexScripts.filter { it.name in only }
        }

    /**
     * 聊天正文**显示**用的脚本 = 用户脚本（三级过滤后）+ 没关掉的内置规则。
     *
     * 内置放在最后：用户脚本先跑，再做"清包裹标签 → 强调"。内置**不受**
     * 会话/卡级 `regexIds` 过滤（它们不是用户脚本，老会话里存的 id 集合里没有它们）。
     */
    val displayRegexScripts: List<RegexScript>
        get() = effectiveRegexScripts + BuiltinRegex.rules(effectiveBuiltinDisabled)
}
