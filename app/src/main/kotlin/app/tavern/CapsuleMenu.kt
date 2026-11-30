package app.tavern

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.tavern.data.log.AppLog
import kotlin.math.roundToInt

/**
 * 胶囊点开的**液态玻璃菜单**（需求批 E 的原型）。
 *
 * 为什么不用 `DropdownMenu`：它是**独立窗口**，采不到页面的内容层 —— 画出来只能是纯色板，
 * 做不了真玻璃。所以自研一个宿主：页面只 `menu.show(anchor, items)`，由骨架（`TabsRoot` /
 * `GlassDetailScaffold`）在**录图层之外**画出来（和动作单、确认框同一档），才采得到磨砂底片。
 *
 * 交互：点空白关掉；选一项先关再执行（和系统菜单一致）。
 * 位置：贴着锚点（那个胶囊）的**右下角**往左下长 —— 右上角的菜单本来就从那里长出来。
 */
class CapsuleMenuController {
    internal var spec: CapsuleMenuSpec? by mutableStateOf(null)
        private set

    /** 正在收回：`spec` 还留着（面板要缩回胶囊），但逻辑上已经关了。 */
    internal var closing by mutableStateOf(false)
        private set

    /**
     * 菜单开着没有。页头拿它让**锚点胶囊整颗淡出**（只透明、不参与布局）：菜单的第一帧就是
     * 同一颗圆、同一档材质，交接期间圆不该还留在原地（2026-12-01 回执第 7 条）。
     */
    val isOpen: Boolean get() = spec != null

    /** 收回动画进行中：页头据此把胶囊**淡回来**，等面板缩到圆的大小时正好接上。 */
    val isClosing: Boolean get() = closing

    /**
     * 有没有宿主。没接上时 `show()` 什么都不画 —— 这是本模块最容易静默失败的地方
     * （页面在骨架**之前**读 CompositionLocal 就会拿到这种孤儿实例），所以留一行日志。
     */
    internal var attached = false

    fun show(anchor: Rect, items: List<CapsuleMenuItem>) {
        if (!attached) AppLog.w("ui", "胶囊菜单请求没有宿主")
        // 锚点为空 = 页头还没把"那颗圆"量进来（或该页没接 LocalCapsuleAnchor）。
        // 宿主拿到零矩形会什么都不画 —— 留一行，否则真机上就是"点了没反应"。
        if (anchor.width <= 0f) AppLog.w("ui", "胶囊菜单锚点是空的（页头没量到动作圆）")
        closing = false
        spec = CapsuleMenuSpec(anchor, items)
    }

    /**
     * 开始收回：面板先动画缩回胶囊，缩完由宿主调 [finishDismiss] 真正关掉。
     * 已经关了/正在收的直接忽略（遮罩和条目点击都会走到这里）。
     */
    fun dismiss() {
        if (spec != null) closing = true
    }

    /** 收回动画结束：这时才把 spec 清掉，宿主随之退场。 */
    internal fun finishDismiss() {
        closing = false
        spec = null
    }
}

/** 菜单里的一项。 */
class CapsuleMenuItem(val label: String, val onClick: () -> Unit)

internal data class CapsuleMenuSpec(val anchor: Rect, val items: List<CapsuleMenuItem>)

/** 页面骨架提供给内容区的控制器；没有宿主时 `show()` 只是不会画出来。 */
val LocalCapsuleMenu = staticCompositionLocalOf { CapsuleMenuController() }

/**
 * 页头动作胶囊（那颗 40dp 玻璃圆）在窗口里的矩形：菜单形变的**起点**。
 *
 * 页面自己拿不到它：圆是页头画的 `GlassSurface`，页面里的 `CapsuleIcon` 只是圆里面的图标盒；
 * 而且 `boundsInWindow()` 会把按压缩放（1.25 倍）算进包围盒。所以由 `DetailHeader` 在缩放层
 * **外面**量好（`positionInWindow` + 布局尺寸）再提供进来。默认 `Rect.Zero` = 该页没有菜单宿主。
 */
val LocalCapsuleAnchor = staticCompositionLocalOf { Rect.Zero }

/**
 * 菜单宿主。**只能在骨架的浮层里调用**（录图层之外），否则玻璃会采到自己。
 *
 * @param frost 该页录的磨砂底片（和动作单同一个）
 * @param contentOrigin 内容层的窗口坐标原点（玻璃按窗口坐标采样）
 */
