package app.tavern

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.tavern.data.log.AppLog
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 列表拉到两端后的**橡皮筋**：继续拖带阻尼跟手，松手弹回去。
 *
 * 算法照 Jetpack Compose 官方 [androidx.compose.foundation.OverscrollEffect] 的做法
 * （`applyToScroll` 接边界剩余位移、`applyToFling` 接剩余速度、弹簧回 0），
 * 我们这版用 `NestedScrollConnection` 实现事件部分，视觉位移单独算：
 *
 * 1. **累计"原始越界量" `raw`**（手指拖出去多少就算多少，不做逐帧阻尼）；
 * 2. 视觉位移 `visual` = 橡皮筋公式 `raw·R·K / (R + K·raw)` —— 越拉越紧、**没有硬墙**；
 * 3. 松手让 `raw` 用弹簧回 0，`visual` 由同一个公式自然跟随。
 *
 * 为什么不再"逐帧乘阻尼 + coerceIn 上限"（旧写法，2026-11-23 换掉）：
 * ① 撞上限就是硬墙，拉到头再松手会"停在最远处"；② 逐帧阻尼和回弹动画互相覆盖，
 * 才有"拉伸后悬停"。现在 raw 可以无限涨、视觉只是渐近，物理上不会再撞墙。
 */
class RubberOverscrollState internal constructor() {
    /** 原始越界量（px）：手指拖出去多少。可正可负。 */
    internal var raw by mutableFloatStateOf(0f)

    /** 当前视觉位移（px），= 橡皮筋公式([raw])。给 [rubberOverscroll] 的 graphicsLayer 用。 */
    internal var visual by mutableFloatStateOf(0f)

    /** 公式里的"参考尺寸"（px）：固定值，**不跟着页面高度变**，这样每页手感一致。 */
    internal var referencePx by mutableFloatStateOf(0f)

    /**
     * [raw] 的上限（px），由"允许的最大视觉位移"反解出来（默认 64dp）。
     *
     * **必须有**：一次快速甩动撞到顶部时，fling 的剩余惯性会整段灌进 [raw] ——
     * 2026-11-23 日志里出现过 `raw=-10658px visual=-1149`（3 米手指行程、328dp 位移），
     * 回弹要倒着走完这 10k 像素，于是内容在**最远处停住几百毫秒**，就是用户说的"悬停"。
     */
    internal var rawLimit: Float = Float.MAX_VALUE

    /**
     * 上一次"累积开始"日志的时间（ms），只为限流。
     *
     * 为什么这条日志必须有：`onPostScroll` 里[非 fling]的累积**不打任何日志**，
     * `applyRaw` 也不打 —— 只有"撞上限"和"回弹 start/结束"会记。于是"橡皮筋被喂了位移、
     * 但没到上限也没回弹"这种情形在日志里完全看不见（2026-11-26 排查"抽搐"时就卡在这）。
     */
    internal var lastAccumLogAt: Long = 0L


    /**
     * 是否是 **fling** 送来的位移（而不是手指拖动）。
     *
     * 这个区分很关键：一次快速甩动撞到顶之后，fling 还会继续送几百毫秒的残余位移；
     * 这段时间只能"吃掉"，不能再累积 [raw]、也不能打断已经开始回弹的动画，
     * 否则内容会被反复按在远端（用户看到的就是"悬停"）。
     */
    internal fun isFling(source: NestedScrollSource): Boolean =
        source == NestedScrollSource.Fling

    /**
     * 这次 fling 的惯性**已经用完**（它把橡皮筋顶到过上限）：此后再送来的位移一律只吃掉。
     *
     * **必须有这个标记，光"在上限那一刻挡一下"不够**（2026-11-23 晚第二次修）：
     * 回弹一启动，下一帧 raw 就离开上限（弹簧 16ms 走掉 7%），上一版的守卫立刻失效 →
     * 落进 `takeOver()` 把刚启动的回弹 cancel 掉 → 再灌满 raw → 再 startSettle……
     * 逐帧循环，整个 fling 期间内容都被按在最远处，用户看到的就是"悬停"。
     *
     * 清标记的地方只有一个：**新的 Drag 位移**（真正的下一根手指）。
     */
    internal var flingEaten: Boolean = false

