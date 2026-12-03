package app.tavern

import android.app.Activity
import android.graphics.Bitmap
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Trace
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toIntSize
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.zIndex
import app.tavern.data.log.AppLog
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 页面栈转场：**自己管叠放次序**，不再用 `AnimatedContent`。
 *
 * 为什么扔掉 `AnimatedContent`（2026-11-23 结案，踩了三轮）：
 * 它给每个可见内容套的 zIndex 取值是"这一段转场的 `ContentTransform.targetContentZIndex`"，
 * 两个可见内容拿到的是同一个值 → 必然打平；打平后由放置顺序决定，而 target 永远放在最后
 * → **进来那页永远在最上面**。想靠 `targetContentZIndex` 让"退场那页（深）盖在上面"是做不到的：
 * 单一值只能让两层一起抬或一起压。
 * （之所以还见过一次"像是生效了"，是因为当时退场页同时带整屏位移，被读成了"抽走"。）
 *
 * Navigation 3 的 `NavDisplay` 也是在 `AnimatedContent` 上自己维护 zIndex 表才做到的，
 * 而它要 Compose 1.10（我们锁在 1.7.6），所以这里按同样的思路写了个最小实现：
 *
 * 1. **离场页保留在组合树里**（用 `key(dest)` 分组），它的滚动位置、状态都不会丢；
 * 2. **叠放次序由方向决定**：进 → 新页在上；返回 → 旧页（深）在上，整屏滑走；
 * 3. 位移成对：进 = 新页从右滑入 + 旧页左移 1/4；返回 = 旧页整屏右滑走 + 新页从 -1/4 归位。
 *    两个 1/4 是同一个量，读起来才是同一张纸在动。
 * 4. 动画只做在"进来那页"和"退场那页"的 `graphicsLayer.translationX` 上，
 *    整页不会重新量尺寸（这正是当年 `AnimatedContent` 的 `SizeTransform` 要关掉的东西）。
 * 5. **动画开始前先预热新页**（2026-11-24）：新页最贵的是它自己的第一帧（组合+测量+录图层），
 *    直接起动画会让那 30–80ms 吃掉动画的前几帧。现在先让新页在"起跑位/全透明"下过一帧、
 *    动画再开始 —— 代价是响应多约 1 帧，换动画满帧。日志 `tag=nav` 的「新页首帧 Xms」
 *    就是这笔钱；它应该出现在「转场」那行**之前**。
 */
/**
 * 这一页现在是不是**栈顶**。
 *
 * 离场页为了转场会留在组合树里（`PageStack` 的既定做法），但它在视觉上已经开始滑走。
 * 这时页面里的"浮在窗口上的东西"（输入框光标、选文字手柄、系统键盘）**不会跟着 graphicsLayer 位移**，
 * 会钉在原处直到转场结束（用户 2026-11-25 报的）。页面可以读这个值，在离场那一帧把它们收掉。
 *
 * ⚠️ 必须用**动态**的 [compositionLocalOf]，不能用 `staticCompositionLocalOf`：
 * 静态 local 的读者不会被单独标记失效，而页面（`ChatScreen`）参数没变时会被跳过 ——
 * 结果是从别的页返回聊天后，页面还拿着离场时的 `false`，气泡一直不可选、直到别的原因
 * 触发一次重组（用户 2026-11-25 报的"滑动一下才能长按选字"）。
 */
val LocalPageIsCurrent = compositionLocalOf { true }

/**
 * 这一页正在参与转场动画（平移 / 淡化中）。
 *
 * 用它来做"只有内容变了才需要"的活：滑动期间页面内容不变，磨砂素材又录在**页面自己的**
 * 坐标系里（页面平移时玻璃面和底片一起走，采样偏移不变），所以每帧重录纯属浪费（`apk-m267`）。
 * 静态时照旧每帧重录 —— 那时内容确实会变（滚动、串流）。
 *
 * 给的是**函数**而不是 `Boolean`：页面要在**绘制阶段**调用它（`LocalPageAnimating.current()`），
 * 这样开关翻转只让那一遍绘制失效，不引起整页重组 —— 否则转场起步时正撞上一次大重组。
 */
internal val LocalPageAnimating = compositionLocalOf<() -> Boolean> { { false } }

