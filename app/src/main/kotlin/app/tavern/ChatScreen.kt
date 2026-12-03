package app.tavern

import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import app.tavern.core.regex.RegexEngine
import app.tavern.core.regex.RegexPlacement
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tavern.core.model.ChatMessage
import app.tavern.core.model.countCodePointsIncrementally
import app.tavern.core.model.RevealCatchUp
import app.tavern.core.model.RevealPacer
import app.tavern.core.model.takeCodePoints
import app.tavern.core.model.ChatRole
import app.tavern.data.log.AppLog
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * 聊天页（全屏二级页）。
 *
 * 动效只做三件有信息量的事：新消息入场、流式光标、发送↔停止的按钮形变。
 *
 * 串流跟随的规矩（2026-11-24 定，晚上把"冻结"换成了阅读锚点保护）：
 * - **贴底**（场景 A）：文本长高多少就"滑"多少（动画追高度差，而不是每行跳一下）；
 * - **看更早的消息**（场景 B，第一可见项下标 > 0）：气泡在视口外长，视口本来就不动，
 *   什么都不做；
 * - **停在串流气泡自己身上**（场景 C，下标 == 0 且滚出去 > 0）：文本照常长，长高多少就把
 *   滚动偏移加多少，让读到的那一段留在原处。补偿只在真的量到高度变化时做，**手指/惯性期间
 *   一律让位**；不做冻结（用户 2026-11-24 晚明确不要"内容卡住"）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(state: UiState, viewModel: ChatViewModel) {
    val palette = LocalTavernPalette.current
    // 玻璃档要 API 33+（液态玻璃的 AGSL）；低于它只开放轻量，所以这里直接压成 false
    val glassOn = state.visualEffects.effective() == VisualEffects.Glass

    // 模型输出侧的正则脚本：原版只改显示、不改存档，所以在这里做，不碰 transcript。
    val overscroll = rememberRubberOverscroll()
    // 减动效统一入口（系统「移除动画」）：重新生成的收缩在那一档退成瞬切。
    val reduceMotion = rememberReduceMotion()

    // 输入区的实测高度（像素）：列表底部让位跟着它走 —— 聚焦时输入区会向上翻倍
    var inputBarHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    // 抽屉开合期间把**列表底部让位**冻住（用户 2026-11-25："抽屉期间列表还是动"）。
    // 会动的有两个来源，缺一个都还会跳：① 抽屉一开要先收键盘，IME 让位整块消失；
    // ② 输入区可能改高。这两笔都直接进列表的 contentPadding.bottom，而反排列表锚在底部
    // → 背后气泡整片往下掉（真机日志：展开 301px → 198px → 键盘=false）。
    // 冻的是"打开那一刻的最终值"，收起后等键盘落定再解冻（此时实时值已回到同一水平）。
    // 注意：宿主实例只能在骨架**内部**读（下面的 content lambda 里）。页面顶层读 `Local` 拿到的是
    // 没有宿主的默认实例，它的 `spec` 永远是 null —— 这就是"抽屉开了但列表照样动"的坑。
    var frozenListBottom by remember { mutableStateOf<Dp?>(null) }

    // 消息操作（用户 2026-11-25 第 11 条）：不再用长按出抽屉 —— 回复底下常驻一排小按钮，
    // 长按交给文字选择（正文在外面包了 SelectionContainer）。
    val clipboard = LocalClipboardManager.current
    // 系统 TTS 朗读（P2-3）。语音输入已删（2026-11-28）：输入法自带语音转文字，不必自己接识别引擎。
    val tts = rememberTtsSpeaker(LocalContext.current)
    // 删除确认：记的是**行身份**（`uiKey`），不是下标 —— 下标会随增删漂
    var deletingKey by remember { mutableStateOf<String?>(null) }

    // 离场页还在组合树里（转场需要），但输入框光标与"选文字"手柄是**独立弹层**，
    // 不会跟 graphicsLayer 一起位移 —— 页面滑走了它们还钉在屏幕上（用户 2026-11-25 报的）。
    //
    // 处理：离场时收焦点；选区与手柄则靠**内容被销毁**（`SelectionContainer` 随组合一起走）。
    // 不能用"给每个气泡传 selectable=false"的办法 —— 那样列表项会拿到陈旧的 false，
    // 返回后最新一条气泡一直不可选（用户 2026-11-25 报的"要划走最新气泡才能选字"）。
    //
    // `apk-m279`：以前是这里 `epoch++` 把整棵列表重建一次（真机 `页面布局 chat(离场) 29ms`），
    // 而离场页 280ms 后本来就被销毁 —— 白建一遍。现在改成 `PageStack` 在**拍完快照后**
    // 把离场页的内容整棵扔掉：同样销毁 `SelectionContainer`（手柄照样立刻消失），
    // 但不用重建一棵新列表。
    val pageIsCurrent = LocalPageIsCurrent.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(pageIsCurrent) {
        if (!pageIsCurrent) {
            focusManager.clearFocus(force = true)
            AppLog.i("ui", "离场：收掉输入焦点（选区由 PageStack 扔内容时一并销毁）")
        }
    }
    // ── 入场动画只给"真正新出现的行"（2026-11-26 用户第 3 条）────────────────
    //
    // 以前用 `Modifier.animateItem` + 三个抑制开关（justSettled / suppressNewestFade /
    // suppressItemFade）。那些开关一翻，**已经有 key 的老行**也会被重新装上一次 animateItem，
    // 动画器把它当成"新出现"再闪一次 —— 用户看到的"发送时用户气泡和历史一起消失又渐显"就是这个。
    // 现在只认身份，而且判据是**出厂序号**（不是"上一帧的 key 集合"）：
    // `u{seq}` / `p{seq}` 的 seq 全局自增，比"进场时的水位"新就一定是这次会话里新长出来的行；
    // `m{dbId}`（库里读出来的）一律算老行。用集合比会判错 —— LazyColumn 的新条目可能在回底
    // 滚动之后那一帧才真正组合出来，那时集合里已经有它了，动画整个不播（用户 2026-11-26 问的
    // "是参数没生效吗"就是这个）。水位在进场时记一次，所以离场重建也不会让老行重新入场。
    val bornFloor = remember { state.gen.rows.maxOfOrNull { bornSeq(it.uiKey) } ?: -1L }
    // 已经播过入场的行（`uiKey`）。**行会被 LazyColumn 回收**：滚出视口即销毁，滚回来重新组合，
    // `remember` 里的 `Animatable` 于是回到初始值。只按"出厂序号 vs 进页水位"判断的话，
    // 这一行永远算"新行"→ 每次滚回视口都重播一遍入场（用户 2026-11-26 报的
    // "用户消息回到显示范围时下方的按钮又浮现"）。所以播过就登记，之后不再播。
    // 退页再进时整页重建，这份登记随之清空 —— 但那时 `bornFloor` 也重新记过，老行本来就不播。
    val entrancedKeys = remember { mutableSetOf<String>() }
    // 页面级确认框的控制器：本页面在 GlassDetailScaffold **之前**，直接读 CompositionLocal
    // 会拿到没有宿主的实例，确认框静默不弹（2026-11-25 真机清单的根因）。自己建一个传进去。
    val confirm = remember { ConfirmController() }

    // 列表状态提到这里：串流时要判断"是不是贴在底部"（只在底部才跟着抬画面）
    val listState = rememberLazyListState()
    // 玻璃"逐帧闪烁"探针（`apk-m290`）：第一次滑动聊天列表时，用 PixelCopy 连抽 72 帧玻璃区
    // （合成后的窗口画面，不经过相机），算"交替比"。每次进程只跑一次，抓完即收手。
    // ⚠️ `LocalView.current` 是 @Composable 读，必须在组合期拿好再传进协程
    // （第一版写在 LaunchedEffect 里面，CI 直接报 "Composable invocations can only happen ..."）。
    val probeView = LocalView.current
    // ⚠️ 抓帧不能挂在 LaunchedEffect(isScrollInProgress) 里直接跑：那个 effect 在滑动状态一变
    // 就会被取消，抓一半就断。用页面级的 scope 起，抓完为止。
    val probeScope = rememberCoroutineScope()
    LaunchedEffect(listState.isScrollInProgress) {
        if (!listState.isScrollInProgress) {
            probeScope.launch { GlassProbe.onScrollEnd(probeView) }
            // 滚动结束：把磨砂重录的尾巴汇总掉（`apk-m296` 的对照要算账）
            FrostCostWatch.flush("滚动结束")
            return@LaunchedEffect
        }
        probeScope.launch { GlassProbe.onScrollStart(probeView) }
        // 滚动窗口的帧统计（`apk-m296`）：磨砂层改成全分辨率重录之后要付多少帧钱。
        // 和转场那份统计同一套路（`PageStack`）：逐帧 `withFrameNanos`，最长间隔就是掉帧。
        var lastNs = 0L
        var maxGapMs = 0L
        var frames = 0
        val startedAt = SystemClock.elapsedRealtime()
        try {
            while (true) {
                withFrameNanos { now ->
                    if (lastNs != 0L) {
                        val gapMs = (now - lastNs) / 1_000_000
                        if (gapMs > maxGapMs) maxGapMs = gapMs
                    }
                    lastNs = now
                    frames += 1
                }
            }
        } finally {
            // 滚动一整段结束（或被下一段打断）：和转场同口径，"最长帧"才是掉没掉帧
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            if (frames > 0) {
                AppLog.i("scroll", "滚动帧统计 用时=${elapsed}ms 帧=$frames 最长帧=${maxGapMs}ms")
            }
        }
    }


    // 撤回会把列表削短：视口可能停在中段、下面留一片空白。这里收到一次性信号就贴底。
    // 反排列表的 index 0 就是"最新一条"（视觉最底部），所以 scrollToItem(0) 即可。
    val scrollToBottomSignal = state.scrollToBottomSignal
    LaunchedEffect(scrollToBottomSignal) {
        if (scrollToBottomSignal > 0 && state.gen.rows.isNotEmpty()) {
            // 用 animate 而不是瞬间跳：撤掉一大段后，滑回底部能看清"现在剩到哪"
            listState.animateScrollToItem(0)
            AppLog.i("scroll", "回到列表底部 signal=$scrollToBottomSignal")
        }
    }
    val atBottom by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
    }

    // 上滑加载更早的历史（B6）。反排列表里"上方"= 下标大，末项快到头就补一页。
    // `derivedStateOf` 只算条件（读布局、不产生副作用）；真正的加载放在 effect 里，
    // 并且把 `rows.size` / `hasMore` 当 key —— 补完一页、或者失败后再滚一次都能重新触发。
    val nearHistoryTop by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= info.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearHistoryTop, state.gen.rows.size, state.gen.historyHasMore) {
        if (nearHistoryTop && state.gen.historyHasMore && !state.gen.historyLoading) {
            viewModel.loadOlderHistory()
        }
    }

    // 新消息进列表：列表用了稳定 key，插到头部时会**锚住原来那条** —— 新气泡于是停在视口外，
    // 观感就是"掉到输入框下面、不会自动滚到底部"（用户 2026-11-26 报的）。
    // 所以贴底时显式回 index 0；自己发的那条无论如何都回底（发了就该看见），
    // 而读历史时到达的回复不动阅读位置。
    // 新一轮 / 新消息进列表：列表用了稳定 key，插到头部时会**锚住原来那条**，新气泡于是停在
    // 视口外（"掉到输入框下面"）。所以由我们自己回底，并且分档：
    //   - 贴底附近（第一可见项 ≤ 2 且没滚进气泡）→ **瞬时**对齐：距离只有一行，动画反而多一次倒手；
    //   - 正在读更早的消息 → **动画**滑回去（用户按了发送/继续/重新生成，就该看见结果）。
    // 判据用"第一可见项 ≤ 2 && offset == 0"而不是"插入前 atBottom"：插入本身会把 atBottom 翻成
    // false，而这两个数在"插入前"与"插入后"两种时序下结论一致（插入在最前面的只有 1–2 行）。
    // ── 错峰入场（用户 2026-11-26 第 4 条）─────────────────────────────────────
    // 发送时**用户气泡先浮上来，停一小会儿，占位气泡再浮上来**。
    // 关键：两行**都在发送那一帧就进列表**，占位行只是把入场动画延后 [PendingAppearDelayMs]
    // （槽位高度是 0 = 看不见）。不要"晚一点再把占位行插进去" —— 插入会让稳定 key 重新锚定，
    // 那一刻整列会跳一下（用户 2026-11-26："占位出现前整个列表会往下缩一下"）。
    val sentNewUserRow = state.gen.inflight != null && state.gen.rows.lastOrNull()?.role == ChatRole.User

    // key 用**最后一行的身份**而不是 `rows.size`：分页往头部插旧消息也会改 size，
    // 而"够不够得着回底"只该由"尾部有没有新东西"决定 —— 否则用户正翻着历史、回复还在流式，
    // 补一页就会被拽回底部（B6-S2 发现）。
    LaunchedEffect(state.gen.rows.lastOrNull()?.uiKey, state.gen.inflight?.roundId) {
        val mine = state.gen.rows.lastOrNull()?.role == ChatRole.User
        val roundStarted = state.gen.inflight != null
        if (!mine && !roundStarted && !atBottom) return@LaunchedEffect
        val near = listState.firstVisibleItemIndex <= 2 &&
            listState.firstVisibleItemScrollOffset == 0
        // 记一笔：以后"列表滚了几次"能分清是这里滚的，还是布局/桥接自己动的
        AppLog.i("scroll", "回底：新行/新一轮 near=$near mine=$mine round=$roundStarted")
        if (near) listState.scrollToItem(0) else listState.animateScrollToItem(0)
    }

    // 串流气泡永远显示最新文本：冻结已撤掉（用户 2026-11-24 晚：卡住的观感不是我要的）。
    val shownStream = state.streamingText

    // 场景 C 的判据（不能只看 isStreaming）：滚离了底部，但"第一可见项"仍是串流气泡自己。
    // reverseLayout 下这意味着气泡下沿已经沉到视口外，正在读的是它上半截 —— 只有这种情形，
    // 气泡长高才会把读到的那一段顶走。看更早的消息时下标 > 0，气泡在视口外长，视口不动。
    // 用 derivedState 而不是直接读：绘制里也要用这个判据，derivedState 在绘制时总是最新。
    val readingBubble by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset > 0
        }
    }
    val readingStreamBubble = readingBubble && shownStream.isNotEmpty()

    // ── 揭示节奏（reveal pacing，2026-11-27；口径 docs/plan-reveal-pacing.md）──────────────
    //
    // 把「收到文本」与「显示文本」拆开：`inflight.text` / `row.content` 仍是全文（请求、落库、
    // 导出、复制全不受影响），界面只渲染「已揭示的**前缀**」。打印期间**布局即真相** ——
    // 气泡高度就是这段前缀自己排出来的高度，不追高、不桥接、不弹簧：那套「用滞后换平滑」
    // 在攒包输入下必然走走停停（v179 归因错、v180 只缩短了停顿，两次都被用户驳回）。
    //
    // 游标**不进 `UiState`**：它每帧都在动，进去就等于整页重组。只让"打印中那一行"的
    // item 内容 lambda 读它（LazyColumn 的 item 是子组合）；DSL 作用域里不许读。
    val reveal = remember { RevealState() }
    var revealKey by remember { mutableStateOf<String?>(null) }
    var revealRoundId by remember { mutableLongStateOf(-1L) }
    var revealShown by remember { mutableIntStateOf(0) }
    var revealDone by remember { mutableStateOf(false) }
    val latest = rememberUpdatedState(state)

    /** 打印中的正文来源：生成中是 `inflight.text`，收尾后是该行的 `row.content`。 */
    fun revealSource(): String {
        val key = revealKey ?: return ""
        val inf = latest.value.gen.inflight
        if (inf != null && inf.uiKey == key) return inf.text
        return latest.value.gen.rows.firstOrNull { it.uiKey == key }?.content.orEmpty()
    }

    /** 清除游标 = 视觉上立刻补满。正文从来就是全文，这里只是不再截前缀。 */
    fun clearReveal(reason: String) {
        val key = revealKey ?: return
        val left = (reveal.receivedCount - revealShown).coerceAtLeast(0)
        if (left > 0) AppLog.i("chat", "打印补齐 uiKey=$key 原因=$reason 剩余=${left}cp")
        revealKey = null
        revealShown = 0
        revealDone = false
        reveal.reset()
    }

    /**
     * 点气泡 = **快进**，不是"清游标"（用户 2026-11-27 真机：清游标之后，后面再来的文本
     * 走的是桥接老路径 —— "就变成大段更新了"）。
     *
     * 快进只做两件事：把**点下去那一刻已经收到的**在约 [RevealCatchUp.Seconds] 秒内刷完
     * （带动画感，不是瞬移）；追上之后**继续**按档位打新来的字。游标一直在，所以不存在"退回老路径"。
     *
     * ⚠️ 速率与目标都在这一刻**冻结**。第一版是每帧现算"当前欠账 / 时长"，模型还在吐字时
     * 欠账永远清不到 0 → 快进退不出去，观感变成实时打印（真机 v183 报的就是这个）。
     */
    fun catchUpReveal() {
        val key = revealKey ?: return
        val left = (reveal.receivedCount - revealShown).coerceAtLeast(0)
        if (left <= 0) return
        // **冻结**这一刻的欠账与速率。每帧拿"当前欠账"重算是反馈环：模型还在吐字时欠账
        // 永远清不到 0，速率停在"刚好追上供给"的水平 —— 观感就是实时打印（v183 真机）。
        reveal.catchUp = true
        reveal.catchUpTarget = reveal.receivedCount
        reveal.catchUpRate = RevealCatchUp.rateFor(left)
        AppLog.i("chat", "打印快进 uiKey=$key 剩余=${left}cp 速率=${reveal.catchUpRate.toInt()}cp/s")
    }

    /**
     * 建游标。
     *
     * @param initialShown 已经显示了多少码点（**中途回来时**用它接着打，见下面的"续接"）。
     *   默认 0 = 从头打。
     */
    fun startReveal(key: String, roundId: Long, baseline: String?, initialShown: Int = 0, text: String = "") {
        reveal.reset()
        reveal.startedNanos = System.nanoTime()
        reveal.baselineContent = baseline
        revealRoundId = roundId
        revealShown = initialShown
        // 增量数码点的起点也要对上：否则第一帧会把整段前缀当成"新增"（虽然显示量没变，日志会乱）
        reveal.prevText = if (initialShown > 0) text else null
        reveal.prevCount = initialShown
        reveal.receivedCount = initialShown
        revealDone = false
        revealKey = key
    }

    // 开轮：先把上一轮没打完的补满，再记基线、建游标。
    // 基线 = 开轮那一刻**这一行**的正文（新消息还没有行 → null）。收尾判定靠它：
    // 正文跟基线一样 = 这一轮没写进去 = 没东西可打；变过 = 已提交 = 继续按档位打完。
    // 进页那一刻**已经在生成**的那一轮不建游标：用户是中途回来的，屏幕应该直接是全貌
    // （方案 §3.6「退页＝补满」的反面）。只认"这一轮"——用进页时的 roundId 比，
    // 不能用一个"第一次跳过"的布尔：那样进页后**第一条**回复会被误跳过（bug）。
    //
    // 2026-11-27 真机改：中途回来**仍然建游标**，只是从"当前已收到的长度"接着打。
    // 之前是直接不建 —— 屏幕上是全貌（对的），但之后新来的字走桥接老路径，变成实时打印
    // （用户报"退出聊天页重进会变成实时打印"）。现在：已有的不重打，新来的按档位打。
    val revealPreexistingRound = remember { state.gen.inflight?.roundId }
    LaunchedEffect(state.gen.inflight?.uiKey, state.gen.inflight?.roundId) {
        val inf = state.gen.inflight ?: return@LaunchedEffect
        clearReveal("换轮")
        val resuming = inf.roundId == revealPreexistingRound
        if (reduceMotion || state.gen.revealSpeed == RevealSpeed.Off) return@LaunchedEffect
        // 重新生成（targetDbId 非空）：那一行**早就在** rows 里，基线 = 它的旧正文。
        // 新消息没有行 → baseline = null（收尾后行必有内容，走"正文变过"那一支）。
        val baseline = if (inf.targetDbId != null) {
            latest.value.gen.rows.firstOrNull { it.uiKey == inf.uiKey }?.content
        } else {
            null
        }
        // 中途回来：从"已经收到的长度"接着打（不重打已有正文）。
        val resumeAt = if (resuming) inf.text.codePointCount(0, inf.text.length) else 0
        startReveal(inf.uiKey, inf.roundId, baseline, initialShown = resumeAt, text = inf.text)
        if (resuming) {
            AppLog.i(
                "chat",
                "打印续接 uiKey=${inf.uiKey} roundId=${inf.roundId} 已显示=${resumeAt}cp " +
                    "速率=${state.gen.revealSpeed.cps}cp/s",
            )
        } else {
            AppLog.i(
                "chat",
                "打印开始 uiKey=${inf.uiKey} roundId=${inf.roundId} 速率=${state.gen.revealSpeed.cps}cp/s",
            )
        }
    }

    // 推进循环：单个 `withFrameNanos` 循环。速率**每 tick 从最新状态读**，
    // 所以运行中换档天然生效（不重建本 effect —— 重建会重置计时基准，表现是一帧抖动）。
    LaunchedEffect(revealKey) {
        val myKey = revealKey ?: return@LaunchedEffect
        while (true) {
            val now = withFrameNanos { it }
            if (revealKey != myKey) break
            if (reveal.pacer.needsBaseline()) {
                // 第一帧只用来立基准：游标是刚建的，没有任何"已经等太久"这回事
                reveal.pacer.markBaseline(now)
                continue
            }
            val st = latest.value
            // 收缩窗口期：布局正被动画改（r2 §13.1 C3），这段时间**禁止推进**
            if (st.gen.collapse != null) {
                reveal.pacer.idle(now)
                continue
            }
            if (st.gen.revealSpeed == RevealSpeed.Off) {
                clearReveal("切不限速")
                break
            }
            // 点气泡之后走"快进"：速率是**点下去那一刻**算好的固定值（`RevealCatchUp`）。
            // 判结束也只看那一刻的目标 —— 不看"当前欠账"，否则模型一边吐字，欠账永远不为 0，
            // 快进就永远退不出来（v183 真机：刷完之后变成实时打印）。
            if (reveal.catchUp && revealShown >= reveal.catchUpTarget) reveal.catchUp = false
            val baseRate = st.gen.revealSpeed.cps.toFloat()
            val rate = if (reveal.catchUp) maxOf(baseRate, reveal.catchUpRate) else baseRate
            // ① 增量数码点（只数新增后缀；全文重数只发生在"非追加变化"）
            val text = revealSource()
            val count = countCodePointsIncrementally(text, reveal.prevText, reveal.prevCount)
            reveal.prevText = text
            reveal.prevCount = count
            reveal.receivedCount = count
            if (revealShown > count) revealShown = count
            // ② 生成结束的判定：只用**快照事实**（行在不在 + 正文与开轮基线比是否变过），
            //    不拿任何缓存文本当依据（缓存可能滞后，误判会把慢档一下子补满）。
            val inf = st.gen.inflight
            val streaming = inf != null && inf.uiKey == myKey && inf.roundId == revealRoundId
            if (!streaming && !revealDone) {
                val row = st.gen.rows.firstOrNull { it.uiKey == myKey }
                val unchanged = reveal.baselineContent != null &&
                    row?.content == reveal.baselineContent
                if (row == null || unchanged) {
                    clearReveal(if (row == null) "无行" else "正文未变")
                    break
                }
                val settledCount = row.content.codePointCount(0, row.content.length)
                reveal.prevText = row.content
                reveal.prevCount = settledCount
                reveal.receivedCount = settledCount
                if (revealShown > settledCount) revealShown = settledCount
                if (settledCount == 0 || revealShown == 0) {
                    // 一个字都还没打出来就收尾了：没得续打，直接全文（免得留个空气泡）
                    clearReveal(if (settledCount == 0) "空正文" else "尚未开始")
                    break
                }
                revealDone = true
                AppLog.i(
                    "chat",
                    "打印续打 uiKey=$myKey 已收=${settledCount}cp 已显示=${revealShown}cp（生成结束，继续按档位打印）",
                )
                if (revealShown >= settledCount) {
                    logRevealDone(myKey, reveal)
                    clearReveal("已完成")
                    break
                }
            }
            if (revealDone && revealShown >= reveal.receivedCount) {
                logRevealDone(myKey, reveal)
                clearReveal("已完成")
                break
            }
            // ③ 推进（"这一帧该显示到第几个码点"的数学在 core/model 的 RevealPacer 里，有单测）
            val next = reveal.pacer.step(now, rate, revealShown, reveal.receivedCount)
            if (next > revealShown) {
                reveal.windowAdvance(next - revealShown)
                revealShown = next
            }
            // ④ 停滞看门狗：**异常检测**，不是节奏控制。有账、帧在来、却 5 秒没动 = 有 bug。
            //    （pacer 在"暂停恢复"和"真的前进"时都会重置计时，所以这里不用再判 rawDt。）
            if (revealShown < reveal.receivedCount &&
                reveal.pacer.stalledFor(now) > RevealStallNanos
            ) {
                val left = reveal.receivedCount - revealShown
                AppLog.i(
                    "chat",
                    "打印停滞，补齐 uiKey=$myKey 剩余=${left}cp 已等=${reveal.pacer.stalledFor(now) / 1e9}s",
                )
                clearReveal("停滞")
                break
            }
            reveal.windowTick(revealShown < reveal.receivedCount)
            maybeLogPrintWindow(reveal, now, revealShown, rate)
        }
    }

    // 减动效 / 退页 / 切会话 / 停止 / 删行 / 换 swipe：一律立刻补满（见方案 3.6 的打断表）
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            AppLog.i("ui", "减动效：打印直接全文")
            clearReveal("减动效")
        }
    }
    // ⚠️ 这两个 effect 在**进页**时也会首跑一次：那一跑会把刚建好的"续接"游标立刻清掉，
    // 于是重进之后又退回桥接老路径（2026-11-27 真机：重进还是实时打印，日志里有 `打印续接`
    // 却没有后续 `打印帧`）。所以记住上一次的值，首跑不动作，只对"真的变了"反应。
    val lastSessionId = remember { mutableStateOf(state.sessionId) }
    LaunchedEffect(state.sessionId) {
        if (lastSessionId.value == state.sessionId) return@LaunchedEffect
        lastSessionId.value = state.sessionId
        clearReveal("切会话")
    }
    val lastPageIsCurrent = remember { mutableStateOf(pageIsCurrent) }
    LaunchedEffect(pageIsCurrent) {
        if (lastPageIsCurrent.value == pageIsCurrent) return@LaunchedEffect
        lastPageIsCurrent.value = pageIsCurrent
        if (!pageIsCurrent) clearReveal("退页")
    }

    // 串流气泡的高度：量出来以后用**一条动画去追它**，追不上差多少就往下平移多少。
    // 于是每换一行是"滑"上去的，而不是"啪"地跳一行（用户 2026-11-24）。
    // 旧写法是"每次长高就把补偿加上去、再收回"，文字到得快时补偿越积越多 → 画面抽搐。
    // 测量状态按**轮**分开（`remember(roundId)`）：新一轮天然从 0 开始，
    // 就不需要"进流时清零"—— 那个清零会和同一帧的首次测量打架（先测到 48dp、再被清成 0，
    // 于是平滑高度永远追 0，整轮都不跟底）。现在占位气泡与 isStreaming 同帧出现，这条更要紧。
    val roundKey = state.gen.inflight?.roundId
    var streamHeight by remember(roundKey) { mutableIntStateOf(0) }
    val smoothHeight = remember(roundKey) { Animatable(0f) }
    // 流式行**入场动画的进度**（0 = 还没开始长，1 = 已经长满）。见 `followBridgePx` 的第 1 条。
    //
    // 为什么不用"入场是否结束"的布尔：`重新生成` 那种就地改写，行是**早就组合好的**（enter 一开始
    // 就是 1），而"发送"那种是当帧新建的（enter 从 0 长到 1）。布尔写在哪一边都会漏，所以直接
    // 把它摊成水位：流式行每次重组把 `enter.value` 报上来，门控就看这个数。
    // 默认 1f = "没有入场动画"（库里读出来的行、已经播完的行都算完成）。
    var inflightEnterProgress by remember(roundKey) { mutableFloatStateOf(1f) }
    // 流式行**报给布局**的高度（槽位高度），只给诊断日志用；和 `streamHeight`（气泡自然高度）
    // 对照，就能看出桥接补的是不是真实发生的高度差。
    var rowSlotHeight by remember(roundKey) { mutableIntStateOf(0) }
    // **基线没建立之前，`smoothHeight` 的 0 不是"上一个高度"，而是"还没有上一个高度"。**
    // 把 0 当基线，(首次测量 − 0) 就会被算成"这一下长高了这么多"，于是同一帧里冒出两笔假位移：
    // `graphicsLayer` 的 translationY 把整列往下推；"离开贴底"那条又会把它折成一笔真滚动
    //（`dispatchRawDelta`）。用户 2026-11-26 报的「点发送后整个列表先往下滑一下，用户气泡才弹出来」
    // 就是这个：日志里每次发送都留下同一个指纹 ——
    // `回底…round=true` 紧跟 `模式=A idx=0 off=0 气泡高=140 平滑差=140px`（140px = 占位气泡高度，
    // 基线还是 0）。下面那次 `snapTo` 只能算"事后对齐"，它要跨一次重组 + effect 派发才落地，
    // 至少一帧已经把 140px 画出去了 —— 所以这里**同步**判断，不指望 effect 的时序。
    // ── 串流跟随的**唯一判定点**（后面 B 步的落点就是这里）────────────────────
    // 这一个函数回答"现在该把内容往下桥多少"。三个驱动源都只问它，不再各自判断：
    //   1. **入场动画没走完**（`inflightEnterProgress < 1`）→ 0。那段时间布局是**动画**驱动的，不是文本
    //      在长；桥接补的是"文本长高把内容顶上去"的那笔差，入场期这笔记不出来，硬补就会把
    //      内容往下推一段、再随着动画一点点收回 —— 用户 2026-11-26 报的"不满一屏时整屏抽搐"
    //      就出在这里（气泡底板量的是自然高度，槽位报的却是 `e × 自然高度`，两者差一个比例）。
    //   2. **收缩窗口期**（`collapse != null`）→ 0：布局正被动画改（r2 §13.1 C3）。
    //   3. **基线没建立**（`smoothHeight <= 0`）→ 0：0 不是"上一个高度"（v177 的教训）。
    // 返回 Float：`translationY` 要亚像素差；折滚动量那边沿用 `.toInt()`。
    // B 步（把跟随改成"显式驱动布局高度"）只改这里的**出口接到哪**，调用点不用动。
    fun followBridgePx(): Float = when {
        // 打印期：气泡是**布局自己长**出来的（前缀自己排版），没有"追高"这回事 —— 桥接恒 0。
        // 这正是本方案与 v179/v180 的分界：不再"用滞后换平滑"。
        revealKey != null -> 0f
        !state.isStreaming || state.gen.collapse != null -> 0f
        inflightEnterProgress < 1f -> 0f
        smoothHeight.value <= 0f -> 0f
        else -> streamHeight - smoothHeight.value
    }
    LaunchedEffect(streamHeight, state.gen.collapse) {
        // C3：收缩窗口里**不追高度**。这里把平滑高度贴着实测高度走（snap），
        // 窗口一关它就是一个干净起点 —— 下一笔增长照常由"追高度差"那条动画消化。
        if (state.gen.collapse != null) {
            smoothHeight.snapTo(streamHeight.toFloat())
            return@LaunchedEffect
        }
        val target = streamHeight.toFloat()
        // 气泡刚出现的那一次不产生位移：直接对齐（否则会从半空滑下来）
        if (smoothHeight.value == 0f) {
            if (target > 0f) {
                AppLog.i("scroll", "首测：对齐 ${target.toInt()}px（基线未建立，不按增长处理）")
            }
            smoothHeight.snapTo(target)
        } else {
            // **弹簧，不是 tween**：token 比 180ms 密的时候，tween 每次重设目标都把速度清零，
            // 观感是走-停-走-停（抽搐）。见 [Motion.Follow] 的注释。
            smoothHeight.animateTo(target, Motion.Follow)
        }
    }

    // 打印结束（或被打断）那一刻：把模拟高度**直接对齐实测高度**。
    // 理由：打印期 `followBridgePx()` 恒 0，`smoothHeight` 一直在后面追；游标一清，
    // 桥接重新生效，如果它还落后一截，下一帧就会补出一笔假位移 —— 观感是"打完最后一下跳一下"。
    // 这就是 P4 里"落库前 snap"的那一条（现在挂在"打印结束"上，比挂在落库上更准确）。
    LaunchedEffect(revealKey) {
        if (revealKey == null) smoothHeight.snapTo(streamHeight.toFloat())
    }

    // ── 阅读锚点保护（场景 C）──
    //
    // reverseLayout 的滚动位置 = "第一可见项 + 它被滚过去的距离"。气泡长高 delta 时，Compose
    // 只把这条锚点钉在气泡的**下沿**，于是整屏内容被顶上去 delta（旧轮次记过这个"瞬移一行"）。
    // 贴底时用动画追上去就顺眼了；读气泡自己时不能追 —— 抬上去再滑回来就是把读到的那段拽走。
    // 所以这里把**滚动量**补上 delta：内容整体往下让 delta，气泡上沿停回原处。
    //
    // 为什么用 dispatchRawDelta 而不是 requestScrollToItem（v115，真机实测后改）：
    // 1. requestScrollToItem 内部会 `itemAnimator.reset()` —— 所有挂了 `animateItem` 的**旧气泡**
    //    每补一次就重播一次淡入（180ms），长回复里就是"旧气泡一直闪"（v114 报的）；
    // 2. 它还会取消进行中的拖动/惯性（`scroll{}` 抢 mutex），所以只能"手势期间不补" ——
    //    可那段长高照样会把内容顶走，手感就是"拖动时文字一直往上顶、不跟手"（v114 报的）。
    // dispatchRawDelta 走嵌套滚动的低层通道：不动动画器、不抢 mutex、不打断手势，只把这一笔
    // 长高顶回去 —— 手指的位移照常生效，这才是"跟手"。
    //
    // 布局与滚动仍是两趟：差量这一帧先由 translationY 抹平，等补偿落地时两边同时归零
    // （恒等于原位置）—— 所以既不是用绘制位移长期掩盖布局，也不会闪。
    var anchoredHeight by remember(roundKey) { mutableIntStateOf(0) }
    val streamProbe = remember { StreamProbe() }
    val anchorDiag = remember { AnchorDiag() }
    // 贴底那套"追高欠账"（`平滑差`）是**绘制量**，只在贴底时起作用。跨边界时它会凭空丢掉
    // （离开贴底 → 画面向上收一下）或凭空补上（回到贴底 → 向下沉一下），实测 8–151px。
    // 所以边界上做两件事：离开贴底把欠账折成滚动量；回到贴底把平滑高度对齐。
    var wasAtBottom by remember { mutableStateOf(atBottom) }
    LaunchedEffect(streamHeight, readingStreamBubble, state.isStreaming, atBottom, state.gen.collapse) {
        // C3：收缩窗口里不补滚动、不追基线（布局正被动画改）。基线跟到当前高度，
        // 窗口一关从这里接着算。
        if (state.gen.collapse != null) {
            wasAtBottom = atBottom
            anchoredHeight = streamHeight
            return@LaunchedEffect
        }
        val justEnteredBottom = !wasAtBottom && atBottom
        val leftBottom = wasAtBottom && !atBottom
        wasAtBottom = atBottom
        if (justEnteredBottom) {
            // 回到贴底：这笔欠账在场景 C 里已经消化过（内容本来就在正确位置），
            // 直接对齐，否则会先向下沉一下再滑上来。
            val pending = followBridgePx().toInt()
            smoothHeight.snapTo(streamHeight.toFloat())
            anchoredHeight = streamHeight
            if (pending != 0) anchorDiag.edge("回到贴底", pending, 0)
            return@LaunchedEffect
        }
        if (atBottom) {
            // 贴底期间的基线跟着高度走；**不要**动 smoothHeight（那是跟底动画自己管的）
            anchoredHeight = streamHeight
            return@LaunchedEffect
        }
        if (leftBottom) {
            // 离开贴底：把当前欠账折成滚动量，画面上就不会"收一下"。
            // 折不完的部分留给 anchoredHeight 当桥接，下一笔补偿接着消化。
            val pending = followBridgePx().toInt()
            if (pending > 0) {
                val moved = listState.dispatchRawDelta(pending.toFloat()).roundToInt()
                anchoredHeight = streamHeight - pending + moved
                anchorDiag.edge("离开贴底", pending, moved)
            }
        }
        // 不在场景 C，或者这会儿没在长：只把基线推平，绝不补偿
        if (!state.isStreaming || !readingStreamBubble) {
            anchoredHeight = streamHeight
            return@LaunchedEffect
        }
        val drift = streamHeight - anchoredHeight
        if (drift <= 0) {
            anchoredHeight = streamHeight
            return@LaunchedEffect
        }
        // reverseLayout 里正 delta = "往前滚 = 内容往下让"，正好抵掉长高顶上去的量
        val moved = listState.dispatchRawDelta(drift.toFloat()).roundToInt()
        if (moved <= 0) {
            // 滚不动（到边界）：这帧先由桥接顶住，基线不动，下一笔再试
            anchorDiag.blocked(drift, streamProbe.topY)
            return@LaunchedEffect
        }
        anchoredHeight += moved.coerceAtMost(drift)
        anchorDiag.compensated(moved, drift, streamHeight, streamProbe.topY, listState.isScrollInProgress)
    }

    // 滚动模式 A/B/C 的变化各记一条（只记切换，不记每帧；脚本/日志里靠它对齐上下文）
    LaunchedEffect(state.isStreaming, state.sessionId) {
        if (!state.isStreaming) return@LaunchedEffect
        snapshotFlow {
            val index = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset
            ScrollMode(
                mode = when {
                    index == 0 && offset == 0 -> ScrollMode.AT_BOTTOM
                    index == 0 -> ScrollMode.READING_BUBBLE
                    else -> ScrollMode.READING_HISTORY
                },
                index = index,
                offset = offset,
            )
        }
            .distinctUntilChanged { old, new -> old.mode == new.mode }
            .collect { mark ->
                // 平滑差：从贴底切出去时"追高度"的那点欠账。它不是 0 就说明切换那一帧
                // 内容会往上收一点点（贴底跟随的既有行为，这里先量出来，别和补偿混为一谈）。
                val pending = followBridgePx().toInt()
                anchorDiag.mode(mark.mode, mark.index, mark.offset, streamHeight, pending, streamProbe.topY)
            }
    }

    // 上一轮收尾把补偿总量写进日志（高度不再清零：它随 `remember(roundKey)` 换新的一套）
    LaunchedEffect(roundKey) {
        if (roundKey == null) anchorDiag.finish() else anchorDiag.reset()
    }
    // ── 串流帧诊断（100ms 限流，**验完就删**）────────────────────────────────
    // 用来回答"抽搐时到底是谁在动"，八个数各管一层：
    //   槽/自然 —— 布局报出去的高度 vs 气泡自己长到的高度（入场期两者差 `e` 那个比例）
    //   平滑/桥 —— 绘制桥接（贴底跟随）
    //   raw/visual —— 橡皮筋（它有**静默累积**路径，不打日志就等于看不见）
    //   off —— 列表自己的滚动偏移
    // 判据：入场结束后 `槽−自然 ≈ 0`；`桥` 单调收敛到 0、每帧变化 ≤ 一行高；`raw/visual` 恒 0。
    LaunchedEffect(roundKey) {
        if (roundKey == null) return@LaunchedEffect
        var lastAtMs = 0L
        snapshotFlow {
            FrameSample(
                slot = rowSlotHeight,
                natural = streamHeight,
                smooth = smoothHeight.value.roundToInt(),
                bridge = followBridgePx().roundToInt(),
                raw = overscroll.raw.roundToInt(),
                visual = overscroll.visual.roundToInt(),
                offset = listState.firstVisibleItemScrollOffset,
                atBottom = atBottom,
            )
        }.collect { f ->
            val now = System.currentTimeMillis()
            if (now - lastAtMs < 100L) return@collect
            lastAtMs = now
            AppLog.i(
                "scroll",
                "串流帧 槽=${f.slot} 自然=${f.natural} 平滑=${f.smooth} 桥=${f.bridge} " +
                    "raw=${f.raw} visual=${f.visual} off=${f.offset} 贴底=${f.atBottom}",
            )
        }
    }
    // 显示用的脚本 = 生效中的用户脚本 + 没关掉的内置规则（清包裹标签 / 动作强调）。
    // 只走显示：存档、导出、看请求、发给模型的提示词都是原文（用户 2026-11-25 定的方案）。
    // remember 住脚本列表：内置规则每次 getter 都会新建实例，直接当 key 会每帧重算
    val regexScripts = remember(state.builtinRegexDisabled, state.effectiveRegexScripts) {
        state.displayRegexScripts
    }
    val displayText: (String) -> String = remember(regexScripts) {
        { text ->
            if (regexScripts.isEmpty()) text
            else RegexEngine().applyAll(regexScripts, text, RegexPlacement.AiOutput)
        }
    }

    GlassDetailScaffold(
        title = state.cardName.ifBlank { "聊天" },
        subtitle = state.status,
        onBack = viewModel::closeChat,
        glass = glassOn,
        // 页面顶层（动作行、确认框）也要拿到同一个宿主实例
        confirmController = confirm,
        // 聊天页是唯一一个"内容一直在标题下面滚"的页头 —— 只有它上磨砂
        headerMode = DetailHeaderMode.Frosted,
        // 聊天要能滚到玻璃页头下面，所以让位交给列表的 contentPadding；
        // 首条消息离页头底边 16dp（磨砂页头下面多留一点，用户 2026-11-24）
        contentSpacing = Space.l,
        // 输入区画在录制之外：可以采磨砂，消息从胶囊后面滚过去
        bottomOverlay = { backdrop ->
            val scrollScope = rememberCoroutineScope()
            Column(modifier = Modifier.fillMaxWidth()) {
                // 回到底部（用户 2026-11-26 第 3 条）：只在"不在底部"时出现，浮在输入胶囊上方、
                // 右对齐。它**不进 `ChatInputBar` 的测量** —— 列表底部让位读的是输入区实测高度，
                // 按钮若参与那笔测量，出现/消失就会让整屏气泡上下跳一下。
                AnimatedVisibility(
                    visible = !atBottom,
                    enter = fadeIn(tween(Motion.Fast)),
                    exit = fadeOut(tween(Motion.Fast)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = Space.m, bottom = Space.xs),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        JumpToBottomButton(
                            glass = glassOn,
                            backdrop = backdrop,
                            onClick = {
                                scrollScope.launch {
                                    listState.animateScrollToItem(0)
                                    AppLog.i("scroll", "回到底部：点了浮动钮")
                                }
                            },
                        )
                    }
                }
                // 输入区单独量一笔（`apk-m281`）：日志里 `页面布局 chat` 有 80–113ms，而气泡
                // 组合最贵只有 8–9ms —— 那就得先弄清这笔钱是不是在输入框（`BasicTextField` 首建
                // 牵涉 TextFieldState / 选区管理 / IME 挂载，不便宜）。
                val inputWatch = if (ChatCostWatch) {
                    Modifier.layout { measurable, constraints ->
                        val startNs = System.nanoTime()
                        val placeable = measurable.measure(constraints)
                        val ms = (System.nanoTime() - startNs) / 1_000_000
                        if (ms >= ChatCostWatchMs) {
                            AppLog.i("frame", "输入区布局 ${ms}ms")
                        }
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    }
                } else {
                    Modifier
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .then(inputWatch)
                        // 玻璃闪烁探针要一块"玻璃区"的窗口坐标（`apk-m289`）
                        .onGloballyPositioned { coords ->
                            val b = coords.boundsInWindow()
                            GlassProbe.rectInWindow = android.graphics.Rect(
                                b.left.toInt(),
                                b.top.toInt(),
                                b.right.toInt(),
                                b.bottom.toInt(),
                            )
                        },
                ) {
                    ChatInputBar(
                        state = state,
                        viewModel = viewModel,
                        glass = glassOn,
                        backdrop = backdrop,
                        onHeightChanged = { inputBarHeightPx = it },
                        // 停止时**不**清游标：让"已经收到但还没打出来"的那截用快进刷完
                        // （用户 2026-11-27：点停止，剩余消息是突然出现的，没有气泡变形动画）。
                        // 停止之后这一轮就收尾了，游标会在"续打完成"那一刻自己清掉。
                        onBeforeStop = { catchUpReveal() },
                    )
                }
            }
        },
        actions = {
            // 胶囊点开 = 液态玻璃菜单。不用 `DropdownMenu`：那是独立窗口，采不到内容层，
            // 只能画成纯色板；宿主在骨架里（录图层之外），见 CapsuleMenu.kt。
            // 页面只给"菜单项"：那颗胶囊自己就是宿主画的同一个节点，起点不用页面操心。
            val capsuleMenu = LocalCapsuleMenu.current
            // 导出用系统文件选择器（SAF）：不需要存储权限，用户自己挑位置
            val exportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/jsonl"),
            ) { uri ->
                if (uri != null) viewModel.exportChat(uri)
            }
            CapsuleIcon(icon = Icons.Filled.MoreVert, contentDescription = "更多") {
                capsuleMenu.open(
                    items = buildList {
                        // 只写入口名，不带模型名（用户 2026-11-25 第 5 条：太长且每会话都在变）
                        add(CapsuleMenuItem("会话配置") { viewModel.openSessionConfig() })
                        add(CapsuleMenuItem("查看本次请求") { viewModel.toggleRequest() })
                        add(
                            CapsuleMenuItem("导出聊天记录") {
                                // 文件名给个默认值：卡名 + 后缀，用户可以在选择器里改
                                exportLauncher.launch("${state.cardName.ifBlank { "chat" }}.jsonl")
                            },
                        )
                    },
                )
            }
        },
    ) { padding ->
        // 列表底部让位 = IME/导航让位 + 输入区实测高度 + 12dp 投影余量（下面 contentPadding 用）。
        // 抽屉开着时换成冻结值：那是打开那一刻的同一个算式，所以背后气泡一动不动。
        val sheetHost = LocalSheetController.current
        val sheetOpen = sheetHost.spec != null
        val inputBarDp =
            if (inputBarHeightPx > 0) with(density) { inputBarHeightPx.toDp() } else ChatInputAreaHeight
        val liveListBottom = padding.calculateBottomPadding() + inputBarDp + 12.dp
        val listBottom = frozenListBottom ?: liveListBottom
        // 只在"打开时键盘还在"才冻：那种情况下收键盘会让让位整块消失。
        // 键盘本来就没开（输入区是一行）时，打开抽屉什么都没变 —— 冻住反而会把"收起后键盘回来"
        // 那一段变成延迟的硬跳，不如让它跟着键盘自然长。
        // 键盘可见性**不要**读成 composition 依赖：那样整个 content lambda 会在键盘动画期间
        // 每帧重组（连带重建 LazyColumn 的 DSL）。这里组合期只取一次 `WindowInsets` 句柄
        //（取句柄不读值，不会每帧失效），值等到真要判断时再量。
        // 注意 `WindowInsets.ime` 本身是 @Composable 属性，不能在 LaunchedEffect 里读。
        val imeInsets = WindowInsets.ime
        LaunchedEffect(sheetOpen) {
            if (sheetOpen) {
                if (imeInsets.getBottom(density) > 0) {
                    frozenListBottom = liveListBottom
                    AppLog.i("ui", "抽屉打开：冻结列表底部让位 ${liveListBottom.value.toInt()}dp")
                }
            } else if (frozenListBottom != null) {
                // 收起后键盘要回来（约 250ms）：等它落定再解冻，否则解冻那一下就是"键盘回来了"的跳。
                delay(500)
                frozenListBottom = null
                AppLog.i("ui", "抽屉收起：解冻列表底部让位（实时 ${liveListBottom.value.toInt()}dp）")
            }
        }

        // 列表铺满整页（连输入区底下也算）：消息能滚到输入胶囊后面，胶囊才是真玻璃。
        // 顶部/底部让位一律用 contentPadding —— 它不裁内容，滚动时会从玻璃底下过。
        // reverseLayout：列表的"锚点"是底部，新消息天然出现在眼前，
        // 完全不需要滚动跟随——串流时也就不再有"每 60ms 跳一次"造成的整屏抽动。
        //
        // 选文字手柄/工具栏是窗口级弹层，不跟页面滑动 —— 离场时必须让 `SelectionContainer` 随组合销毁。
        // `apk-m279` 起这件事交给 `PageStack`：它拍完快照后把离场页内容整棵扔掉（见那边的注释）。
        // ── 唯一的行数据源（必须在 composable 里算，LazyColumn 的 DSL 不是 composable）──
        // 显示行 = 已提交的行 + （可能）正在生成的那一行。
        // 生成行在这里**合成**，不进 `state.gen.rows`：所以它不会被当成"已保存的消息"，
        // 也不会进提示词/导出。占位/流式/定稿三态用**同一个 uiKey**，
        // 落库那一帧只是数据变化 —— 不删条目、不建条目、不重播淡入、不重排长文本。
        val inflightNow = state.gen.inflight
        val collapse = state.gen.collapse
        val collapseKey = collapse?.uiKey
        // ── 重新生成的平滑收缩（r2 §13.1）────────────────────────────────────
        //
        // 为什么**不用** `Modifier.animateContentSize`（v168 第一版就是它，真机不合格）：
        // 它只把"动画中的尺寸"报给**父级**，子内容仍按自己的自然尺寸画。占位气泡只有 140px，
        // 于是观感是"气泡瞬间变成小气泡、只有历史在滑"，等于没动画。
        //
        // 现在显式驱动高度：气泡套 `Modifier.height(h)`，h 从"收缩前那一帧量到的高度"（H_old）
        // 收到"占位气泡的高度"（H_ph）。旧正文留在气泡里被这个高度裁掉 —— 看到的就是
        // 气泡一点点收下去、文字被吃掉，而不是一帧变小。
        /** 收缩前这一行有多高（最后一条助手消息在**空闲时**量到的）。 */
        var lastBubbleHeight by remember { mutableIntStateOf(0) }
        /**
         * 占位气泡的自然高度：窗口期用一个"只量不占位"的副本量出来。
         *
         * **不随窗口重建**：收尾之后补开的"涨回"窗口要用它当起点，那时窗口刚换过（`null → 新窗口`）。
         */
        var placeholderHeight by remember { mutableIntStateOf(0) }
        /** 占位气泡的自然宽度（收缩时宽度也要一起收，不然只剩"一条帘子"在动）。 */
        var placeholderWidth by remember { mutableIntStateOf(0) }
        /** 收缩前这一行有多宽（同 H_old，都是空闲时在**气泡底板**上量的）。 */
        var lastBubbleWidth by remember { mutableIntStateOf(0) }
        // 起点：开场窗口从"收缩前的高度"开始，补开的涨回窗口从"占位高度"开始。
        // **建 Animatable 的时候就带上**，别从 0 开始 —— 否则窗口打开的第一帧会被夹成 0 高，
        // 看上去是"先闪没、再弹回来"。
        val collapseFrom = if (collapse?.growBack == true && placeholderHeight > 0) {
            placeholderHeight
        } else {
            lastBubbleHeight
        }
        val collapseHeight = remember(collapseKey) { Animatable(collapseFrom.toFloat()) }
        // 收尾了（0 字停止 / 失败）→ 目标换成"涨回原高度"，让旧正文回来也走同一条动画（C4）
        val collapseGrowBack = collapseKey != null && !state.isStreaming
        LaunchedEffect(collapseKey, collapseGrowBack, placeholderHeight) {
            if (collapseKey == null) return@LaunchedEffect
            val target = (if (collapseGrowBack) lastBubbleHeight else placeholderHeight).toFloat()
            if (target <= 0f) return@LaunchedEffect
            if (reduceMotion) collapseHeight.snapTo(target)
            else collapseHeight.animateTo(target, tween(Motion.Collapse, easing = Motion.Standard))
        }
        // 收缩走完、正文换成占位/首字的那一帧，让它**渐显**而不是啪一下出现（用户 2026-11-26 第 2 条）
        val reveal = remember { Animatable(1f) }
        // 首屏气泡统计（`apk-m281` 起）：条数 + 组合合计 + 布局合计。
        // 用来把"进聊天"那 87–154ms 拆开：组合是 16–40ms（已知），剩下的是不是都在每条气泡的
        // **测量**上（`SelectionContainer` + 长正文排版，每个气泡各一套）。
        val bubbleStats = remember {
            // 新的一页：内部两笔也清零
            innerStats[0] = 0L
            innerStats[1] = 0L
            longArrayOf(0L, 0L, 0L, 0L, 0L)
        }
        // ⚠️ `apk-m283` 只靠 900ms 延迟落点，结果一条都没打出来：离场页会被 `PageStack`
        // 扔掉内容（为了杀选字手柄），页面活不到 900ms，协程被取消。现在改成"400ms 或销毁时"。
        val bubbleFlushed = remember { booleanArrayOf(false) }
        val flushBubbles = {
            if (!bubbleFlushed[0] && bubbleStats[0] > 0) {
                bubbleFlushed[0] = true
                AppLog.i(
                    "frame",
                    "首屏气泡 ${bubbleStats[0]} 条，组合合计 ${bubbleStats[1]}ms" +
                        "（正文行 ${bubbleStats[3]}ms，其中选字容器 ${innerStats[0]}ms、" +
                        "markup ${innerStats[1]}ms / 动作行 ${bubbleStats[4]}ms），" +
                        "布局合计 ${bubbleStats[2]}ms",
                )
            }
        }
        LaunchedEffect(Unit) {
            delay(400)
            flushBubbles()
        }
        DisposableEffect(Unit) {
            onDispose { flushBubbles() }
        }
        val wasCollapsing = remember { mutableStateOf(false) }
        LaunchedEffect(collapseKey, state.isStreaming) {
            if (wasCollapsing.value && collapseKey == null && state.isStreaming) {
                // 不从 0 起：从"快看不见"淡到 1，像接着收缩的尾巴
                reveal.snapTo(0.3f)
                reveal.animateTo(1f, tween(Motion.Reveal, easing = Motion.Decelerate))
            }
            wasCollapsing.value = collapseKey != null
        }
        val displayRows: List<ChatRow> = remember(state.gen.rows, inflightNow) {
            // 生成行一直在这里合成，正文可能还是空 —— 占位/流式/定稿三态是同一个 uiKey。
            when {
                inflightNow == null -> state.gen.rows
                // 就地改写（重新生成）：`rows` 原样交出去 —— 那一行本来就是时间线里的一条。
                // 正文由 item 里按收缩窗口决定（窗口开窗前那一帧还得是旧正文）。
                inflightNow.targetDbId != null -> state.gen.rows
                else -> state.gen.rows + ChatRow(
                    uiKey = inflightNow.uiKey,
                    role = ChatRole.Assistant,
                    content = inflightNow.text,
                )
            }
        }

        // 选字要拿焦点才能出手柄/工具栏，而焦点系统会请求 bringIntoView ——
        // 消息节点比视口高得多时，默认算法会把列表挪一小段（用户 2026-11-25 报的"长按一下列表就跳"）。
        // 这里把焦点滚动关掉：这个列表的阅读位置只由三种东西决定 —— 手指滚动、串流跟随、撤回回底。
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoFocusScrollSpec) {
        // 列表单独量一笔（`apk-m285`）：`页面布局 chat` 116ms，而气泡组合+布局只有 29ms ——
        // 剩下 87ms 得先弄清是在**列表**里（`SubcomposeLayout` 那套开销），还是在页面其余部分
        // （骨架 / 页头 / 输入区）。
        val listWatch = if (ChatCostWatch) {
            Modifier.layout { measurable, constraints ->
                val startNs = System.nanoTime()
                val placeable = measurable.measure(constraints)
                val ms = (System.nanoTime() - startNs) / 1_000_000
                if (ms >= ChatCostWatchMs) {
                    AppLog.i("frame", "列表布局 ${ms}ms")
                }
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
        } else {
            Modifier
        }
        Box(Modifier.fillMaxSize().then(listWatch)) {
        LazyColumn(
            reverseLayout = true,
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = Space.m)
                // 位移只落在绘制上，两者都是"追上布局"用的短命差量：
                // - 贴底：布局已经跑到前面去了，差多少就下移多少，再平滑追上去；
                // - 读气泡自己：长高的差量先在这里顶住，等上面那笔滚动补偿落地，两边同时归零。
                //
                // ⚠️ **只有串流期间才允许有这笔位移**：这两个差量都是"布局与滚动还没对齐"的中间态，
                // 串流一结束它们就该归零。留着非零残值等于让内容和命中区长期错位 ——
                // 用户 2026-11-25 报的"最新气泡长按没反应、滑一下才好"就是这一类症状，
                // 所以非串流时一律写死 0（真机日志 tag=sel 里能看到这行的实时值）。
                .graphicsLayer {
                    // C3：收缩窗口里布局正被动画改，桥接再补就是把同一个位移算两遍 —— 一律 0。
                    // 所有"要不要位移"的判断都收在 `followBridgePx()` 里（含入场门控与收缩窗口）。
                    translationY = if (atBottom) {
                        followBridgePx()
                    } else if (readingBubble) {
                        (streamHeight - anchoredHeight).toFloat().coerceAtLeast(0f)
                    } else {
                        0f
                    }
                }
                // 内容不满一屏时**没有滚动距离**：往哪边拖都是越界，拉了会弹、再拉再弹
                // （用户 2026-11-26 报的"一直尝试抬升列表、因为总长度限制又一直复位"）。
                // 所以只在"真有得滚"的时候才让橡皮筋接管。
                .rubberOverscroll(
                    overscroll,
                    scrollable = { listState.canScrollBackward || listState.canScrollForward },
                    // 聊天页内容不满一屏也要有回弹（用户 2026-11-30 要求加回来）；
                    // 短内容模式一次手势只认一个方向，不会回到 2026-11-26 的两头抽搐。
                    allowWhenNotScrollable = true,
                ),
            contentPadding = PaddingValues(
                // 页头 + 状态栏 + 首项那 16dp 都由骨架算进 padding（contentSpacing = Space.l）
                top = padding.calculateTopPadding(),
                // 输入区高度 + 键盘高度：键盘弹出时列表底部让位跟着长，被挡的消息才拖得出来。
                // 注意这里不能只写固定值，否则键盘一开最后几条就永远在键盘下面（用户 2026-11-23 报）。
                // 抽屉开着时这里是**冻结值**（见上面 listBottom）：那段时间让位一变，气泡就跟着动。
                bottom = listBottom,
            ),
            verticalArrangement = Arrangement.spacedBy(Space.s),
        ) {
                if (displayRows.isEmpty() && state.streamingText.isEmpty()) {
                    item(key = "empty") {
                        EmptyHint("还没有消息。发一句开始；点右上「请求」可以看到实际发出去的提示词。")
                    }
                }
                // 开场白翻页（用户 2026-11-25 第 3 条）：只在"还没说过话 + 不止一条"时出现。
                // 判据是**会话级事实**，不是"窗口里有没有"：分页之后窗口只是最近 N 条（B6），
                // 窗口的第一条根本不一定是开场白（可能就是第 300 条）。
                val canSwitchGreeting = state.greetings.size > 1 && !state.gen.sessionHasUserMessage
                // 开场白正文只在"会话第一条已经在窗口里"时才取得到；没翻到那儿就取不到 → 不挂箭头
                val firstLoadedRow = state.gen.rows.firstOrNull()
                    ?.takeIf { state.gen.firstMessageId != null && it.dbId == state.gen.firstMessageId }
                val shownGreeting = greetingIndexOf(
                    state.greetings,
                    firstLoadedRow?.content,
                    state.cardName,
                    state.effectiveUserName,
                )
                // key = 行的**身份**（`uiKey`），不是下标：
                // 下标键在中间删一条之后会把后面每条都换 key → 整列重播淡入（v161 的病根）。
                itemsIndexed(
                    items = displayRows.asReversed(),
                    key = { _, row -> row.uiKey },
                ) { index, row ->
                    val bubbleStartNs = if (ChatCostWatch) System.nanoTime() else 0L
                    if (ChatCostWatch) bubbleStats[0] += 1
                    // 每条气泡的**测量**成本（组合之外那一笔）：`页面布局 chat` 87–154ms 减去
                    // 组合 16–40ms 之后剩下的钱，看是不是落在这里。
                    val itemMeasureWatch = if (ChatCostWatch) {
                        Modifier.layout { measurable, constraints ->
                            val startNs = System.nanoTime()
                            val placeable = measurable.measure(constraints)
                            val ms = (System.nanoTime() - startNs) / 1_000_000
                            bubbleStats[2] += ms
                            if (ms >= ChatCostWatchMs) {
                                AppLog.i(
                                    "frame",
                                    "气泡布局 ${row.uiKey} ${row.content.length}字 ${ms}ms",
                                )
                            }
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        }
                    } else {
                        Modifier
                    }
                    val isInflightRow = inflightNow != null && row.uiKey == inflightNow.uiKey
                    val isLastSettled = row.uiKey == state.gen.rows.lastOrNull()?.uiKey
                    // "会话第一条"按 **dbId** 认：窗口第一条在分页之后可能是中间某条
                    val isSessionFirst = state.gen.firstMessageId != null && row.dbId == state.gen.firstMessageId
                    // 动作入口从"长按出抽屉"改成了气泡底下一排按钮（用户 2026-11-25 第 11 条）：
                    // 长按现在交给文字选择，按钮常驻可见，不用猜哪里能按。
                    val isLast = isLastSettled
                    val isAssistant = row.role == ChatRole.Assistant
                    // 入场：只有"上一帧还不存在的那一行"才排动画（淡入 + 轻微上浮）。
                    // ⚠️ 光靠 `remember(uiKey)` 不够：LazyColumn 会把**滚出视口的行销毁**，
                    // 滚回来时这个 remember 重新初始化；而 `entering` 是按"出厂序号 vs 进页水位"
                    // 算的，对这一行**永远为真** —— 于是每次滚回来都从 0 重播一遍入场。
                    // 用户 2026-11-26 报的"用户消息回到显示范围时，下方的按钮会重新浮现"就是这个
                    //（槽位高度从 0 重新长起来，动作行跟着一起"浮现"）；退页再进就好，是因为
                    // 那时 `bornFloor` 重新记了一遍、老行全部算"非新行"。所以播过就登记，不再重播。
                    val entering = bornSeq(row.uiKey) > bornFloor && row.uiKey !in entrancedKeys
                    val enter = remember(row.uiKey) { Animatable(if (entering) 0f else 1f) }
                    // 发送那一拍要错开：占位行也在这一帧进列表，但**晚一点再长出来**
                    val delayAppear = entering && isInflightRow && sentNewUserRow
                    LaunchedEffect(row.uiKey) {
                        entrancedKeys += row.uiKey
                        if (enter.value < 1f) {
                            if (delayAppear) delay(PendingAppearDelayMs)
                            enter.animateTo(1f, tween(Motion.Entry, easing = Motion.Decelerate))
                        }
                    }
                    // 把入场进度报给页级（`followBridgePx` 的门控用）。`enter.value` 本来就在
                    // 上面读过了（`itemAnim` 的判断），动画期间这行每帧重组，所以这里不额外增加负担。
                    if (isInflightRow) SideEffect { inflightEnterProgress = enter.value }
                    // 入场：**槽位高度**从 0 长到自然高度 —— 这才是"浮上来"。
                    // 只做透明度+位移是不够的：新行占的那一段高度是**立刻**加上去的，反排列表里
                    // 上面的内容会"瞬移"一下（用户 2026-11-26："气泡是淡入的，但列表长度突然增加，
                    // 整体往上瞬移两下"）。高度跟着一起长，上面那些行就是滑上去的。
                    // 动画期间才挂 graphicsLayer（19k px 的气泡常年挂本地图层就是 INV-02 的老坑）。
                    val itemAnim = if (enter.value < 1f) {
                        Modifier
                            .graphicsLayer { alpha = enter.value }
                            .revealFromBottom(enter.value)
                    } else {
                        Modifier
                    }
                    val isGreetingSlot = canSwitchGreeting && isSessionFirst
                    // 「这条是不是开场白」和「能不能翻页」是两件事（用户 2026-11-25：
                    // 单开场白的会话里开场白气泡底下还挂着动作行，多开场白时才没有 —— 前后不一致）。
                    // 判据只看"这条是不是那张卡的开场白"：**会话第一条** + 还没人说过话 + 内容对得上。
                    val isGreetingMessage = isSessionFirst &&
                        shownGreeting >= 0 &&
                        !state.gen.sessionHasUserMessage
                    // 最后一条助手消息有多个 swipe 时，气泡下面挂一条 ‹ 2/3 ›（和开场白那条同款）
                    val showSwipeBar = !state.isStreaming && !isGreetingMessage &&
                        isLast && isAssistant && state.gen.lastSwipes.size > 1
                    // 这一行显示的正文。收缩窗口里**显示旧正文**（它会被高度裁掉，观感才是"收下去"）；
                    // 就地改写时正文来自 `inflight`；其余行照旧。
                    val collapseOpen = collapseKey == row.uiKey
                    // 这一行是不是"正在打印"。游标按 `uiKey` 认 —— 那个 key 跨落库不变，
                    // 所以"流式中 → 已落库"是同一行、同一个游标（不需要按 rows.last 推断）。
                    val isPrintingRow = revealKey != null && row.uiKey == revealKey
                    val fullContent = when {
                        collapseOpen -> row.content
                        !isInflightRow -> row.content
                        else -> inflightNow?.text.orEmpty()
                    }
                    // 打印期只画**前缀**；其余情况（不限速 / 减动效 / 已打完）画全文。
                    val shownContent =
                        if (isPrintingRow && !collapseOpen) takeCodePoints(fullContent, revealShown)
                        else fullContent
                    // 还没吐字 → 占位气泡（`生成中` / `重新生成中` + 呼吸点）；
                    // 吐了字就退回正文 + 光标。两者都在**同一行、同一个 item** 里换内容。
                    val pendingKind = when {
                        !isInflightRow || shownContent.isNotEmpty() -> null
                        inflightNow?.targetDbId != null -> PendingKind.Regenerating
                        else -> PendingKind.Generating
                    }
                    // 收缩进度：1 = 还停在"收缩前的高度"，0 = 已经收到"占位高度"。
                    // 气泡高度、正文透明度、"动作行+版本条"那块的预占高度**全由它驱动** ——
                    // 一个驱动源三个量一起变，开头和收尾才不会各跳一下（真机两次都是这个跳）。
                    val clamped = collapseOpen && lastBubbleHeight > 0
                    val collapseSpan = (lastBubbleHeight - placeholderHeight).toFloat()
                    val collapseProgress = if (!clamped || collapseSpan <= 0f) {
                        1f
                    } else {
                        ((collapseHeight.value - placeholderHeight) / collapseSpan).coerceIn(0f, 1f)
                    }
                    // 这一行空闲时下面占多少：动作行 34dp；有版本条再加 40dp。
                    // 预占要**从"现在的样子"过渡到"预留量"**，不能一上来就按预留量占 ——
                    // 否则点下去的那一帧整列会往上抬 40dp（用户 2026-11-26 报的"抬高一行字"）。
                    val settledChrome =
                        if (state.gen.lastSwipes.size > 1) ActionRowHeight + SwipeBarBlockHeight else ActionRowHeight
                    val reserveChrome = ActionRowHeight + SwipeBarBlockHeight
                    // 打印没打完（已落库、游标还在）时，"画不画"和"占不占"要分开：
                    // - 不画：字还在一个一个出来，底下就冒出一排按钮、右下角还挂着 ‹ 2/3 ›，
                    //   会让人以为打完了（用户 2026-11-27 真机报的就是这条）；
                    // - 照占：打完那一刻真身登场，高度一模一样，整列不跳（方案验收项 8）。
                    val chromeDeferred = isPrintingRow && !collapseOpen
                    val chromeHeight = when {
                        clamped -> settledChrome + (reserveChrome - settledChrome) * (1f - collapseProgress)
                        // 窗口开着但还没量到起点高度（极端情况）：按预留量占着，别忽隐忽现
                        collapseOpen -> reserveChrome
                        isInflightRow ->
                            if (inflightNow?.targetDbId != null) reserveChrome else ActionRowHeight
                        chromeDeferred -> settledChrome
                        else -> 0.dp
                    }
                    // 窗口期（收缩或涨回）都只画"预占"，不画动作行/版本条：
                    // 涨回时如果两者同时存在，settle 那一帧会多出 34dp。
                    val chromeHidden = isInflightRow || collapseOpen
                    // 夹的是"报给父级的尺寸"，**宽高一起收**（只收高度时观感是一条帘子在落，
                    // 宽度最后还得在换成占位时啪一下变窄 —— 用户 2026-11-26 第 1 条）。
                    // `Text` 被高度约束后**仍会把整段字画出来**（布局裁了、绘制不裁），
                    // 所以外面必须自己裁绘制；用 `clipRect` 手裁、不用 `clipToBounds()`
                    // —— 后者是 graphicsLayer，19k px 高的气泡会给它开巨大的本地图层（INV-02）。
                    val widthOk = clamped && lastBubbleWidth > 0 && placeholderWidth > 0
                    val clampedWidth = if (widthOk) {
                        (placeholderWidth + (lastBubbleWidth - placeholderWidth) * collapseProgress).roundToInt()
                    } else {
                        lastBubbleWidth
                    }
                    val panelClamp = if (clamped) {
                        Modifier
                            .clipToOwnSize()
                            .clampReportedSize(clampedWidth, collapseHeight.value.roundToInt())
                    } else {
                        Modifier
                    }
                    // 正文透明度：收缩/涨回跟着进度淡；窗口刚关那一下用 reveal 渐显（第 2 条）
                    val contentAlpha = when {
                        clamped -> collapseProgress
                        isInflightRow -> reveal.value
                        else -> 1f
                    }
                    // 空闲时量"最后一条助手消息"的高度 = 下一次收缩的起点 H_old。
                    // **收缩窗口期必须排除**：那会儿高度是被夹住的（140px 起），
                    // 量进去就把起点写坏了 —— 涨回来会停在 140，下一次收缩也从小数开始。
                    // 打印中的行**不许**当收缩起点量：那会儿高度只是"前缀排出来"的一半，
                    // 量进 `lastBubbleHeight` 会让下一次重新生成从半截高度开始缩（方案 §3.8 第 2 条）。
                    val measureIdle = !isInflightRow && !collapseOpen && !isPrintingRow &&
                        row.uiKey == state.gen.rows.lastOrNull()?.uiKey &&
                        row.role == ChatRole.Assistant
                    // 探针挂在**气泡底板**上（量的是气泡自身，不是整行 86% 的槽位），
                    // 并且必须放在夹尺寸 modifier 的**外侧**：量到的才是"屏幕上真实多高"。
                    // 放内侧会一直报自然高度（收缩期间始终是旧高度），桥接于是在窗口关掉那一帧
                    // 以为气泡"矮了 1330px"，把整列往上拉一下再弹回来 —— 真机上就是"列表又滚了一次"。
                    val panelProbe = when {
                        isInflightRow -> Modifier
                            .onSizeChanged { streamHeight = it.height }
                            .onGloballyPositioned {
                                streamProbe.topY = it.positionInWindow().y.toInt()
                            }
                        measureIdle -> Modifier.onSizeChanged {
                            lastBubbleWidth = it.width
                            lastBubbleHeight = it.height
                        }
                        else -> Modifier
                    }
                    // 槽位探针必须在 itemAnim **外侧**：这样量到的是"报给父级的高度"
                    //（入场期是 `e × 自然高度`），内侧量到的永远是自然高度。
                    val slotProbe: Modifier = if (isInflightRow) {
                        Modifier.onSizeChanged { rowSlotHeight = it.height }
                    } else {
                        Modifier
                    }
                    // 点一下正在打印的气泡 = **快进到"已收到的位置"**（方案 §3.6 的逃生口，
                    // 2026-11-27 真机后改成快进，见 `catchUpReveal`）。只在打印期挂，
                    // 打印结束后这里没有点击语义（长按选字照旧，点击落不到它）。
                    val flushTap = if (isPrintingRow) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { catchUpReveal() }
                    } else {
                        Modifier
                    }
                    Column(
                        modifier = slotProbe
                            .then(itemMeasureWatch)
                            .then(itemAnim)
                            .then(flushTap)
                            .fillMaxWidth(),
                    ) {
                        val rowStartNs = if (ChatCostWatch) System.nanoTime() else 0L
                        MessageRow(
                            message = ChatMessage(row.role, shownContent),
                            style = state.effectiveMessageStyle,
                            // 收缩窗口里连光标也不给：那一帧显示的是旧正文，光标一出现会挤动它
                            showCursor = isInflightRow && pendingKind == null && !collapseOpen,
                            pending = pendingKind,
                            displayText = displayText,
                            fontSizeSp = state.effectiveBubbleFontSize,
                            // 收缩/涨回时正文渐隐、渐显（跟高度同一个驱动源）
                            contentAlpha = contentAlpha,
                            panelModifier = panelProbe.then(panelClamp),
                        )
                        if (ChatCostWatch) bubbleStats[3] += (System.nanoTime() - rowStartNs) / 1_000_000
                        // 收缩期还要知道占位气泡有多大（H_ph / W_ph）：渲染一份只量不占位的副本
                        //（那一刻气泡里显示的是旧正文，占位不能真的出现）
                        if (collapseOpen && !collapseGrowBack && (placeholderHeight == 0 || placeholderWidth == 0)) {
                            MeasureOnly {
                                MessageRow(
                                    message = ChatMessage(ChatRole.Assistant, ""),
                                    style = state.effectiveMessageStyle,
                                    pending = PendingKind.Regenerating,
                                    displayText = displayText,
                                    fontSizeSp = state.effectiveBubbleFontSize,
                                    panelModifier = Modifier.onSizeChanged {
                                        placeholderWidth = it.width
                                        placeholderHeight = it.height
                                    },
                                )
                            }
                        }
                        // 生成中/收缩期：先把落库后会多出来的高度占住
                        //（动作行 +34dp；重新生成还会多出「版本条」+40dp），
                        // 否则定稿那一帧整条列表会往上跳一截（用户 2026-11-26）。
                        if (chromeHidden || chromeDeferred) {
                            Spacer(Modifier.height(chromeHeight))
                        }
                        if (!chromeHidden && !chromeDeferred && showSwipeBar) {
                            Spacer(Modifier.height(Space.xs))
                            GreetingSwitchBar(
                                current = state.gen.lastSwipeId.coerceIn(
                                    0,
                                    (state.gen.lastSwipes.size - 1).coerceAtLeast(0),
                                ),
                                total = state.gen.lastSwipes.size,
                                onSelect = { index ->
                                    clearReveal("换 swipe")
                                    viewModel.selectSwipe(index)
                                },
                                modifier = Modifier.align(Alignment.End),
                            )
                        }
                        // 开场白翻页：贴在气泡**下沿右侧**（用户 2026-11-25 第 8 条）。
                        // 原来贴在上沿：反排列表的锚点是底部，换一条时气泡往上长，
                        // 上沿那条控件就跟着跳 —— 挪到底部它就不动了。
                        if (isGreetingSlot) {
                            Spacer(Modifier.height(Space.xs))
                            GreetingSwitchBar(
                                current = if (shownGreeting >= 0) shownGreeting else 0,
                                total = state.greetings.size,
                                onSelect = viewModel::selectGreeting,
                                modifier = Modifier.align(Alignment.End),
                            )
                        }
                        // 开场白不是"一条回复"，底下不挂动作（用户 2026-11-25 第 7 条）；
                        // 判据用 isGreetingMessage，和"有几条开场白"无关。
                        if (!chromeHidden && !chromeDeferred && !isGreetingMessage) {
                            val actionsStartNs = if (ChatCostWatch) System.nanoTime() else 0L
                            MessageActionRow(
                                isUser = !isAssistant,
                                canRegenerate = isAssistant && isLast,
                                canContinue = isAssistant && isLast,
                                onRewind = { viewModel.rewindToMessage(row.uiKey) },
                                onCopy = { clipboard.setText(AnnotatedString(row.content)) },
                                onRegenerate = viewModel::regenerateLast,
                                onContinue = viewModel::continueLast,
                                onDelete = { deletingKey = row.uiKey },
                                onSpeak = { tts.speak(row.uiKey, displayText(row.content)) },
                                speaking = tts.speakingKey == row.uiKey,
                                modifier = Modifier.align(
                                    if (isAssistant) Alignment.Start else Alignment.End,
                                ),
                            )
                            if (ChatCostWatch) {
                                bubbleStats[4] += (System.nanoTime() - actionsStartNs) / 1_000_000
                            }
                        }
                    }
                    // 气泡组合耗时打点（`apk-m280`，只写日志）：进聊天那 98–139ms 的测量到底花在
                    // 几条气泡上、跟正文字数是不是线性 —— 看不到这个就只能靠猜。
                    if (ChatCostWatch) {
                        val bubbleMs = (System.nanoTime() - bubbleStartNs) / 1_000_000
                        bubbleStats[1] += bubbleMs
                        if (bubbleMs >= ChatCostWatchMs) {
                            AppLog.i(
                                "frame",
                                "气泡组合 ${row.uiKey} ${row.content.length}字 ${bubbleMs}ms",
                            )
                        }
                    }
                }
                // 更早的历史：加载中 / 上一页失败。都占一个 item 放在**最末**（反排列表里就是视觉
                // 最上方），追加在已加载消息之后，既有项的下标与 key 都不变（见 plan-message-paging §8.2）。
                // 失败态**不自动重试**（滚动条件没变，再滚也不会触发）—— 点这一行才重试，避免失败循环。
                if (state.gen.historyLoading || state.gen.historyError) {
                    item(key = "history-edge") {
                        val failed = state.gen.historyError && !state.gen.historyLoading
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Space.m)
                                .then(
                                    if (failed) Modifier.clickable { viewModel.loadOlderHistory() }
                                    else Modifier,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (failed) "读取失败，点一下重试" else "读取中…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
        }
        }
        }
    }

    // 删除这条：走统一的玻璃确认框（和删会话/删卡同一个材质与措辞规则）
    deletingKey?.let { key ->
        ConfirmDeleteDialog(
            controller = confirm,
            title = "删除这条消息？",
            message = "只删这一条，不能撤销。",
            onConfirm = {
                deletingKey = null
                if (key == revealKey) clearReveal("删行")
                viewModel.deleteMessageAt(key)
            },
            onDismiss = { deletingKey = null },
        )
    }

    // 请求面板：全屏弹层，可选中复制。以前内嵌在消息上方，白占一块地方。
    if (state.showRequest) {
        RequestDialog(state = state, onClose = viewModel::toggleRequest)
    }
}