@Composable
fun GlassCapsuleMenuHost(
    controller: CapsuleMenuController,
    frost: GraphicsLayer?,
    contentOrigin: () -> Offset,
    glass: Boolean,
) {
    val spec = controller.spec ?: return
    val density = LocalDensity.current
    val menuWidth = 208.dp
    val widthPx = with(density) { menuWidth.toPx() }
    val origin = contentOrigin()
    // 收回阶段：面板要缩回去，但 `spec` 还留着；条目不再接受点击。
    val closing = controller.isClosing

    // 起点 = 页头那颗玻璃圆本身（窗口坐标 → 宿主坐标）。尺寸是**布局尺寸**：按压放大
    // 是 GlassSurface 自己节点上的 graphicsLayer，借不到这里来，所以起点稳定。
    val startLeftPx = spec.anchor.left - origin.x
    val startTopPx = spec.anchor.top - origin.y
    val startWidthPx = spec.anchor.width
    val startHeightPx = spec.anchor.height

    // 终点 = 菜单面板：**顶边与胶囊圆的上顶点相切**（用户 2026-12-01 定"走 C"）、右对齐到圆的右沿。
    // 行高固定，高度算出来，第一帧就同时知道起止。
    val rowHeightPx = with(density) { MenuRowHeight.toPx() }
    val paddingPx = with(density) { 6.dp.toPx() }
    val targetWidthPx = widthPx
    val targetHeightPx = rowHeightPx * spec.items.size + paddingPx * 2
    val targetLeftPx = spec.anchor.right - origin.x - widthPx
    // 顶边 = 圆的顶边，全程不动：形变只有"向左展开 + 向下长高"，上边框一直咬在原位。
    val targetTopPx = spec.anchor.top - origin.y

    // 形变 = **改布局尺寸 + 改圆角**（不是非等比缩放）。
    // 缩放做不出"第一帧是正圆"：面板 208×138，起点要 40×40，x/y 缩放比不同，同一个半径会被
    // 拉成椭圆，而着色器只吃一个半径（`cornerRadiusOf` 取 x）。改尺寸时半径 = 高/2，第一帧
    // 就是 40dp 正圆；终点收到 Radius.card，和现有菜单一致。
    // 代价：玻璃面每帧按新尺寸/形状重建一次（`GlassSurface` 的 remember 拿它们当 key）。
    // 真机日志里这种重建没有一次 ≥8ms，换几何正确值得。
    val morph = remember(spec) { Animatable(0f) }
    val frames = remember(spec) { intArrayOf(0) }
    LaunchedEffect(spec, closing) {
        if (closing) {
            // 收回：面板缩回胶囊；缩完才让 spec 清掉，宿主随之退场。
            AppLog.i("ui", "胶囊菜单收回 ${Motion.MorphRetract}ms")
            morph.animateTo(0f, tween(Motion.MorphRetract, easing = Motion.Decelerate))
            controller.finishDismiss()
            return@LaunchedEffect
        }
        AppLog.i(
            "ui",
            "胶囊菜单形变 起点=(${startLeftPx.roundToInt()},${startTopPx.roundToInt()} " +
                "${startWidthPx.roundToInt()}x${startHeightPx.roundToInt()}) " +
                "终点=(${targetLeftPx.roundToInt()},${targetTopPx.roundToInt()} " +
                "${targetWidthPx.roundToInt()}x${targetHeightPx.roundToInt()}) ${Motion.Morph}ms",
        )
        // 诊断（2026-12-01）：面板外那圈"更大的板"到底是谁 —— 这一版把投影关掉了。
        // 日志同时给出两个候选宽度，真机复验时对一眼就能定：
        // 外侧还剩约 padPx 的边 → 不是投影（是玻璃的模糊外扩）；一点边都没有 → 就是投影。
        AppLog.i(
            "ui",
            "胶囊菜单 面板=${targetWidthPx.roundToInt()}x${targetHeightPx.roundToInt()} " +
                "玻璃外扩=${with(density) { GlassBlur.roundToPx() }}px " +
                "投影=关（原先 ${with(density) { ShadowBlur.roundToPx() }}px/" +
                "${(ShadowAlpha * 100).roundToInt()}%）",
        )
        morph.animateTo(1f, tween(Motion.Morph, easing = Motion.MorphCurve))
        // 记帧数：真机上"没看到形变"要能区分"根本没播"和"掉帧只剩终态"
        AppLog.i("ui", "胶囊菜单形变 完成 帧=${frames[0]}")
    }
    SideEffect { frames[0] += 1 }

    val p = morph.value
    fun lerp(from: Float, to: Float): Float = from + (to - from) * p

    val leftPx = lerp(startLeftPx, targetLeftPx)
    // 顶边不插值（= 圆的上顶点），只有宽度/高度/左沿在变
    val topPx = targetTopPx
    val panelWidthPx = lerp(startWidthPx, targetWidthPx)
    val panelHeightPx = lerp(startHeightPx, targetHeightPx)
    // 圆角从"胶囊的圆"（高的一半）过渡到菜单的卡片圆角
    val radiusDp = lerp(startHeightPx / 2f, with(density) { Radius.card.toPx() }) / density.density
    // 正文晚一点出现：前 35% 只看到面在长，避免字在胶囊大小里挤成一团
    val contentAlpha = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)
    // 材质交接：面板**始终用胶囊的 Default 档**，面浓度靠底色叠加随形变升上来 ——
    // 叠 `surface × a` 与提高 faceWhite 是同一件事（着色器里 `mix(面, uTint, uTint.a)`），
    // a = (菜单 0.60 − 胶囊 0.22) / (1 − 0.22) 时终点就等于原来的菜单面。
    // 为什么不直接换 spec：LiquidGlass.kt 写明"必须是同一个实例"（liquid 是着色器 remember 的 key），
    // 每帧新建 data class = 每帧重建着色器；用 tint 做渐变，spec 全程是共享的 Default。
    val faceAlpha = lerp(0f, MenuFaceOverlayAlpha)

    Box(Modifier.fillMaxSize()) {
        // 遮罩：只负责"点空白关掉"，不压暗（一片灰罩会把玻璃的观感全毁掉）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { controller.dismiss() },
        )
        if (startWidthPx > 0f) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(leftPx.roundToInt(), topPx.roundToInt()) }
                    .size(with(density) { panelWidthPx.toDp() }, with(density) { panelHeightPx.toDp() }),
            ) {
                GlassSurface(
                    frost = frost,
                    contentOrigin = contentOrigin,
                    glass = glass,
                    shape = RoundedCornerShape(radiusDp.dp),
                    // **不要投影**（2026-12-01）：14dp/10% 的投影贴着面板，最暗处正好落在面板边缘，
                    // 眼睛读成"玻璃背后还有一块更大的板"，于是画在面板边上的亮线显得内缩
                    // （用户两轮都指出"高光圈在内部"）。动作单早就是 shadow = false，观感没问题；
                    // 菜单和它一样靠"玻璃面 + 亮线"分层。
                    shadow = false,
                    // 起点与胶囊同一个档（Default），面浓度由 fillColor 按 p 补到菜单那一档
                    // （0.60）：第一帧材质完全一致，不会"啪"一下换面。
                    liquid = LiquidGlassSpec.Default,
                    fillColor = MaterialTheme.colorScheme.surface.copy(alpha = faceAlpha),
                ) {
                    // 形变期间面板比内容小：内容按最终尺寸排好、**裁在面板里**，字从顶部卷出来。
                    // GlassSurface 的内容槽不裁剪，少这一层行会画到面板外面。
                    Box(Modifier.fillMaxSize().clipToBounds()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            spec.items.forEach { item ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(MenuRowHeight)
                                        .graphicsLayer { alpha = contentAlpha }
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            // 收回动画期间不再接受条目点击（遮罩还在，也不会点到页面）
                                            enabled = !closing,
                                        ) {
                                            controller.dismiss()
                                            item.onClick()
                                        }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Text(
                                        item.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 菜单条目行高：目标高度按它**算出来**，形变第一帧才不会先闪一下终态。 */
private val MenuRowHeight = 42.dp

/**
 * 把"菜单面浓度（`LiquidGlassSpec.Menu`）比胶囊默认档多出来的那部分"换算成底色叠加 alpha：
 * `1 − (1 − 0.22)(1 − a) = 0.60` → `a ≈ 0.487`。
 *
 * 直接写 0.487 会在有人调 faceWhite 时失效，所以从两个档位现算。
 */
private val MenuFaceOverlayAlpha: Float =
    (LiquidGlassSpec.Menu.faceWhite - LiquidGlassSpec.Default.faceWhite) /
        (1f - LiquidGlassSpec.Default.faceWhite)