@Composable
internal fun <S> PageStack(
    target: Destination,
    /** 当前 UI 状态。离场页会拿到它**还是当前页时**的那一份快照（见下面 [snapshots]）。 */
    state: S,
    depthOf: (Destination) -> Int,
    mode: NavAnimation,
    modifier: Modifier = Modifier,
    /** 离场页被真正移除时回调（给 `nav` 日志用，验证转场有没有跑满）。 */
    onRemoved: (Destination) -> Unit = {},
    content: @Composable (Destination, S) -> Unit,
) {
    // 参与绘制的页面（按加入顺序）。当前页永远在最后一个。
    val pages: SnapshotStateList<Destination> = remember { mutableStateListOf(target) }
    var forward by remember { mutableStateOf(true) }
    /** 转场动画是否正在跑；false 时只画原来那页（见下面"还没开始转场"那段）。 */
    var running by remember { mutableStateOf(false) }
    /**
     * 预热帧：新页已经入栈、动画还没开始。这几帧里只画旧页，新页画在**原位、alpha=1/255**
     * （看不见，但渲染器必须真的光栅化它）—— 让新页最贵的那一帧（组合 + 测量 + 首次光栅化）
     * 落在动画**之前**，而不是吃掉动画的前几帧。
     */
    var warming by remember { mutableStateOf(false) }
    /**
     * **屏幕上"底下那页"**：空闲时等于当前页，转场开始时还是离场那页，转场结束后跟进目标页。
     *
     * 它是"要画谁"的判据之一（另一个是目标页）：常驻的根页、以及已经离场的页都不画。
     *
     * ⚠️ 必须**只在转场结束时**更新，不能在转场开始时就丢掉旧值，也不能等协程去设一个
     * "正在离场"的临时值 —— `target` 变到协程真正跑起来之间会过一帧，那一帧若两个判据
     * 都不成立，画面就是空的（2026-12-02 真机：转场时闪一下）。
     */
    var shown by remember { mutableStateOf(target) }
    /**
     * 转场快照（`apk-m274`）：预热期把两页各拍一张**硬件位图**，动画期间每帧只贴这两张。
     *
     * 为什么：转场每帧的账现在 = UI `traversal` 4.9ms + RT `Drawing` 5.6ms + GPU 完成等待 9.2ms
     * （trace 实测，玻璃档），全都花在"把两页重新画一遍"上——而滑动期间这两页**一个像素都没变**。
     * 贴图之后成本与页面内容无关：将来再重的页面、再多玻璃，转场都是两次纹理合成。
     *
     * ⚠️ 关键：位图必须转成 `Bitmap.Config.HARDWARE`（显存里的纹理）。`toImageBitmap()` 给的是
     * 软件位图，直接每帧画 = 每帧上传 28MB —— 那是 `apk-m269` 反而更卡的原因（ui 22.6ms / draw 6ms）。
     */
    /** 拍快照那一帧：这一帧两页都录进各自的图层，随后被拍成硬件位图。 */
    var snapshotting by remember { mutableStateOf(false) }
    val snapshotLayers = remember { mutableMapOf<Destination, GraphicsLayer>() }
    val frozenPages = remember { mutableStateMapOf<Destination, ImageBitmap>() }
    /**
     * 这次转场里"已经拍好快照"的页（`apk-m279`）。
     *
     * 拍完之后这些页就只画快照，所以它们自己的内容可以**整棵扔掉**。这一扔同时解决两件事：
     * ① 选字手柄/工具栏随 `SelectionContainer` 一起销毁（它们是窗口级弹层，不跟页面滑动）；
     * ② 离场时"重建整棵消息列表"那 29ms（真机 `页面布局 chat(离场) 29ms`，而页面 280ms 后
     *    本来就被销毁 —— 白建一遍）。
     *
     * ⚠️ 必须**拍完之后**才置位，而且只在离场页（不是目标页、也不是根页 tabs）上生效：
     * 根页要留着，否则返回它时又得整棵重建。
     */
    var captured by remember { mutableStateOf<Set<Destination>>(emptySet()) }
    val progress = remember { Animatable(1f) }
    val latestOnRemoved by rememberUpdatedState(onRemoved)

    // 慢帧探针（只读）：把"最长帧"拆成 UI 线程 / 渲染 / GPU 三笔钱。
    // `apk-m276` 起**常开**（不再只在转场时记）：滚动、弹层、串流这些场景同样要这份数据。
    SlowFrameProbe(running = { running })
    // 给页面读"现在在不在转场动画里"。`remember` 一个闭包：引用稳定，调用时才读，
    // 所以页面在绘制阶段调用它不会引起重组（见 LocalPageAnimating 的文档）。
    //
    // `apk-m279`：把**拍快照那一帧**也算进来。那一帧两页都要重画进各自的快照图层，
    // 磨砂再录一遍就等于整页画两遍 —— 真机上那一帧 `draw=42.2ms`，而 `转场快照` 段只记到
    // "录 11ms"（它只量到等帧，量不到这帧的绘制）。磨砂底片在预热期已经录好、这段时间
    // 页面内容又不变，所以跳过重录是安全的（转场期间本来就不重录，这是同一逻辑的补漏）。
    val animatingNow = remember { { running || snapshotting } }

    // 每一页"作为当前页时的最后一份状态"。
    //
    // **这是必需的，不是优化**：页面读的是全局 UiState，而返回是把状态一起改掉的
    // （`closeDetail()` 同时清掉 detailCardId 并把 destination 换回 Tabs）。离开的那页
    // 如果继续读实时状态，它会读到"卡 id 已经没了" → 自己的 `?: return` 直接渲染空
    // → 观感就是"退场页凭空消失"（2026-11-24 录屏抓到的就是这个）。
    // 每帧只给**当前页**写快照，所以离开那页留在快照里的就是"它还是当前页时"的值。
    val snapshots = remember { mutableStateMapOf<Destination, S>() }
    SideEffect { snapshots[target] = state }

    LaunchedEffect(target) {
        val from = pages.last()
        if (from == target) return@LaunchedEffect
        forward = depthOf(target) >= depthOf(from)
        // ⚠️ 顺序不能反：先把进度归零、再让旧页静止（running=false）、然后新页入栈，
        // 预热完才打开 running。这些写在同一帧里提交，所以下一帧看到的是正确的起点。
        //
        // 反过来的代价（2026-11-24 用户报的"页面突然跳到 -1/4 再复位"）：
        // 如果 pages 先加新页、而 running/进度还是上一轮的值（progress = 1），
        // 那离场页会先用 p=1 的终态渲染一帧 —— 进方向是 `-w/4`、返回是 `+w` 的一帧闪现，
        // 肉眼看就是"整屏跳一下"，也就是用户说的闪烁。
        // 转场开始时"底下那页"就是离场页（正常情况下它本来就是 `shown`；
        // 这里显式写一次，是为了连续快速点按、上一轮被打断时它也总是对的）
        shown = from
        progress.snapTo(0f)
        running = false
        // 上一轮的快照作废（本轮要么重新拍、要么走实时绘制）
        frozenPages.clear()
        captured = emptySet()
        // 目标页可能还留在历史里（返回就是这种情况）——先摘掉再压到末尾，
        // 否则同一个 `key(dest)` 会在一层里出现两份（状态会串、Compose 也会报重复 key）。
        pages.remove(target)
        pages.add(target)
        val animating = mode != NavAnimation.None
        var warmMs = 0L
        var warmFrames = 0
        if (animating) {
            // 预热：等**新页自己真正画出来**，再开始动画。
            // 不预热的话，新页的首帧（页面越重越久）会把 280ms 的转场吃掉几帧 ——
            // 看起来就是"页面切换丢了几帧动画"（用户 2026-11-24 报）。
            //
            // `apk-m267` 两处改动：
            // ① 预热帧里入场页**画在屏上**（`WarmAlpha`=1/255，看不见），不再"移到屏幕外 / 藏在
            //    离场页底下"——后两种渲染器可以直接跳过，冷光栅化就留给了动画第一帧（首次进聊天
            //    24ms 就是这么来的）；
            // ② 不再固定 2 帧：帧没回到满帧就继续等（上限 6 帧 / 400ms），把冷帧吃在静止期里。
            //    代价是重页面（聊天页）的静止段会长十几毫秒，换来动画里不掉帧。
            val warmStart = SystemClock.elapsedRealtime()
            var lastFrame = 0L
            var calmFrames = 0
            // `warming` 从预热一直保持到**拍完快照**：它同时是"入场页保持 1/255 不可见"的开关。
            // 拍图那 60–80ms 里如果提前关掉，入场页会以"原样"（alpha=1、位移 0）直接盖上去
            // —— 真机表现就是"新页闪一下，然后才播转场"（2026-12-02 用户报的就是这个）。
            warming = true
            try {
                // Perfetto 里能直接看到"预热"这一段占了多久（系统跟踪，无需 adb）
                Trace.beginSection("nav.warm")
                try {
                    while (true) {
                        var gap = 0L
                        withFrameNanos { now ->
                            gap = if (lastFrame == 0L) 0L else (now - lastFrame) / 1_000_000
                            lastFrame = now
                        }
                        warmFrames += 1
                        warmMs = maxOf(warmMs, gap)
                        // 连续两帧都回到满帧才算稳：渲染线程的真绘制晚于 UI 线程一两帧，
                        // 只等一帧容易"UI 已经闲了、图还没画完"（apk-m267 先按这个规则量）。
                        calmFrames = if (gap <= WarmCalmGapMs) calmFrames + 1 else 0
                        val calm = warmFrames >= WarmMinFrames && calmFrames >= 2
                        val outOfBudget = SystemClock.elapsedRealtime() - warmStart >= WarmBudgetMs
                        if (calm || warmFrames >= WarmMaxFrames || outOfBudget) break
                    }
                } finally {
                    Trace.endSection()
                }
                AppLog.i(
                    "nav",
                    "转场预热 ${mode.name} 新页首帧 ${warmMs}ms（${warmFrames} 帧，" +
                        "等 ${SystemClock.elapsedRealtime() - warmStart}ms）",
                )
                // 拍快照：两页各一张**硬件位图**。
                // `toImageBitmap()` 给的是软件位图（ARGB_8888），必须再 `copy(HARDWARE)` 落到显存，
                // 否则动画期间每帧画两次 = 每帧上传 28MB（`apk-m269` 就是这么更卡的）。
                // 这一笔只在静止期付一次；日志把 config 和耗时都打出来，不靠猜。
                Trace.beginSection("nav.snapshot")
                val snapStart = SystemClock.elapsedRealtime()
                try {
                    // 只让两页各录**一帧**图层（不是每个预热帧都录：m269 预热被顶到 320ms 就是这个）
                    val recordStart = SystemClock.elapsedRealtime()
                    snapshotting = true
                    withFrameNanos { }
                    snapshotting = false
                    val recordMs = SystemClock.elapsedRealtime() - recordStart
                    var snapCount = 0
                    var snapConfig = "-"
                    // `apk-m278`：把这笔钱拆成"读回来"和"传回去"。
                    // `toImageBitmap()` 是 GPU→CPU 的**同步**读回（`copy(HARDWARE)` 是 CPU→GPU 的上传），
                    // 两者谁是大头决定怎么省：读回多 → 降分辨率/换 PixelCopy；上传多 → 干脆别转硬件位图。
                    var softMs = 0L
                    var hwMs = 0L
                    for (dest in pages.toList()) {
                        // ⚠️ **两页都要拍**（`apk-m280` 回滚 m279 的"只拍一张"）。
                        // 试过让离场页贴它自己录好的图层：① 一点没省 —— 真机 1 张位图的往返是
                        // 30–58ms，而 2 张是 42–47ms（读回/上传不按张数线性，是被 GPU 拷贝本身
                        // 吃掉的）；② 还赔了帧数 —— 每帧多一次 display list 重放，转场掉到
                        // 32–34 帧、最长帧 16–33ms（原本 35 帧 / 8ms）。
                        // ③ 更要命：拍完快照后离场页的内容会被扔掉，而录好的图层里引用的子节点
                        // 跟着被释放 —— 屏幕上就是"滑走那页是空白的"。
                        val layer = snapshotLayers[dest] ?: continue
                        val bitmap = try {
                            val softStart = SystemClock.elapsedRealtime()
                            val soft = traced("nav.snap.soft") {
                                layer.toImageBitmap().asAndroidBitmap()
                            }
                            val softEnd = SystemClock.elapsedRealtime()
                            val hw = traced("nav.snap.hw") {
                                soft.copy(Bitmap.Config.HARDWARE, false) ?: soft
                            }
                            val hwEnd = SystemClock.elapsedRealtime()
                            softMs += softEnd - softStart
                            hwMs += hwEnd - softEnd
                            if (hw !== soft) soft.recycle()
                            if (snapConfig == "-") {
                                snapConfig = if (hw === soft) "SOFTWARE(回退)" else "HARDWARE"
                            }
                            hw.asImageBitmap()
                        } catch (t: Throwable) {
                            AppLog.e("nav", "转场快照失败 ${t.javaClass.simpleName}", t)
                            null
                        } ?: continue
                        frozenPages[dest] = bitmap
                        snapCount += 1
                    }
                    AppLog.i(
                        "nav",
                        "转场快照 ${mode.name} 捕捉 ${SystemClock.elapsedRealtime() - snapStart}ms" +
                            "（$snapCount 张，config=$snapConfig，" +
                            "录 ${recordMs}ms 读回 ${softMs}ms 上传 ${hwMs}ms）",
                    )
                    // 有几张位图，就有几页可以"只画快照、把内容扔掉"。
                    // 位图是**拷贝**，和页面的节点无关：内容扔掉不会让它变空（图层会）。
                    captured = frozenPages.keys.toSet()
                    // 再等一帧：让"扔掉离场页内容"这次重组（含它的销毁）落在**静止期**，
                    // 别掉进动画第一帧。依据：`apk-m278`（不扔内容）是 35 帧 / 最长 8ms，
                    // `apk-m279`/`m280`（扔内容）变成 31–34 帧 / 最长 16–33ms，而这一帧只多一次
                    // 销毁 —— 把它挪到动画之前试一次（代价：静止期多一帧）。
                    withFrameNanos { }
                } finally {
                    Trace.endSection()
                }
            } finally {
                // 拍完（或中途出错）才放开入场页：之后由 `running` 接管可见性
                warming = false
                snapshotting = false
            }
        }
        running = animating
        if (!animating) {
            // 没有动画（`NavAnimation.None`）：不预热、不出场，直接换页
            shown = target
        }
        if (running) {
            // 转场期间的帧统计：一次长帧（解析/GC/着色器编译）会把 280ms 的动画直接吃掉，
            // 事后再猜是"哪一步卡"很难，所以把"最长帧"直接写进日志（真机没有 logcat）。
            val startedAt = SystemClock.elapsedRealtime()
            val stats = launch {
                var last = 0L
                var maxGap = 0L
                var frames = 0
                while (running) {
                    withFrameNanos { now ->
                        if (last != 0L) maxGap = maxOf(maxGap, (now - last) / 1_000_000)
                        last = now
                        frames += 1
                    }
                }
                AppLog.i(
                    "nav",
                    "转场 ${mode.name} 用时 ${SystemClock.elapsedRealtime() - startedAt}ms" +
                        "，帧 $frames，最长帧 ${maxGap}ms",
                )
            }
            // 淡入（减动效）与位移共用同一条时长曲线，保证两档切换时节奏一致
            Trace.beginSection("nav.anim")
            try {
                progress.animateTo(1f, tween(Motion.Slow, easing = Motion.Decelerate))
            } finally {
                Trace.endSection()
            }
            running = false
            // 转场结束：屏幕上的"底下那页"换成目标页（旧页随后会被 retainAll 释放）
            shown = target
            // 放掉快照：页面回到实时绘制（滚动、串流、动画照旧）
            frozenPages.clear()
            captured = emptySet()
            // 统计协程要等下一帧才醒；给个上限，避免它卡住转场收尾
            withTimeoutOrNull(500) { stats.join() }
        }
        // 留下：**根页（tabs）+ 目标页**。
        //
        // 根页常驻组合树（`apk-m271`，用户 2026-12-02 点名要的）：以前转场结束就把它扔掉，
        // 返回 tabs 时整页要重新组合 + 测量 + 绘制（真机预热 150–280ms），而且列表滚动位置
        // 也会丢。现在它只是"不画"（见下面 drawWithContent），返回时零重建。
        // 其余离场页照旧释放，最多常驻两页。
        val keep = LinkedHashSet<Destination>()
        pages.firstOrNull { it == Destination.Tabs }?.let { keep.add(it) }
        keep.add(target)
        pages.retainAll(keep)
        snapshots.keys.retainAll(pages.toSet())
        latestOnRemoved(from)
    }

    Box(modifier.fillMaxSize()) {
        // ⚠️ **不要在这里读 `progress.value`**（`apk-m268`）：它是每帧都变的动画值，读在组合期
        // 就是"每条转场 120 次重组"——`content(dest, …)` 那两个页面 lambda 会被重新调用一遍
        // （真机 `tag=frame` 量到 ui 4ms/帧，其中 draw 0ms、layout 0ms：钱就花在重组上）。
        // 读在 `graphicsLayer{}` 块里则只更新图层，不重组 —— 和 m264 的 `generation` 同一条经验
        // （见 pitfalls「尺寸变了不等于图层失效」）。
        // 还没开始转场（目标刚变、效应还没跑，或者第一帧）：**只画原来那页、不做任何变换**。
        // 这一帧的画面与点击前完全一致，所以不会闪；转场从下一帧开始。
        // 保留页**全部**参与组合（隐藏的根页只是为了别重建，不画，见下面的 drawWithContent）
        val visible = pages
        visible.forEach { dest ->
            key(dest) {
                val isIncoming = dest == target
                // 叠放：进 = 新页在上；返回 = 旧页（深）在上
                val onTop = if (forward) isIncoming else !isIncoming
                // 预热帧里入场页要**画在屏上**才不会被渲染器跳过，所以它得在最上层
                // （返回方向本来是旧页在上，会把它整个盖住）。
                val warmOnTop = warming && isIncoming
                val idle = !running && !warming
                // 这一页的快照图层：预热帧里把内容录进来，随后拍成硬件位图
                val snapshotLayer = rememberGraphicsLayer()
                SideEffect { snapshotLayers[dest] = snapshotLayer }
                // 空闲时目标页必须在最上层：下面的常驻页虽然不画，命中测试还在
                // （不自上而下先吃掉事件，就会点到看不见的那一页上）。
                val depth = when {
                    warmOnTop -> 2f
                    idle -> if (isIncoming) 1f else 0f
                    onTop -> 1f
                    else -> 0f
                }
                // 测量耗时打点（`apk-m278`）：**放在最内层**，量的是这一页内容的一整趟测量。
                //
                // 为什么不放到最外层：`zIndex` 是父数据修饰符，往链子前面插一个布局节点有可能
                // 让叠放次序失效 —— 测量包不该带这种风险。
                // 为什么量 measure 而不只量组合：trace 里 `Compose:recompose` 是
                // `AndroidOwner:measureAndLayout` 的**子项**，也就是 `LazyColumn` 在测量期做的
                // 子组合 —— 那 27ms 根本不在"页面函数体"里，只有测量这一段量得到。
                val measureWatch = if (PageCostWatch) {
                    Modifier.layout { measurable, constraints ->
                        val startNs = System.nanoTime()
                        val placeable = measurable.measure(constraints)
                        val ms = (System.nanoTime() - startNs) / 1_000_000
                        if (ms >= PageCostWatchMs) {
                            AppLog.i(
                                "frame",
                                "页面布局 ${labelOf(dest)}${if (isIncoming) "" else "(离场)"} ${ms}ms",
                            )
                        }
                        // ⚠️ 不能直接 `return placeable`：`Placeable` **不是** `MeasureResult`
                        // （第一版这么写，CI 报 `actual type is 'Placeable'`）。原样摆放一遍。
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    }
                } else {
                    Modifier
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(depth)
                        .graphicsLayer {
                            val w = size.width
                            // 动画进度**在块里读**：只更新图层，不触发重组（见上面那段注释）。
                            val p = progress.value
                            // 预热帧按 p=0 摆位：新页停在动画的起点（屏外/透明），旧页保持原样。
                            val q = if (warming) 0f else p
                            if (!running && !(warming && isIncoming)) {
                                // 没在转场时一律"原样"：位置 0、不透明。
                                // （不这么写的话，第一帧会拿上一轮残留的 p=1 去算 alpha/位移 → 闪一下空白。）
                                alpha = 1f
                                translationX = 0f
                            } else if (warmOnTop) {
                                // 预热帧：入场页画在**原位**、alpha=1/255（看不见），
                                // 但渲染器必须真的把它光栅化一次 —— 这正是"把加载放进静止期"。
                                alpha = WarmAlpha
                                translationX = 0f
                            } else if (mode == NavAnimation.Fade) {
                                // 减动效：只淡化，不位移
                                alpha = if (isIncoming) q else 1f - q
                                translationX = 0f
                            } else if (isIncoming) {
                                // 进来那页：进 = 从右滑入；返回 = 从左侧 1/4 归位
                                alpha = 1f
                                translationX = if (forward) w * (1f - q) else -w / 4f * (1f - q)
                            } else {
                                // 退场那页：进 = 左移 1/4（视差）；返回 = 整屏向右滑走
                                alpha = 1f
                                translationX = if (forward) -w / 4f * q else w * q
                            }
                        }
                        .drawWithContent {
                            // 只画"屏幕上原来那页 + 已经在动的目标页"。
                            // 常驻的根页**不画**（组合与布局保留）：返回它时零重建，
                            // 平时又不为它花每帧绘制。入场页要等转场真的开始（`running/warming`）
                            // 才画 —— 否则 `target` 刚变、协程还没跑到的那一帧，它会以
                            // "原样"（alpha=1、位移 0）直接盖上去，真机表现就是**闪一下**。
                            if (dest != shown && !(isIncoming && (running || warming || snapshotting))) {
                                return@drawWithContent
                            }
                            val frozen = frozenPages[dest]
                            when {
                                // 有快照：只贴一张硬件位图（纹理合成，不重画页面）
                                frozen != null -> drawImage(
                                    image = frozen,
                                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                                    filterQuality = FilterQuality.None,
                                )
                                // 拍图那一帧：录进自己的图层（同时贴出来），下一帧被拍成位图
                                snapshotting -> {
                                    snapshotLayer.record(size = size.toIntSize()) {
                                        this@drawWithContent.drawContent()
                                    }
                                    drawLayer(snapshotLayer)
                                }
                                else -> drawContent()
                            }
                        }
                        .then(measureWatch),
                ) {
                    // 当前页用实时状态；离场页用它自己那份快照
                    //
                    // 组合耗时打点（`apk-m278`，只记 ≥8ms 的）：页面**函数体**这一层花了多久。
                    // 注意它盖不到列表在测量期做的子组合（那部分在下面的 `measureWatch` 里）。
                    val composeStartNs = if (PageCostWatch) System.nanoTime() else 0L
                    CompositionLocalProvider(
                        LocalPageIsCurrent provides (dest == target),
                        // 转场动画期间 = true：页面骨架据此跳过"每帧重录磨砂"（内容在滑动时不变）
                        LocalPageAnimating provides animatingNow,
                    ) {
                        // 已经拍好快照、而且转场后会被丢掉（不是目标页、也不是常驻的根页）：
                        // 内容整棵不要了。离场页只画快照，扔掉内容既省掉"重建整棵列表"那 29ms，
                        // 也让 `SelectionContainer` 随旧组合销毁（选字手柄/工具栏立刻消失）。
                        val drop = captured.contains(dest) &&
                            dest != target &&
                            dest != Destination.Tabs
                        if (!drop) {
                            content(dest, if (dest == target) state else snapshots[dest] ?: state)
                        }
                    }
                    if (PageCostWatch) {
                        val ms = (System.nanoTime() - composeStartNs) / 1_000_000
                        if (ms >= PageCostWatchMs) {
                            AppLog.i(
                                "frame",
                                "页面组合 ${labelOf(dest)}${if (dest == target) "" else "(离场)"} ${ms}ms",
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── 转场预热 / 慢帧探针的参数（apk-m267）──────────────────────────────────────

/** 预热帧里入场页的不透明度：画在屏上，但看不清（1/255 ≈ 0.4%）。 */
private const val WarmAlpha = 1f / 255f

/** 自适应预热：帧间隔回到这个值以下算"稳了"（120Hz 满帧 8.3ms，留一点余量）。 */
private const val WarmCalmGapMs = 12L

/** 预热至少等几帧：第一帧是组合，第二帧才是"新页真的被光栅化"那一帧。 */
private const val WarmMinFrames = 2

/** 预热最多等几帧：某页一直慢时不能把转场无限推迟。 */
private const val WarmMaxFrames = 6

/** 预热的墙钟上限（从开始预热算）：超了就不再等，宁可让动画承担。 */
private const val WarmBudgetMs = 400L

/** 慢帧阈值：120Hz 一个 vsync 是 8.3ms，超过 9ms 就一定错过了 vsync。 */
private const val SlowFrameNs = 9_000_000L

/**
 * 页面成本打点（`apk-m278`，**只写日志，不改行为**）。
 *
 * 为什么要它：trace 已经量到 `measureAndLayout` 底下 `Compose:recompose` 最坏 27.3ms，
 * 但那个总名分不清两件事 —— ①是**哪一页**，②是页面函数体在重组，还是**列表在测量期做子组合**。
 * 两者的修法完全相反：
 * - 留下那页（tabs）拿到新状态后重排列表 → 该想办法别让整页跟着一个字段变；
 * - 离开那页（聊天）在拆：`LocalPageIsCurrent` 翻成 false 会 `clearFocus` + 按 `key(epoch)`
 *   重建整个消息列表 → 该把这笔挪到转场**之后**（那时屏幕已经滑走，看不见）。
 *
 * 所以组合和测量各量一笔：组合量在 `content(...)` 外层，测量量在内容最内层的 `Modifier.layout`。
 */
// `apk-m287` 起**关掉**：这一轮定位完了（结论见接手卡）。
// release 包实测 `页面布局 chat` 11–19ms、转场 8/8 次 35 帧 / 最长 8ms，不需要再常开。
// 下次要查页面的组合/测量成本，把这里改回 true 即可（日志 tag=frame）。
private const val PageCostWatch = false

/** 超过这个时长才记（120Hz 一个 vsync 8.3ms，低于它的不值得占日志版面）。 */
private const val PageCostWatchMs = 8L

/**
 * 给一段**同步**代码打 trace 段（Perfetto 里能直接看到这一步花了多久）。
 *
 * ⚠️ 不许把 `withFrameNanos` 这类挂起点放进 `block`：`Trace.beginSection` / `endSection`
 * 要求同一线程上严格配对，跨挂起恢复可能落到别的线程，段落会错乱。
 */
private inline fun <T> traced(name: String, block: () -> T): T {
    Trace.beginSection(name)
    try {
        return block()
    } finally {
        Trace.endSection()
    }
}

/**
 * 慢帧探针（**只读，不改行为**，`apk-m267` 起；`apk-m279` 改成聚合输出）。
 *
 * 「最长帧 Xms」只说明有一帧迟到，看不出是谁慢：UI 线程（组合 / 测量 / 绘制命令）还是
 * 渲染线程 / GPU。`FrameMetrics` 的分项正好能分开，于是"该省哪一边"不用再猜。
 *
 * ⚠️ `FrameMetrics` **没有** `UI_DURATION` / `RENDER_DURATION` 这两个常量（第一版写错、
 * CI 直接 `Unresolved reference`）。官方口径是把分项自己加起来：
 * UI 线程 = 未知延迟 + 输入处理 + 动画 + 测量布局 + 绘制命令；渲染线程 = 命令提交 + 交换缓冲。
 * `gpu`（API 31+）单列 —— **它不在 ui/render 里，但算进 total**。
 *
 * ⚠️ 两个坑（2026-12-02 从真机日志里数出来的）：
 * 1. **会装两遍**：`apk-m267` 起用进程级开关兜，可 `onDispose` 会把开关重置，于是真机上
 *    每帧被记两条（778 行慢帧里 361 组是重复），800 条的环一半喂了重复。现在改成
 *    "先摘掉上一份再装"（记住 window + listener），不依赖那个开关。
 * 2. **一条一帧太费**：滚动时每 8ms 就是一条，800 条只够装 8 秒（用户 2026-12-02 就是因此
 *    丢了"进聊天"那几次）。现在按 2 秒窗口聚合成一行，转场与非转场分开。
 *
 * 只统计总时长 ≥ 9ms 的帧（120Hz 一个 vsync 是 8.3ms）。真机没有 logcat，走 `AppLog`（`tag=frame`）。
 */
@Composable
private fun SlowFrameProbe(running: () -> Boolean) {
    val view = LocalView.current
    val window = remember(view) { view.context.findActivity()?.window }
    DisposableEffect(window) {
        if (window == null) {
            AppLog.i("frame", "转场慢帧探针没装上：拿不到 Activity.window")
            return@DisposableEffect onDispose { }
        }
        detachFrameProbe()
        val handler = Handler(Looper.getMainLooper())
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (total >= SlowFrameNs) {
                val anim = metrics.getMetric(FrameMetrics.ANIMATION_DURATION)
                val layout = metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION)
                val draw = metrics.getMetric(FrameMetrics.DRAW_DURATION)
                val ui = metrics.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION) +
                    metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) +
                    anim + layout + draw
                // GPU 从 API 31 才有；它的时间**不在** ui/render 里，但算进 total。
                val gpu = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    metrics.getMetric(FrameMetrics.GPU_DURATION)
                } else {
                    0L
                }
                // 转场/非转场切换时先把另一类结账，免得一段数字挂很久才落盘
                val transition = running()
                if (transition) idleFrames.flush("非转场") else transitionFrames.flush("转场")
                val agg = if (transition) transitionFrames else idleFrames
                agg.add(total, ui, draw, gpu)
                agg.flushIfDue(if (transition) "转场" else "非转场")
            }
        }
        window.addOnFrameMetricsAvailableListener(listener, handler)
        attachedWindow = window
        attachedListener = listener
        onDispose {
            detachFrameProbe()
            transitionFrames.flush("转场")
            idleFrames.flush("非转场")
        }
    }
}

/** 2 秒窗口的慢帧统计：只留聚合值（一条一帧会把 800 条的环吃光）。 */
private class FrameAgg {
    private var frames = 0
    private var totalSum = 0L
    private var totalMax = 0L
    private var uiSum = 0L
    private var uiMax = 0L
    private var drawMax = 0L
    private var gpuSum = 0L
    private var gpuMax = 0L
    private var sinceFlush = SystemClock.elapsedRealtime()

    fun add(total: Long, ui: Long, draw: Long, gpu: Long) {
        frames += 1
        totalSum += total
        if (total > totalMax) totalMax = total
        uiSum += ui
        if (ui > uiMax) uiMax = ui
        if (draw > drawMax) drawMax = draw
        gpuSum += gpu
        if (gpu > gpuMax) gpuMax = gpu
    }

    fun flushIfDue(kind: String) {
        if (SystemClock.elapsedRealtime() - sinceFlush >= FrameAggWindowMs) flush(kind)
    }

    fun flush(kind: String) {
        if (frames == 0) {
            sinceFlush = SystemClock.elapsedRealtime()
            return
        }
        AppLog.i(
            "frame",
            "帧统计 $kind ${frames} 帧：" +
                "total 均${(totalSum / frames).msText()} 最大${totalMax.msText()}" +
                " | ui 均${(uiSum / frames).msText()} 最大${uiMax.msText()}" +
                " | draw 最大${drawMax.msText()}" +
                " | gpu 均${(gpuSum / frames).msText()} 最大${gpuMax.msText()}",
        )
        frames = 0
        totalSum = 0
        totalMax = 0
        uiSum = 0
        uiMax = 0
        drawMax = 0
        gpuSum = 0
        gpuMax = 0
        sinceFlush = SystemClock.elapsedRealtime()
    }
}

/** 聚合窗口：2 秒一行，够看分布又不至于把环吃光。 */
private const val FrameAggWindowMs = 2_000L

private val transitionFrames = FrameAgg()
private val idleFrames = FrameAgg()

/** 已装上的探针（window + listener 一起记，装新的之前先摘旧的）。 */
private var attachedWindow: Window? = null
private var attachedListener: Window.OnFrameMetricsAvailableListener? = null

/** 摘掉上一份探针：真机上出现过装两遍 → 每帧记两条，把 800 条的环吃一半。 */
private fun detachFrameProbe() {
    val w = attachedWindow
    val l = attachedListener
    attachedWindow = null
    attachedListener = null
    if (w != null && l != null) runCatching { w.removeOnFrameMetricsAvailableListener(l) }
}

private fun Long.msText(): String = String.format(java.util.Locale.US, "%.1f", this / 1_000_000.0)

/** 从任意 Context 里找到 Activity（Compose 的 `LocalView.context` 常常是包装过的）。 */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