/**
 * 输入区**收起态**的高度：列表底部让位的首帧初值。
 *
 * 真机实测 48dp（168px@3.5）。初值给 80dp 的话首帧会多让 32dp，`onSizeChanged` 量到真实值
 * 再缩回来 —— 反排列表锚在底部，那一缩就是同帧一次整列表重排（m266 把它省掉）。
 * 展开态（聚焦 / 有字）是 `animateDpAsState` 从收起态长上去的，首帧本来就是收起态，所以这个初值不会撞上展开高度。
 */
private val ChatInputAreaHeight: Dp = 48.dp

/** 输入区里圆钮的直径：发送与模型两个钮同尺寸、同材质，才是"对称"。 */
private val ChatBarButtonSize: Dp = 40.dp

/** 气泡底下动作行的高度（32dp 图标 + 顶部 2dp）。串流气泡要预留它，落库那一帧高度才不变。 */
private val ActionRowHeight: Dp = 34.dp

/** 版本条整块高度（上方 4dp 间距 + 条本身 36dp）。重新生成的串流气泡要连它一起预留。 */
private val SwipeBarBlockHeight: Dp = 40.dp

/**
 * 发送后隔多久才让"生成中"气泡浮上来（用户 2026-11-26 第 4 条）。
 *
 * = [Motion.Entry]（用户气泡的入场动画）+ 约 100ms 的停顿：先看清自己那条浮上来，再出占位。
 * 太短会两拍并成一拍，太长会觉得"发了没反应"。
 */