    /** 正在跑的回弹动画。手指一落就掐掉它，否则新手势会被旧动画拽回去。 */
    internal var settleJob: Job? = null

    /**
     * 代数：每次手指接管 +1。回弹动画写 [raw] 之前核对代数，变了就不写。
     *
     * 为什么光 `cancel()` 不够：动画是每帧回调，`cancel()` 只是标记，
     * 已经排进这一帧的那次回调照样会执行 —— 它会把用户刚拖出来的位移盖回动画轨迹。
     */
    internal var gen: Int = 0

    /** 橡皮筋常数：越小越"硬"。0.6 时约 120dp 手指 → 64dp 位移。 */
    var rubberConstant: Float = 0.6f

    /**
     * 「内容不满一屏」模式下的**锁定方向**：+1 / -1 / 0。
     *
     * 短列表往两边拖都是越界，如果两个方向都累积 raw，就会出现 2026-11-26 的"来回抽搐"。
     * 所以一次手势只认第一次越界的方向：同向才长，反向只把已经拉出来的收回去（最多回到 0）。
     */
    internal var lockSign: Int = 0

    /**
     * 系统「移除动画」开着时：跟手照旧（那是手指直接操纵），但松手**直接归零**，不播回弹弹簧。
     * 见 [rememberReduceMotion]。
     */
    internal var reduceMotion: Boolean = false

    /** 把 [raw] 映射成视觉位移（橡皮筋公式）。 */
    internal fun applyRaw(next: Float) {
        raw = next
        val r = abs(next)
        val ref = if (referencePx > 0f) referencePx else 1f
        val k = rubberConstant
        val eased = (r * ref * k) / (ref + k * r)
        visual = if (next < 0f) -eased else eased
    }
}

@Composable
fun rememberRubberOverscroll(): RubberOverscrollState = remember { RubberOverscrollState() }