private const val PendingAppearDelayMs = 480L

/**
 * 聊天输入区：一个玻璃输入胶囊，发送钮**装在胶囊里**（用户 2026-11-25 第 5 条）。
 *
 * 结构（同一天第 6–8 条定的）：
 * - **收起 = 单行**：文字 + 右侧发送钮，同一个胶囊；发送钮不再独立挂在胶囊外面；
 * - **聚焦 = 向上加一行**：上行只放输入，下行左模型、右发送 —— 相当于高度翻倍，
 *   真正写字的那一行永远在最上面，不会被下面的按钮压住；
 * - 文字超过一行继续长高（最多 5 行），发送后收起。
 *
 * 为什么不把模型钮也放在收起态：收起态只有一行，两个钮挤在右边会把手写区压窄；
 * 而且用户明确要的是"展开后左下角出现模型按钮，与发送按钮对称"。
 */
@Composable
private fun ChatInputBar(
    state: UiState,
    viewModel: ChatViewModel,
    glass: Boolean,
    backdrop: GlassBackdrop,
    onHeightChanged: (Int) -> Unit,
    /** 点「停止」之前要做的收尾（聊天页用它把揭示游标清掉 = 立刻补满）。 */
    onBeforeStop: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // 键盘收起后输入框会缩回一行（但焦点还在），再点它要能**主动把键盘叫回来**
    val keyboard = LocalSoftwareKeyboardController.current
    val sheet = LocalSheetController.current
    var focused by remember { mutableStateOf(false) }
    // 抽屉开着的那段时间输入区要**保持展开**：它一缩，列表底部让位（读实测高度）就跟着缩，
    // 背后的气泡会上下动（用户 2026-11-25 第 11 条）。焦点真的回来了才解除冻结。
    var keepExpanded by remember { mutableStateOf(false) }
    // 键盘是否真的在：只靠 focus 不行 —— 按返回键收起键盘后输入框仍然有焦点，
    // 于是它会一直停在两行的高度（用户 2026-11-25 第 9 条）。
    // 规则：有焦点 且（键盘在 或 已经有字）才展开；键盘收起且没字就回到一行（带动画）。
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val imeBottomPx = ime.getBottom(density)
    val imeVisible = imeBottomPx > 0
    // 键盘**开始**收起就跟着缩，不等它完全落下（用户 2026-11-26 第 5 条）：
    // 以前只认 `imeVisible == false`，而它在 IME 的 250ms 退场动画跑完才变假 ——
    // 观感就是"键盘先滑下去，滑完了输入框才慢半拍缩回一行"。
    var imeHiding by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // **只看"掉到峰值的一半以下"**，不看"比上一帧小"。
        // 2026-11-27 真机：英文切中文时输入法的候选栏让键盘高度变一点，微小的下降被判成"开始收键盘"，
        // 于是输入区缩回一行（左下模型钮跟着淡出）—— 用户看到的是"切个输入法输入框就收了"。
        // 真的收键盘会一路掉到 0；切输入法/切语言只是高度换一档。
        var peak = imeBottomPx
        snapshotFlow { ime.getBottom(density) }.collect { now ->
            if (now > peak) peak = now
            val hiding = peak > 0 && now < peak * 0.55f
            if (hiding != imeHiding) {
                imeHiding = hiding
                AppLog.i("ui", "键盘${if (hiding) "开始收起" else "回来了"} 高=${now}px 峰值=${peak}px")
            }
        }
    }
    val expanded = keepExpanded ||
        (focused && (imeVisible || state.input.isNotEmpty()) && !imeHiding)
    LaunchedEffect(focused, imeVisible) {
        // 什么时候解冻：**只有"解冻后高度不会变"时**才解。
        // - 焦点回来了但键盘还没弹出来（键盘是异步的）：继续冻着，否则会先缩一行再撑开，列表跟着跳；
        // - 键盘真的在了 / 已经有字：解冻也还是展开态（expanded 不变）；
        // - 焦点丢了（用户点去别处）：正常收起。
        if (!focused || imeVisible || state.input.isNotEmpty()) keepExpanded = false
    }
    // 真机上"键盘收了但输入框没缩"这类问题只能靠日志判断：展开条件三个量都记上
    LaunchedEffect(expanded, imeVisible) {
        AppLog.i("ui", "输入区展开=$expanded 键盘=$imeVisible 字数=${state.input.length}")
    }
    // 展开/收起现在是逐帧动画：高度日志按"变了这么多才记一行"节流，
    // 否则一次展开刷十几行，把真正有用的日志挤掉。
    var lastLoggedHeight by remember { mutableIntStateOf(0) }
    // 生效档案：会话指定 → 卡指定 → 全局默认（三级继承的解析在 UiState 里）
    val currentProfile = state.profiles.firstOrNull { it.id == state.effectiveProfileId }

    val openModelSheet = {
        // 抽屉从屏幕底部上来，键盘会把它盖掉一半：先收键盘。
        // 输入区高度冻在**当前状态**（不要强制展开：从收起态打开时凭空长高会盖住列表）。
        keepExpanded = expanded
        focusManager.clearFocus()
        showModelSheet(
            sheet = sheet,
            viewModel = viewModel,
            onDismiss = {
                // 收回后把输入栏叫回来：恢复成弹出态并呼出键盘（用户 2026-11-25 第 3 条）。
                // 先 requestFocus 再 show()：焦点到位后键盘才会真的弹出来。
                focusRequester.requestFocus()
                keyboard?.show()
            },
        )
    }

    // 对照（`apk-m297`）：**关掉折射**，模糊/玻璃面/高光全照旧 —— 判"下方内容滑过时的轻微闪烁"
    // 是不是折射位移采样造成的。m296 已经把"1/N 栅格化"排除掉，这一版只动这一个参数。
    // `remember` 是必须的：`GlassSurface` 的着色器缓存按实例同一性判材质，重组时新建 data class
    // 会让 uniform 每帧重写。
    val capsuleSpec = remember { LiquidGlassSpec.Default.copy(refraction = 0f) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.m, vertical = Space.s)
            // 列表底部让位跟着**实测高度**走：聚焦翻倍后若还用常量 80dp，最后一条会被盖住。
            // 高度也记一行：真机上"最后一条被盖住/列表跳"这类问题，第一件事就是看这个数
            .onSizeChanged {
                onHeightChanged(it.height)
                if (kotlin.math.abs(it.height - lastLoggedHeight) >= 40) {
                    lastLoggedHeight = it.height
                    AppLog.i("ui", "输入区高度=${it.height}px")
                }
            },
        verticalAlignment = Alignment.Bottom,
    ) {
        GlassSurface(
            backdrop = backdrop,
            glass = glass,
            shape = RoundedCornerShape(Radius.pill),
            // 输入区压在消息正文上，投影用半强度（用户 2026-11-24：阴影存在感有点强）
            shadowScale = 0.5f,
            // `apk-m297` 对照：折射=0（见上面 capsuleSpec）
            liquid = capsuleSpec,
            // `apk-m298` 对照：模糊=0 —— 玻璃退化成"一块清晰窗口"，只剩图层重放与着色器采样
            blurRadius = 0.dp,
            modifier = Modifier.weight(1f),
        ) {
            // 布局说明（2026-11-25 第四轮）：膨胀出来的**那一行只负责高度**，
            // 按钮全部是浮层。之前把发送钮放在会逐帧变矮的行里 —— expand/shrink 会裁剪内容，
            // 变形过程中它就被切掉一块（用户报的"变形时对发送按钮有遮挡"）。
            // 现在发送钮钉在胶囊右下：胶囊向上长、下沿不动，所以它在屏幕上几乎不动，也不会被裁。
            Box(Modifier.fillMaxWidth()) {
                val extraHeight by animateDpAsState(
                    targetValue = if (expanded) 46.dp else 0.dp,
                    animationSpec = if (expanded) {
                        tween(Motion.InputExpand, easing = Motion.Decelerate)
                    } else {
                        tween(Motion.InputCollapse, easing = Motion.Standard)
                    },
                    label = "input-extra-height",
                )
                // 收起时文字右边给发送钮让位；展开后文字独占上行
                val sendReserve by animateDpAsState(
                    targetValue = if (expanded) Space.s else 46.dp,
                    animationSpec = tween(Motion.InputExpand, easing = Motion.Decelerate),
                    label = "input-send-reserve",
                )
                // 模型钮：展开后从 0 淡入 + 轻微放大；它也在动画行之外，不会被裁
                val modelAlpha by animateFloatAsState(
                    targetValue = if (expanded) 1f else 0f,
                    animationSpec = tween(
                        durationMillis = Motion.Fast + 60,
                        delayMillis = if (expanded) Motion.InputExpand - 180 else 0,
                    ),
                    label = "input-model-alpha",
                )
                val modelScale by animateFloatAsState(
                    targetValue = if (expanded) 1f else 0.86f,
                    animationSpec = tween(Motion.InputCollapse, easing = Motion.Decelerate),
                    label = "input-model-scale",
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        // 兜底高度：发送钮要 40 + 6 的贴边留白，不能比它矮
                        .heightIn(min = 48.dp)
                        // 点胶囊空白处也是"点输入框"（不然只有文字那一小条能点）
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            focusRequester.requestFocus()
                            // 焦点还在、但键盘是被用户收起来的：requestFocus 不会重新弹键盘
                            keyboard?.show()
                        },
                ) {
                    BasicTextField(
                        value = state.input,
                        onValueChange = viewModel::onInputChange,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            // 输入框跟气泡同一个生效字号（三级：会话 > 卡 > 全局），别再各写一套
                            fontSize = state.effectiveBubbleFontSize.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        // 最多 5 行：再多就让文字在自己那一行里滚（输入区不能无限长）
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = Space.l,
                                end = sendReserve,
                                top = 14.dp,
                                bottom = 14.dp,
                            )
                            .focusRequester(focusRequester)
                            .onFocusChanged { focused = it.isFocused },
                        decorationBox = { inner ->
                            if (state.input.isEmpty()) {
                                Text(
                                    "说点什么",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = state.effectiveBubbleFontSize.sp,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            inner()
                        },
                    )
                    // 展开多出来的那一行：不装任何东西，只让胶囊长高
                    Spacer(Modifier.height(extraHeight))
                }

                // 发送 / 停止：常驻右下，**不参与高度动画**
                SendStopButton(
                    streaming = state.isStreaming,
                    glass = glass,
                    backdrop = backdrop,
                    onSend = {
                        viewModel.send()
                        focusManager.clearFocus()
                    },
                    onStop = {
                        onBeforeStop()
                        viewModel.stop()
                    },
                    modifier = Modifier
                        // 收起态（一行、无字）`CenterEnd`：按钮在胶囊里正中；胶囊高度哪怕改字号也只是
                        // 上下各让出一半，不需要任何公式。展开态回到 `BottomEnd` + 6dp：多行输入时
                        // 高度是文字撑出来的，按钮必须钉住**下沿**，不能跟着中线漂（2026-11-30 报的
                        // "行数变多位置就不对"就是按半行高度算位移导致的）。
                        .align(if (expanded) Alignment.BottomEnd else Alignment.CenterEnd)
                        .padding(end = 6.dp, bottom = if (expanded) 6.dp else 0.dp),
                )

                // 左下模型钮：展开后出现（淡入 + 放大），位置固定
                if (modelAlpha > 0.01f) {
                    ModelButton(
                        badge = modelBadge(currentProfile?.name),
                        glass = glass,
                        backdrop = backdrop,
                        onClick = openModelSheet,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 6.dp, bottom = 6.dp)
                            .graphicsLayer {
                                alpha = modelAlpha
                                scaleX = modelScale
                                scaleY = modelScale
                            },
                    )
                }
            }
        }
    }
}

/**
 * 发送 ↔ 停止：同一个按钮位只换形态，不换位置。
 *
 * 从"独立挂在胶囊右边"搬进胶囊以后，尺寸跟着 [ChatBarButtonSize]（40dp）：
 * 44dp 的钮塞进一行 44dp 的胶囊会顶满，边缘就没有玻璃厚度了。
 */
@Composable
private fun SendStopButton(
    streaming: Boolean,
    glass: Boolean,
    backdrop: GlassBackdrop,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 系统「移除动画」：发送↔停止只淡化，不做缩放
    val reduceMotion = rememberReduceMotion()
    val press = remember { MutableInteractionSource() }
    AnimatedContent(
        targetState = streaming,
        modifier = modifier.size(ChatBarButtonSize),
        transitionSpec = {
            if (reduceMotion) {
                fadeIn(tween(Motion.Fast)) togetherWith fadeOut(tween(Motion.Fast))
            } else {
                (fadeIn(tween(Motion.Fast)) + scaleIn(tween(Motion.Fast), initialScale = 0.8f)) togetherWith
                    (fadeOut(tween(Motion.Fast)) + scaleOut(tween(Motion.Fast), targetScale = 0.8f))
            }
        },
        label = "send-stop",
    ) { isStreaming ->
        GlassSurface(
            backdrop = backdrop,
            glass = glass,
            shape = CircleShape,
            modifier = Modifier.fillMaxSize(),
            // 与输入胶囊同一个强度，否则一行里两个影子深浅不一
            shadowScale = 0.5f,
            interactionSource = press,
            // 液态玻璃：整颗钮就是一块小透镜，背后的消息会在边缘被弯进来
            liquid = LiquidGlassSpec.Default,
            // 发送：淡紫磨砂。浓度是**高光能不能被看见**的决定因素，不是审美：
            // 页面底色是 (250)；内部 16% 时亮到 (232,229,244)、22% 时 (214,208,234) ——
            // 高光最多叠到 250 左右，还是压不过底色，两次都"看不出来"（2026-11-23 用户连报）。
            // 32% 时内部 ≈ (202,192,229)，亮带 (234,229,244) 高出 30 级，才真的读成"边缘受光"。
            // 停止态仍是原来的浅色面。
            // 停止用**淡红**（用户 2026-11-25 第 6 条）：红色在这里不是"危险"，是"正在跑、可以打断"。
            // 浓度和发送态的主色 20% 对齐，两颗钮才不会一颗重一颗轻。
            fillColor = if (isStreaming) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.20f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
            },
            // 高光环走**纯白**（默认值）。用户指出得对：这颗钮外面包着一圈投影，
            // 边缘的"环境色"是被压暗的灰蓝(≈240)，不是页面底色(250) —— 纯白细线在那里就是亮的。
            // 之前"白高光压不过底色"的判断错在拿页面底色当了背景。
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = press,
                        indication = null,
                        onClick = if (isStreaming) onStop else onSend,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isStreaming) {
                    // 停止用一小块方角，和"发送"的形状区分开，不依赖额外图标
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(
                                MaterialTheme.colorScheme.error,
                                RoundedCornerShape(2.dp),
                            ),
                    )
                } else {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "发送",
                        // 图标也是玻璃：半透明，让钮里那层磨砂透上来（纯色会像印上去的）
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                        // 纸飞机是三角形，几何居中会显得偏左；往右挪一点才是视觉居中
                        modifier = Modifier.size(20.dp).offset(x = 1.dp),
                    )
                }
            }
        }
    }
}