@Composable
fun Modifier.rubberOverscroll(
    state: RubberOverscrollState,
    reduceMotion: Boolean = rememberReduceMotion(),
    /**
     * 这个可滚面**现在有没有得滚**（内容够不够长）。默认恒 true = 老行为。
     *
     * 为什么要这个开关（用户 2026-11-26 报的"列表不够一屏时来回抽搐"）：
     * 内容短到不用滚时，往**任何**方向拖都是"越界" —— 于是拉一下弹回去、再拉再弹，
     * 手指还在屏幕上，观感就是整个列表在两头上抖。真机上日志能看出来：同一时间窗里
     * `fling 撞上限 raw=±444` 两个方向交替出现（有滚动距离时只可能撞一头）。
     * 没得滚就**吃掉位移但不产生拉伸**（不吞掉的话会交给系统的 stretch overscroll，一样抖）。
     */
    scrollable: () -> Boolean = { true },
    /**
     * 内容不满一屏时**仍允许橡皮筋**（聊天页，2026-11-30 用户要求加回来）。
     *
     * 短列表两边都越界，所以这里用"一次手势只锁一个方向"的规则：同向继续拉长，
     * 反向只把拉出来的收回去（回到 0 就停），不会在两头之间来回抽。
     * 惯性（fling）在短内容里一律不吃、不累积，只负责把已有位移弹回去。
     */
    allowWhenNotScrollable: Boolean = false,
): Modifier {
    val density = LocalDensity.current
    // 用 rememberUpdatedState 而不是把它塞进 `remember` 的 key：调用方每次都传新 lambda，
    // 塞进 key 会让 nestedScroll 连接每帧重建（手势中途被换掉 = 掉一笔位移）。
    val scrollableNow by rememberUpdatedState(scrollable)
    val allowShortNow by rememberUpdatedState(allowWhenNotScrollable)
    state.reduceMotion = reduceMotion
    // 参考尺寸固定 400dp：不随页面高度变，保证"每页拉到头距离一样"
    val referencePx = with(density) { 400.dp.toPx() }
    state.referencePx = referencePx
    // 由"允许的最大视觉位移"反解 raw 上限：visual = r·R·K/(R+K·r)  →  r = V·R/(K·(R−V))
    val maxVisualPx = with(density) { 64.dp.toPx() }
    state.rawLimit = maxVisualPx * referencePx /
        (state.rubberConstant * (referencePx - maxVisualPx)).coerceAtLeast(1f)
    val scope = rememberCoroutineScope()

    val connection = remember(state, referencePx, scope) {
        object : NestedScrollConnection {

            /** 手指一上来就先夺权：把还在跑的回弹动画停掉。 */
            private fun takeOver() {
                val running = state.settleJob?.isActive == true
                state.gen++
                state.settleJob?.cancel()
                state.settleJob = null
                if (running) AppLog.i("rubber", "回弹被打断 raw=${state.raw.roundToInt()}")
            }

            /** 开始回弹：把 raw 弹回 0（视觉位移按公式跟着走）。 */
            private fun startSettle(initialVelocity: Float = 0f) {
                if (state.raw == 0f) return
                // 系统「移除动画」：不做回弹动画，位移立刻归零（跟手阶段不受影响）
                if (state.reduceMotion) {
                    state.applyRaw(0f)
                    state.lockSign = 0
                    return
                }
                val gen = state.gen
                val start = state.raw
                AppLog.i(
                    "rubber",
                    "回弹 start raw=${start.roundToInt()} px visual=${state.visual.roundToInt()}",
                )
                state.settleJob = scope.launch {
                    animate(
                        initialValue = start,
                        targetValue = 0f,
                        // 只接"往回收"的速度：朝外的速度会让它松手后继续往外撑，
                        // 远端停住再回来 —— 那就是"拉伸后悬停"（2026-11-23）。
                        initialVelocity = if (start * initialVelocity < 0f) initialVelocity else 0f,
                        // 临界阻尼 + 较硬的弹簧：从静止起步也不会拖（旧值 380 时尾巴长）。
                        animationSpec = spring(dampingRatio = 1.0f, stiffness = 700f),
                    ) { value, _ ->
                        if (state.gen == gen) state.applyRaw(value)
                    }
                    if (state.gen == gen) {
                        AppLog.i("rubber", "回弹结束 visual=${state.visual.roundToInt()}")
                    }
                }
            }

            /** 往回拖时先把橡皮筋收回去，再让列表正常滚。 */
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // 没得滚：默认不接管、不拉伸（位移由 onPostScroll 吃掉）；
                // 聊天页允许短列表回弹时，只接管"往回拖"的那一半，把拉伸收回去。
                if (!scrollableNow()) {
                    if (!allowShortNow || state.isFling(source)) return Offset.Zero
                    val current = state.raw
                    if (current == 0f || available.y == 0f) return Offset.Zero
                    if (current * available.y < 0f) {
                        takeOver()
                        val next = current + available.y
                        if (next * current <= 0f) {
                            state.applyRaw(0f)
                            state.lockSign = 0
                        } else {
                            state.applyRaw(next)
                        }
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }
                // fling 不接管：它送来的位移由 onPostScroll 吃掉，绝不能让动画被反复掐死
                if (state.isFling(source)) return Offset.Zero
                takeOver()
                state.flingEaten = false
                val current = state.raw
                if (current == 0f || available.y == 0f) return Offset.Zero
                if (current > 0f && available.y < 0f) {
                    val consumed = maxOf(-current, available.y)
                    state.applyRaw(current + consumed)
                    return Offset(0f, consumed)
                }
                if (current < 0f && available.y > 0f) {
                    val consumed = minOf(-current, available.y)
                    state.applyRaw(current + consumed)
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            /** 列表滚不动了：剩下的滚动量累积成原始越界量（视觉由公式决定，不做逐帧阻尼）。 */
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y == 0f) return Offset.Zero
                // 没得滚：默认**吃掉**这笔位移但不动画（返回 available = 全消费）。
                // 不能返回 Zero —— 那样会落到系统的 stretch overscroll 上，短列表照样抖。
                if (!scrollableNow()) {
                    if (!allowShortNow) {
                        state.flingEaten = false
                        return Offset(0f, available.y)
                    }
                    // 聊天页的短内容：允许拉，但一次手势只认一个方向（否则两头交替 = 抽搐）。
                    if (state.isFling(source)) {
                        state.flingEaten = false
                        takeOver()
                        startSettle()
                        return Offset(0f, available.y)
                    }
                    takeOver()
                    val dir = if (available.y > 0f) 1 else -1
                    if (state.raw == 0f || state.lockSign == 0) state.lockSign = dir
                    val next = state.raw + available.y
                    if (dir == state.lockSign) {
                        if (abs(next) >= state.rawLimit) {
                            state.applyRaw(if (next < 0f) -state.rawLimit else state.rawLimit)
                            state.lockSign = 0
                            startSettle()
                        } else {
                            state.applyRaw(next)
                        }
                    } else {
                        // 反方向：只把拉出来的收回去，不往另一头长
                        if (next * state.lockSign <= 0f) {
                            state.applyRaw(0f)
                            state.lockSign = 0
                        } else {
                            state.applyRaw(next)
                        }
                    }
                    return Offset(0f, available.y)
                }
                val fromFling = state.isFling(source)
                val limit = state.rawLimit
                if (fromFling) {
                    // 惯性已经用完这一次 fling：剩下的位移只吃掉。
                    // 不累积（否则 raw 被灌到上万像素）、不 takeOver（否则回弹被反复重置）、
                    // 也不碰 rawLimit 的判断 —— 判据是"这次 fling"，不是"raw 现在恰好在上限"。
                    if (state.flingEaten) return Offset(0f, available.y)
                    if (abs(state.raw) >= limit - 0.5f) {
                        takeOver()   // 先把可能还在跑的回弹掐掉，再从这里重新起一条
                        state.flingEaten = true
                        AppLog.i("rubber", "fling 撞上限，残余惯性丢弃 raw=${state.raw.roundToInt()}")
                        startSettle()
                        return Offset(0f, available.y)
                    }
                } else {
                    state.flingEaten = false
                }
                takeOver()
                // 从 0 开始累积 = 这一笔越界量的来源值得记一笔：手指拖的，还是程序喂的
                //（程序喂的看同时段有没有 `tag=scroll 补偿 …`）。500ms 限流。
                if (state.raw == 0f) {
                    val now = System.currentTimeMillis()
                    if (now - state.lastAccumLogAt >= 500L) {
                        state.lastAccumLogAt = now
                        AppLog.i("rubber", "开始累积 available=${available.y.roundToInt()}px 来源=${if (fromFling) "fling" else "拖/程序"}")
                    }
                }
                val next = state.raw + available.y
                if (abs(next) >= limit) {
                    state.applyRaw(if (next < 0f) -limit else limit)
                    // **fling 一撞到上限就立刻回弹**，不等它自己跑完 —— 等 fling 结束（几百毫秒）
                    // 才回弹，内容就在远端干等着，那就是"悬停"。
                    if (fromFling) {
                        state.flingEaten = true
                        AppLog.i("rubber", "fling 撞上限，残余惯性丢弃 raw=${state.raw.roundToInt()}")
                        startSettle()
                    }
                } else {
                    state.applyRaw(next)
                }
                // 报告"全部吃掉"：这一层由我们独占，系统的 overscroll 拉伸不再叠一层
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!scrollableNow()) {
                    // 短内容里惯性一律吃掉；但如果已经有拉伸，要负责把它弹回去
                    if (allowShortNow && state.raw != 0f) startSettle(available.y)
                    return available
                }
                if (state.raw == 0f) return Velocity.Zero
                takeOver()
                startSettle(available.y)
                return available
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (state.raw != 0f && state.settleJob?.isActive != true) {
                    takeOver()
                    startSettle(available.y)
                }
                return Velocity.Zero
            }
        }
    }

    // ⚠️ `clipToBounds()` 必须在 graphicsLayer **外层**（写在前面）：橡皮筋的位移是绘制量，
    // 不裁的话内容会被画到自己槽位外面去 —— 典型症状是"往上拖到头，内容盖住上面的 Tab 栏"
    // （2026-11-25 用户在角色卡详情页报的：日志里同一时间窗 `rubber 回弹 start raw=-444
    // visual=-224`，即内容被画高了 81dp，而 Tab 栏只有 48dp 高）。
    // 裁在自己槽位上不会削弱橡皮筋观感：拉出来的仍是"槽位内露出空隙"，只是不再溢出到邻居身上。
    return this
        .clipToBounds()
        .nestedScroll(connection)
        .graphicsLayer { translationY = state.visual }
}