/**
 * 左下角的模型钮（与发送钮对称）：显示当前档案的首字，点开"模型"抽屉。
 *
 * 为什么用首字而不是图标：图标库里没有"模型"这种语义的图标（`material-icons-core` 只有
 * 齿轮/星星这类），而且**当前用的是哪个模型**这件事本身就该看得见 —— 首字比一个抽象图标多带信息。
 */
@Composable
private fun ModelButton(
    badge: String,
    glass: Boolean,
    backdrop: GlassBackdrop,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val press = remember { MutableInteractionSource() }
    GlassSurface(
        backdrop = backdrop,
        glass = glass,
        shape = CircleShape,
        modifier = modifier.size(ChatBarButtonSize),
        shadowScale = 0.5f,
        interactionSource = press,
        liquid = LiquidGlassSpec.Default,
        // 和发送钮同一套配色、低一档浓度（用户 2026-11-25 第 5 条：原来是透明的，太弱）：
        // 发送 20% 主色 = 主操作；模型 12% 主色 = 次操作。两颗钮并排时才读成一组。
        fillColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = press, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelMedium,
                // 满色：底色已经是淡紫，字再压到 72% 就只剩一层灰
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** 档案名的首字（ASCII 取大写字母，中文取第一个字）；没有档案时给一个"模"。 */
private fun modelBadge(name: String?): String {
    val text = name?.trim().orEmpty()
    if (text.isEmpty()) return "模"
    val first = text.first()
    return if (first.code < 128) first.uppercase() else first.toString()
}

/**
 * 消息渲染的唯一入口：样式切换只在这里分叉。
 * 气泡是默认样式，整行卡片保留为可选项（设置 → 外观里能切）。
 */
@Composable
private fun MessageRow(
    message: ChatMessage,
    style: MessageStyle,
    modifier: Modifier = Modifier,
    /** 直接套在**气泡底板**上的 modifier（收缩时夹尺寸/量尺寸用；行列槽位用 [modifier]）。 */
    panelModifier: Modifier = Modifier,
    showCursor: Boolean = false,
    /** 非 null = 这一条还没吐字，气泡里显示占位行（见 [PendingLine]）。 */
    pending: PendingKind? = null,
    displayText: (String) -> String = { it },
    /** 气泡正文的字号（sp）：三级继承的生效值，只有聊天页气泡用它。 */
    fontSizeSp: Float = DefaultBubbleFontSize,
    /**
     * 正文的不透明度（0..1）：重新生成收缩/涨回时用它把文字**渐变**掉/渐显。
     *
     * 只影响正文颜色，**不动底板**（底板要跟着收缩动画一起变小，才看得出"气泡在收"）。
     * 也不用 `Modifier.alpha()`：那是 graphicsLayer，19k px 的气泡给它开本地图层就是 INV-02 的老坑。
     */
    contentAlpha: Float = 1f,
) {
    when (style) {
        MessageStyle.Bubble ->
            BubbleRow(message, modifier, panelModifier, showCursor, pending, displayText, fontSizeSp, contentAlpha)
        MessageStyle.Card ->
            CardRow(message, modifier, panelModifier, showCursor, pending, displayText, fontSizeSp, contentAlpha)
    }
}

/**
 * 一条消息底下那排动作（用户 2026-11-25 第 11 条：长按改成"选文字"，操作改成按钮）。
 * 第 6 条又要求**用图标、不写文字** —— 这里是图标版。
 *
 * 用户气泡：撤回 / 复制 / 删除；
 * 助手气泡：复制 / 重新生成 / 继续 / 删除。后两个只对最后一条助手消息出现。
 *
 * **没有「编辑」**（用户 2026-11-25：撤回已经能改完重发，编辑单条没必要）。
 * 图标来源：`Refresh / Delete / ArrowForward` 用 `material-icons-core`
 * （`-extended` 多 10MB，不值得）；「复制」「撤回」core 里没有，用 Canvas 画两个简单字形。
 */
@Composable
private fun MessageActionRow(
    isUser: Boolean,
    canRegenerate: Boolean,
    canContinue: Boolean,
    onRewind: () -> Unit,
    onCopy: () -> Unit,
    onRegenerate: () -> Unit,
    onContinue: () -> Unit,
    onDelete: () -> Unit,
    /** 朗读（只有助手消息有）。[speaking] = 这条正在读，图标换成"停止"样式。 */
    onSpeak: () -> Unit,
    speaking: Boolean,
    modifier: Modifier = Modifier,
) {
    // 不 fillMaxWidth：整行要按在气泡哪一侧（调用方用 Column 的 align 定位）
    Row(
        modifier = modifier.padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isUser) {
            MessageActionIcon("撤回", onRewind) { tint -> UndoGlyph(tint) }
            MessageActionIcon("复制", onCopy) { tint -> CopyGlyph(tint) }
            MessageActionIcon("删除", onDelete) { tint ->
                Icon(Icons.Filled.Delete, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            }
        } else {
            MessageActionIcon(if (speaking) "停止朗读" else "朗读", onSpeak) { tint ->
                SpeakGlyph(tint, speaking = speaking)
            }
            MessageActionIcon("复制", onCopy) { tint -> CopyGlyph(tint) }
            if (canRegenerate) {
                MessageActionIcon("重新生成", onRegenerate) { tint ->
                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                }
            }
            if (canContinue) {
                MessageActionIcon("继续", onContinue) { tint ->
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            MessageActionIcon("删除", onDelete) { tint ->
                Icon(Icons.Filled.Delete, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** 一个 32dp 的图标按钮：图标本身 18dp，按下时从 62% 提到满色。 */
@Composable
private fun MessageActionIcon(
    contentDescription: String,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    val tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
        alpha = if (press.collectIsPressedAsState().value) 1f else 0.62f,
    )
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(interactionSource = press, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        icon(tint)
    }
}

/** 喇叭（朗读）。`speaking` 时在右下方画一个小方块 = 停止，和系统播放器的语感一致。 */
@Composable
private fun SpeakGlyph(tint: Color, speaking: Boolean) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val stroke = Stroke(width = w * 0.09f)
        val body = Path().apply {
            moveTo(w * 0.10f, w * 0.38f)
            lineTo(w * 0.28f, w * 0.38f)
            lineTo(w * 0.48f, w * 0.20f)
            lineTo(w * 0.48f, w * 0.80f)
            lineTo(w * 0.28f, w * 0.62f)
            lineTo(w * 0.10f, w * 0.62f)
            close()
        }
        drawPath(body, tint, style = stroke)
        if (speaking) {
            drawRect(
                color = tint,
                topLeft = Offset(w * 0.62f, w * 0.40f),
                size = Size(w * 0.24f, w * 0.24f),
            )
        } else {
            drawArc(
                color = tint,
                startAngle = -50f,
                sweepAngle = 100f,
                useCenter = false,
                topLeft = Offset(w * 0.46f, w * 0.30f),
                size = Size(w * 0.34f, w * 0.40f),
                style = stroke,
            )
        }
    }
}

/** 「复制」字形：两张错开的圆角纸（core 里没有 ContentCopy）。 */
@Composable
private fun CopyGlyph(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val stroke = Stroke(width = w * 0.09f)
        val radius = CornerRadius(w * 0.16f)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.30f, w * 0.10f),
            size = Size(w * 0.56f, w * 0.62f),
            cornerRadius = radius,
            style = stroke,
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.14f, w * 0.28f),
            size = Size(w * 0.56f, w * 0.62f),
            cornerRadius = radius,
            style = stroke,
        )
    }
}

/** 「撤回」字形：一条从左下绕上去的回头箭头（core 里没有 Undo）。 */
@Composable
private fun UndoGlyph(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round)
        val path = Path().apply {
            moveTo(w * 0.82f, w * 0.78f)
            cubicTo(w * 0.96f, w * 0.30f, w * 0.62f, w * 0.10f, w * 0.30f, w * 0.24f)
        }
        drawPath(path, tint, style = stroke)
        val head = Path().apply {
            moveTo(w * 0.30f, w * 0.24f)
            lineTo(w * 0.48f, w * 0.10f)
            lineTo(w * 0.48f, w * 0.38f)
            close()
        }
        drawPath(head, tint)
    }
}

/**
 * 焦点滚动关掉：选字引起的 `bringIntoView` **不允许**移动列表。
 *
 * 为什么需要（2026-11-25 真机，v147 之后）：选字能用了，但长按会让列表跳一下。
 * `SelectionContainer` 拿焦点才能出手柄/工具栏，焦点系统随即请求 `bringIntoView`；
 * 消息节点是个 **18900px 高**的节点，默认算法 `defaultCalculateScrollDistance` 落在
 * "对齐某条边"那一支：
 *
 *     leadingEdge = 气泡容器上沿 = -16457
 *     trailingEdge = 上沿 + 高 = 2373，容器（视口）高 2800
 *     → 不走"完全可见"、也不走"两端都超出"，于是取 abs 较小的那侧对齐
 *     → trailingEdge - containerSize = 2373 - 2800 = **-427**
 *
 * 日志里正是 `偏移 0 → 427`。按在消息上方时，它改选 leadingEdge 那一侧，于是往上跳一大段 ——
 * 用户看到的就是"最上方长按往上滑、最下方长按往下滑"。
 *
 * 返回 0 表示"这条请求已经满足"，动画立刻停，位置一点不动。
 */
@OptIn(ExperimentalFoundationApi::class)
private val NoFocusScrollSpec = object : BringIntoViewSpec {
    // 一律 0：这个列表里唯一的焦点目标是消息气泡（`SelectionContainer` 要焦点才能出手柄），
    // 而"因为选中了一段文字就把阅读位置挪走"在任何情况下都是错的 —— 普通长度的气泡同样是跳一下。
    // `BringIntoViewSpec.defaultCalculateScrollDistance` 是 internal，拿不到，所以不回落默认实现。
    private var lastLogAt = 0L

    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        // 真机上只能靠日志确认"这条 spec 真的生效了"：被拦下的请求记一行（节流，不刷屏）。
        val now = SystemClock.elapsedRealtime()
        if (size > containerSize && now - lastLogAt > 2_000) {
            lastLogAt = now
            AppLog.i(
                "scroll",
                "焦点滚动被拦下 节点高=${size.toInt()} 视口高=${containerSize.toInt()} " +
                    "偏移=${offset.toInt()}",
            )
        }
        return 0f
    }
}

/**
 * 消息底板：**背景 + 描边**，刻意不用 Material3 的 `Surface`。
 *
 * 为什么不能用 `Surface`（2026-11-25 真机定位）：它内部会加一层 `Modifier.clip(shape)`。
 * 落在一条 **18900px 高**的气泡上时，那层裁剪会让**整棵子树在离气泡上沿约 8k px 之后不再参与
 * 命中测试** —— 手指按在正文上，事件只到气泡这一层就停了，正文的选字手势根本没启动，
 * 于是"长按没反应、连高亮都没有"，而画面照旧有字（渲染不受影响，所以更难发现）。
 *
 * 真机日志 `tag=sel` 的对照（同一个气泡、同一份内容）：
 * 气泡内局部 y=5100 → 气泡 / 选区容器 / 正文 三层都有 `按下`；
 * 局部 y=9910 / 14620 / 16888 → **只有气泡有** `按下`。
 *
 * 背景与描边的视觉和 `Surface(color=…, shape=…, border=…)` 等价（它当时没有 elevation），
 * 所以替换不改变观感；换来的是子树在任何高度都还能被按到。
 *
 * 以后要加投影/抬升，别退回 `Surface` —— 用 `Modifier.drawWithContent` 或给外层加，
 * 任何会生成本地渲染层的 modifier 都要先想一遍"这条消息可能有多高"。
 */
/**
 * 只量、不占位：把 [content] 按**父级宽度、不限高**量一次，自己占 0×0。
 *
 * 用途：重新生成收缩要知道"占位气泡有多大"（H_ph / W_ph），但那一刻气泡里显示的是旧正文 ——
 * 占位不能真的出现、也不能占走高度。`Modifier.size(0.dp)` 套上去会把子内容量成 0，
 * 所以要自定义 measure：宽用父级给的（换行位置才对），高放开，报 0×0。
 * 尺寸由 [content] 自己的 `onSizeChanged` 报回来（顺便拿到宽度）。
 */
@Composable
private fun MeasureOnly(content: @Composable () -> Unit) {
    Layout(content = content) { measurables, constraints ->
        measurables.firstOrNull()?.measure(
            constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity),
        )
        layout(0, 0) {}
    }
}

/**
 * 把**报给父级的尺寸**夹到 w×h；子内容仍按自然约束量（**不重排**），溢出的部分靠外层
 * `drawWithContent { clipRect }` 裁掉。
 *
 * 为什么不用 `Modifier.width(w)`：那会让正文按新宽度重新折行 —— 每帧重排几千字的段落，
 * 行数还会跳（观感是"文字在挤"）。这里只改报出去的尺寸，折行还是老样子，右/下被裁掉。
 */
private fun Modifier.clampReportedSize(width: Int, height: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val w = width.coerceIn(0, placeable.width)
    val h = height.coerceIn(0, placeable.height)
    layout(w, h) { placeable.place(0, 0) }
}

/**
 * 这一行的"出厂序号"：`u{seq}` / `p{seq}` 里的自增号；`m{dbId}`（库里读出来的）返回 -1。
 *
 * 用途：入场动画只给**这次会话里新长出来的行**（见 `bornFloor`）。用序号而不是"上一帧的 key 集合"，
 * 是因为后者对"新条目晚一帧才组合出来"这种情况判错。
 */
private fun bornSeq(uiKey: String): Long =
    if (uiKey.startsWith("u") || uiKey.startsWith("p")) uiKey.drop(1).toLongOrNull() ?: -1L else -1L

/**
 * 入场用：把**报给父级的高度**按 [progress] 缩掉（0 = 完全没占高度，1 = 自然高度），
 * 子内容照常排版、从槽位上沿往下画。反排列表里槽位贴着底部，所以观感就是
 * "气泡从输入框后面升上来"，同时上面那些行是**滑**上去的而不是瞬移。
 *
 * 宽度照报自然值；不裁剪 —— 多出来的部分落在槽位下方，被视口和输入区盖住。
 */
private fun Modifier.revealFromBottom(progress: Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val h = (placeable.height * progress.coerceIn(0f, 1f)).roundToInt()
    layout(placeable.width, h) { placeable.place(0, 0) }
}

/** 把绘制裁到自己的尺寸（`size` = 上面 clamp 报出去的那个）。手裁，不起本地图层。 */
private fun Modifier.clipToOwnSize(): Modifier = drawWithContent {
    clipRect(right = size.width, bottom = size.height) { this@drawWithContent.drawContent() }
}

@Composable
private fun MessagePanel(
    backgroundColor: Color,
    contentColor: Color,
    shape: Shape,
    border: BorderStroke?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        // 顺序有讲究：**背景/描边在传进来的 modifier 之外**。
        // 收缩时传进来的是"把报给父级的尺寸夹到 w×h"的 modifier（clampSize）—— 背景必须画在那个
        // 尺寸上（圆角才是对的），而正文按原宽度排版、由内层的 clipRect 裁掉溢出部分。
        // 反过来写（背景在内）会画出一张原尺寸的圆角矩形再被裁，右下角变成直角。
        modifier = Modifier
            .background(backgroundColor, shape)
            .then(if (border == null) Modifier else Modifier.border(border, shape))
            .then(modifier),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

@Composable
private fun BubbleRow(
    message: ChatMessage,
    modifier: Modifier,
    panelModifier: Modifier,
    showCursor: Boolean,
    pending: PendingKind?,
    displayText: (String) -> String,
    fontSizeSp: Float,
    contentAlpha: Float,
) {
    val palette = LocalTavernPalette.current
    val isUser = message.role == ChatRole.User
    // 正文 = 正则链 + 内联标记解析 + AnnotatedString 构造。**按内容记住**：
    // 不记住的话每次重组都重跑一遍（长消息尤其贵，而揭示/转场期间行会反复重组）。
    // 2026-12-02 用户清单第 11/12 条点名的就是这里。
    val italicColor = MaterialTheme.colorScheme.primary
    val bodyText = remember(message.content, displayText, italicColor) {
        android.os.Trace.beginSection("chat.markup")
        val markupStartNs = if (ChatCostWatch) System.nanoTime() else 0L
        try {
            markupText(displayText(message.content), italicColor)
        } finally {
            android.os.Trace.endSection()
            if (ChatCostWatch) {
                innerStats[1] += (System.nanoTime() - markupStartNs) / 1_000_000
            }
        }
    }
    Row(modifier = modifier.fillMaxWidth()) {
        if (isUser) Spacer(Modifier.weight(0.14f))
        Box(
            modifier = Modifier
                .weight(0.86f)
                .wrapContentWidth(if (isUser) Alignment.End else Alignment.Start),
        ) {
            val content = if (isUser) palette.onUserBubble else MaterialTheme.colorScheme.onSurface
            MessagePanel(
                backgroundColor = if (isUser) palette.userBubble else MaterialTheme.colorScheme.surface,
                // 收缩时正文渐隐：只淡字，不淡底板（底板要跟着高度一起收）
                contentColor = content.copy(alpha = content.alpha * contentAlpha),
                modifier = panelModifier,
                shape = RoundedCornerShape(
                    topStart = Radius.bubble,
                    topEnd = Radius.bubble,
                    bottomStart = if (isUser) Radius.bubble else 5.dp,
                    bottomEnd = if (isUser) 5.dp else Radius.bubble,
                ),
                border = if (isUser) null else BorderStroke(1.dp, palette.cardBorder),
            ) {
                Row(modifier = Modifier.padding(horizontal = Space.m, vertical = 10.dp)) {
                    if (pending != null) {
                        // 还没吐字：占位行（不可选字 —— 没有正文可选）
                        PendingLine(kind = pending, fontSizeSp = fontSizeSp, contentAlpha = contentAlpha)
                    } else {
                        // 长按气泡 = 选文字（用户 2026-11-25 第 11 条）：操作都在底下那排按钮里。
                        val selStartNs = if (ChatCostWatch) System.nanoTime() else 0L
                        SelectionContainer {
                            Text(
                                bodyText,
                                // 只改字号：行高跟着字号走，气泡自己会跟着长高
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = fontSizeSp.sp),
                            )
                        }
                        if (ChatCostWatch) {
                            innerStats[0] += (System.nanoTime() - selStartNs) / 1_000_000
                        }
                        if (showCursor) StreamingCursor()
                    }
                }
            }
        }
    }
}

/** 整行卡片样式（可选项）：信息密度低，适合长段落阅读。 */
@Composable
private fun CardRow(
    message: ChatMessage,
    modifier: Modifier,
    panelModifier: Modifier,
    showCursor: Boolean,
    pending: PendingKind?,
    displayText: (String) -> String,
    fontSizeSp: Float,
    contentAlpha: Float,
) {
    val palette = LocalTavernPalette.current
    val content = MaterialTheme.colorScheme.onSurface
    MessagePanel(
        backgroundColor = MaterialTheme.colorScheme.surface,
        contentColor = content.copy(alpha = content.alpha * contentAlpha),
        shape = RoundedCornerShape(Radius.card),
        border = BorderStroke(1.dp, palette.cardBorder),
        modifier = modifier.fillMaxWidth().then(panelModifier),
    ) {
        Column(modifier = Modifier.padding(Space.m)) {
            Text(
                text = if (message.role == ChatRole.User) "我" else "角色",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row {
                if (pending != null) {
                    PendingLine(kind = pending, fontSizeSp = fontSizeSp)
                } else {
                    // 颜色在组合期取一次再当 key：`MaterialTheme` 是 @Composable 读，不能进 remember 的 lambda
                    val italicColor = MaterialTheme.colorScheme.primary
                    SelectionContainer {
                        Text(
                            remember(message.content, displayText, italicColor) {
                                markupText(displayText(message.content), italicColor)
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = fontSizeSp.sp),
                        )
                    }
                    if (showCursor) StreamingCursor()
                }
            }
        }
    }
}

/** 流式输出时的光标：慢速闪烁，告诉用户"还在写"。 */
@Composable
private fun StreamingCursor() {
    val transition = rememberInfiniteTransition(label = "cursor")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 520, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "cursor-alpha",
    )
    Text(
        "▍",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.alpha(alpha),
    )
}

/**
 * 「本次请求」全屏弹层：把实际发出去的 messages 原样列出来，可全选复制。
 *
 * 这是排查兼容性最常用的工具——卡有没有注入、世界书有没有进来，一眼能看出。
 * 放在弹层里而不是嵌在消息区，是因为它只在排查时需要，不该常驻占版面。
 */
@Composable
private fun RequestDialog(state: UiState, onClose: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val text = state.requestPreview.ifEmpty { "（还没发过请求）" }
    // 每个可滚动面都要挂橡皮筋（INV-06）：请求正文这一段也一样
    val overscroll = rememberRubberOverscroll()

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.s, vertical = Space.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(start = Space.s)) {
                        Text("本次请求", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "共 ${text.count { it == '\n' } + 1} 行 · ${text.length} 字",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { clipboard.setText(AnnotatedString(text)) }) {
                        Text("复制")
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭")
                    }
                }

                HorizontalDivider(color = LocalTavernPalette.current.divider)

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .rubberOverscroll(overscroll)
                        .verticalScroll(rememberScrollState())
                        .padding(Space.l),
                ) {
                    SelectionContainer {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 串流帧诊断用的采样快照（见 `串流帧` 那条日志）。八个数各代表一层，谁在动一眼能看出来。
 */
private data class FrameSample(
    val slot: Int,
    val natural: Int,
    val smooth: Int,
    val bridge: Int,
    val raw: Int,
    val visual: Int,
    val offset: Int,
    val atBottom: Boolean,
)

/**
 * 串流气泡上沿在窗口里的 Y：只给日志用，**故意不做成 state** ——
 * 它滚动时每帧都变，进 snapshot 只会给重组添乱。
 */
private class StreamProbe {
    var topY: Int = 0
}

/** 一次读数里的滚动模式：A 贴底 / B 看更早的消息 / C 读串流气泡自己。 */
private data class ScrollMode(val mode: String, val index: Int, val offset: Int) {
    companion object {
        const val AT_BOTTOM = "A"
        const val READING_HISTORY = "B"
        const val READING_BUBBLE = "C"
    }
}

/**
 * 阅读锚点保护的诊断日志（`tag=scroll`）。
 *
 * 为什么只记三类事件：一次长回复会让气泡长高几十上百次，每次都记一条会把 800 条的环形缓冲
 * 冲干净（那里面还有启动和请求的线索）。所以模式切换（罕见）原样记，补偿与跳过都按窗口合并。
 *
 * 字段（对照 [ChatScreen] 里的阅读锚点保护）：
 * - `+Npx`：这一笔实际滚出去的像素（= 被顶掉的量）；
 * - `drift`：这一笔要补的量 = 气泡这次长高多少（两者不等 = 只滚出去一部分）；
 * - `气泡高`：补偿后的气泡高度；`拖动中` = 补的时候手指正按着（正常，且必须照补）；
 * - `顶Y`：气泡上沿在窗口里的 Y —— **这是验收证据**，补偿有效时它应当基本不变。
 */
private class AnchorDiag {
    private var lastMode: String? = null
    private var lastAt = 0L
    private var mergedCount = 0
    private var mergedDrift = 0

    // 这一轮串流的累计量（收尾时打一行，方便把一次回复和它的补偿对上号）
    private var totalCount = 0
    private var totalDrift = 0

    fun reset() {
        lastMode = null
        lastAt = 0L
        mergedCount = 0
        mergedDrift = 0
        totalCount = 0
        totalDrift = 0
    }

    /** 一轮串流收尾：把补偿总量记一行（没有补偿就不记，别占缓冲）。 */
    fun finish() {
        if (totalCount > 0) {
            AppLog.i("scroll", "串流结束 补偿 $totalCount 笔 / 共 ${totalDrift}px")
        }
        reset()
    }

    fun mode(mode: String, index: Int, offset: Int, height: Int, pending: Int, topY: Int) {
        if (mode == lastMode) return
        lastMode = mode
        AppLog.i("scroll", "模式=$mode idx=$index off=$offset 气泡高=$height 平滑差=${pending}px 顶Y=$topY")
        mergedCount = 0
        mergedDrift = 0
    }

    fun compensated(moved: Int, drift: Int, height: Int, topY: Int, scrolling: Boolean) {
        totalCount++
        totalDrift += moved
        val now = System.currentTimeMillis()
        if (now - lastAt < 300L) {
            mergedCount++
            mergedDrift += moved
            return
        }
        lastAt = now
        val extra = if (mergedCount > 0) " 合并=$mergedCount 笔/${mergedDrift}px" else ""
        val drag = if (scrolling) " 拖动中" else ""
        AppLog.i("scroll", "补偿 +${moved}px(drift=$drift) 气泡高=$height 顶Y=$topY$drag$extra")
        mergedCount = 0
        mergedDrift = 0
    }

    /** 跨贴底边界：把"追高欠账"折成滚动（离开）或直接对齐（回到）。 */
    fun edge(label: String, pending: Int, moved: Int) {
        AppLog.i("scroll", "边界 $label 欠账=${pending}px 折成滚动=${moved}px")
    }

    /** 补偿没滚出去（到边界）：桥接先顶住，基线不动，下一笔再试。 */
    fun blocked(drift: Int, topY: Int) {
        val now = System.currentTimeMillis()
        if (now - lastAt < 500L) return
        lastAt = now
        AppLog.i("scroll", "补偿失败 reason=roll drift=${drift}px 顶Y=$topY")
    }
}

/**
 * 聊天页的「回到底部」浮动钮（用户 2026-11-26 第 3 条）。
 *
 * 只在**离开底部**时出现，贴在输入胶囊上方右侧；点了用 `animateScrollToItem(0)` 滑回去
 * （反排列表的 0 就是视觉最底部，也是串流跟随的锚点）。
 *
 * 为什么放在 `bottomOverlay` 的 Column 里、而不参与输入区高度：列表底部让位读的是
 * `ChatInputBar` 的实测高度，这枚钮一旦进那笔测量，它出现/消失就会让整屏气泡跳一下。
 * 现在它只是"长在输入区上方的一段额外高度"，输入栏本身仍在屏幕底部不动。
 */
@Composable
private fun JumpToBottomButton(
    glass: Boolean,
    backdrop: GlassBackdrop,
    onClick: () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    GlassSurface(
        backdrop = backdrop,
        glass = glass,
        shape = CircleShape,
        interactionSource = press,
        // 浮在正文上：投影用半强度，别比输入胶囊还重
        shadowScale = 0.6f,
        modifier = Modifier
            .size(36.dp)
            .clickable(interactionSource = press, indication = null, onClick = onClick),
    ) {
        Icon(
            imageVector = Icons.Filled.KeyboardArrowDown,
            contentDescription = "回到底部",
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
            modifier = Modifier.align(Alignment.Center).size(22.dp),
        )
    }
}

// ── 揭示节奏（reveal pacing）的零件 ────────────────────────────────────────────────
//
// 单位全链路是 **Unicode 码点**：`String.length` 是 UTF-16 单元（一个 emoji 算两个），
// 拿它做速率、比较、剩余都会和"字"对不上。这里只在 `codePointCount` / `offsetByCodePoints`
// 的入参位置出现 `length`。

/** 停滞看门狗：有欠账、帧在来，却 5 秒没前进 = 有 bug（不是节奏控制）。 */
private const val RevealStallNanos = 5_000_000_000L

/** 打印帧日志的窗口长度。 */
private const val RevealLogWindowNanos = 2_000_000_000L

/**
 * 揭示游标的**非组合状态**（不是 `State`，也不进 `UiState`）。
 *
 * 只有 [revealed] 那类会被渲染的量放在 composable 的 `mutableStateOf` 里；
 * 这里全是"算给我自己看"的簿记，改它们不该触发任何重组。
 */
private class RevealState {
    /** 推进器（速率 / 暂停 / 夹帧的数学在 core，有单测）。 */
    val pacer: RevealPacer = RevealPacer()

    /** 已收到的码点数（增量维护；见 [countCodePoints]）。 */
    var receivedCount: Int = 0
    var prevText: String? = null
    var prevCount: Int = 0

    /** 开轮那一刻这一行的正文；null = 新消息（那时还没有行）。收尾判定靠它。 */
    var baselineContent: String? = null

    /** 建游标的时刻，只用于"打印完成"日志算用时。 */
    var startedNanos: Long = 0L

    /** 点气泡触发的"快进"状态：速率临时顶高，追平即清（见 `catchUpReveal`）。 */
    var catchUp: Boolean = false

    /** 快进的目标码点数 = 点下去那一刻已收到的量。到它就回档位。 */
    var catchUpTarget: Int = 0

    /** 快进的固定速率：点下去那一刻按欠账算好，之后**不重算**（重算会变成反馈环）。 */
    var catchUpRate: Float = 0f

    // 打印帧日志的窗口统计
    var windowStartNanos: Long = 0L
    var windowShown: Int = 0
    var windowTicks: Int = 0
    var windowDebtTicks: Int = 0

    fun reset() {
        pacer.reset()
        receivedCount = 0
        prevText = null
        prevCount = 0
        baselineContent = null
        startedNanos = 0L
        catchUp = false
        catchUpTarget = 0
        catchUpRate = 0f
        windowStartNanos = 0L
        windowShown = 0
        windowTicks = 0
        windowDebtTicks = 0
    }

    fun windowTick(hasDebt: Boolean) {
        windowTicks++
        if (hasDebt) windowDebtTicks++
    }

    fun windowAdvance(codePoints: Int) {
        windowShown += codePoints
    }
}

/** "打印完成"一条：用时与码点数（用于判断"慢档 = 133 秒"是不是被当成了卡住）。 */
private fun logRevealDone(key: String, reveal: RevealState) {
    val seconds = if (reveal.startedNanos == 0L) {
        0.0
    } else {
        (System.nanoTime() - reveal.startedNanos) / 1_000_000_000.0
    }
    AppLog.i("chat", "打印完成 uiKey=$key 用时=${round1(seconds)}s 码点=${reveal.receivedCount}")
}


/**
 * 每 2 秒一条打印帧日志。
 *
 * ⚠️ `tick` 是 `withFrameNanos` 的回调率，**不等于**显示帧率，不能单独证明 UI 流畅；
 * 它只是"推进循环还活着"的证据。优化触发条件是"连续 3 个供给足的窗口里实际吞吐 < 目标 × 0.8"。
 */
private fun maybeLogPrintWindow(reveal: RevealState, now: Long, shown: Int, rate: Float) {
    if (reveal.windowStartNanos == 0L) {
        reveal.windowStartNanos = now
        return
    }
    val elapsed = now - reveal.windowStartNanos
    if (elapsed < RevealLogWindowNanos) return
    val seconds = elapsed / 1_000_000_000.0
    val tickPerSec = reveal.windowTicks / seconds
    val actual = reveal.windowShown / seconds
    val debt = (reveal.receivedCount - shown).coerceAtLeast(0)
    val supplyEnough = reveal.windowTicks > 0 && reveal.windowDebtTicks * 5 >= reveal.windowTicks * 4
    AppLog.i(
        "scroll",
        "打印帧 tick=${round1(tickPerSec)}/s 目标速率=${rate.toInt()}cp/s 实际=${round1(actual)}cp/s " +
            "显示=${shown}cp 收到=${reveal.receivedCount}cp 欠账=${debt}cp 供给足=${if (supplyEnough) "是" else "否"}",
    )
    reveal.windowStartNanos = now
    reveal.windowShown = 0
    reveal.windowTicks = 0
    reveal.windowDebtTicks = 0
}

/** 一位小数，且不受系统 locale 影响（逗号小数点会污染日志解析）。 */
private fun round1(value: Double): String {
    val scaled = kotlin.math.round(value * 10.0).toLong()
    return "${scaled / 10}.${kotlin.math.abs(scaled % 10)}"
}


/**
 * 正文行内部的两笔（`apk-m284`）：`[0]` = 选字容器（`SelectionContainer`）的组合耗时，
 * `[1]` = `markupText`（正则链 + 内联标记解析）的耗时。
 *
 * 文件级数组而不是参数：同一时刻只有一个聊天页，页面开头清零即可（少改两处函数签名）。
 */
private val innerStats = longArrayOf(0L, 0L)

/** 聊天页成本打点（`apk-m280` 起，只写日志，不改行为）：定位"进聊天"那 100–200ms 花在哪。 */
// `apk-m287` 起**关掉**：气泡/列表/输入区/首屏统计这一组定位完了（结论见接手卡与 pitfalls）。
// 下次要查聊天页的首帧成本，把这里改回 true 即可（日志 tag=frame）。
private const val ChatCostWatch = false

/** 单项超过这个时长才记（120Hz 一个 vsync 8.3ms）。 */
private const val ChatCostWatchMs = 8L