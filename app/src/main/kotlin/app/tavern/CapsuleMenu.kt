package app.tavern

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.tavern.data.log.AppLog
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 胶囊 ⇄ 菜单的**同一个**液态玻璃节点（2026-12-01 重做）。
 *
 * ## 为什么推倒重来
 *
 * 上一版是**两个节点**：页头一颗 40dp 玻璃圆（`DetailHeader` 画），菜单宿主再画一块
 * 独立的面板（`GlassCapsuleMenuHost` 画），两者靠"圆淡出 + 面板从 p=0 长大"拼接。
 * 于是任何一帧都可能：两层玻璃同时存在（双 rim、双投影）、或者两层都不在（闪一下）；
 * 图标属于页头那颗圆，面板里没有图标 → 屏幕上会短暂剩一颗空白玻璃圆。
 * 这类问题**不是参数没调好**，是"存在两个表面"的必然结果。
 *
 * ## 现在的规则（不要破坏）
 *
 * 用户点的那颗按钮，和长出来的那块面板，**永远是同一个 `GlassSurface` 节点**：
 *
 * - 尺寸 / 位置 / 圆角 / 面浓度 / 投影 全部由**一个** `p: 0→1` 驱动；
 * - 收回 = 同一个节点缩回 40dp，然后才把菜单项清掉 —— 没有"淡出淡入"的交接；
 * - 圆角必须**改布局尺寸**来变，不能缩放图层：着色器按布局尺寸算 SDF
 *   （`uNodeSize`/`uShapeSize`/`uRadius`），缩放会把 rim 宽度、折射带、圆角一起拉伸；
 * - 一切内容（图标 / 三个条目）都在这个节点**里面**，因此不会出现"两块板叠在一起"。
 *
 * 几何（用户 2026-12-01 定）：右沿与顶边钉在按钮上，只向左、向下长。
 */

/** 页面骨架提供给内容区的控制器；没有宿主时 `open()` 只是不会画出来。 */
val LocalCapsuleMenu = staticCompositionLocalOf { CapsuleMenuController() }

/** 菜单里的一项。 */
class CapsuleMenuItem(val label: String, val onClick: () -> Unit)

class CapsuleMenuController {
    /** 菜单项；`null` = 收着（此时那颗节点就是按钮本身）。 */
    internal var items: List<CapsuleMenuItem>? by mutableStateOf(null)
        private set

    /**
     * 页头那个 **空槽**（动作按钮的布局位置与尺寸）在窗口里的矩形。
     *
     * 由 `DetailHeader` 写进来：页头只留位置、不画东西，胶囊由 [CapsuleMorphHost] 画在
     * 同一个位置 —— 这样"按钮"和"菜单"才能是同一个节点。
     */
    internal var anchor: Rect by mutableStateOf(Rect.Zero)

    /** 正在收回：`items` 还留着（面板要缩回按钮），但逻辑上已经关了。 */
    internal var closing by mutableStateOf(false)
        private set

    val isOpen: Boolean get() = items != null

    val isClosing: Boolean get() = closing

    /**
     * 有没有宿主。没接上时 `open()` 什么都不画 —— 这是本模块最容易静默失败的地方
     * （页面在骨架**之前**读 CompositionLocal 就会拿到这种孤儿实例），所以留一行日志。
     */
    internal var attached = false

    fun open(items: List<CapsuleMenuItem>) {
        if (!attached) {
            AppLog.w("ui", "胶囊菜单请求没有宿主")
            return
        }
        // 锚点为空 = 页头那个空槽还没量到（或这页没接动作）。宿主拿到零矩形会什么都不画。
        if (anchor.width <= 0f) {
            AppLog.w("ui", "胶囊菜单锚点是空的（页头动作空槽还没量到）")
            return
        }
        closing = false
        this.items = items
    }

    /** 点空白 / 选了一项：面板缩回按钮，缩完由宿主调 [finishClose] 真正清掉。 */
    fun close() {
        if (items != null) closing = true
    }

    internal fun finishClose() {
        closing = false
        items = null
    }
}

/**
 * 胶囊 ⇄ 菜单的宿主。**只能在骨架的浮层里调用**（录图层之外），否则玻璃会采到自己。
 *
 * @param actions 页头动作区的内容（那颗 ⋮ 图标；点击里调 `LocalCapsuleMenu.current.open(items)`）。
 *   它画在节点**里面**，所以图标符号和菜单是同一块玻璃上的两层内容。
 */
@Composable
fun CapsuleMorphHost(
    controller: CapsuleMenuController,
    actions: (@Composable () -> Unit)?,
    frost: GraphicsLayer?,
    contentOrigin: () -> Offset,
    glass: Boolean,
) {
    val anchor = controller.anchor
    // 这页没有动作、或页头还没量到空槽：没有胶囊可画（也不占任何触摸区域）。
    if (actions == null || anchor.width <= 0f) return

    val items = controller.items
    val closing = controller.isClosing
    val density = LocalDensity.current
    val origin = contentOrigin()

    // 玻璃模糊外扩的像素值（诊断日志要用，也决定"上层"比面板大多少）
    val padPx = with(density) { GlassBlur.roundToPx() }

    // 起点 = 页头那个空槽本身（布局尺寸，不含按压缩放 —— 缩放挂在 GlassSurface 自己的节点上）。
    val startLeft = anchor.left - origin.x
    val startTop = anchor.top - origin.y
    val startW = anchor.width
    val startH = anchor.height

    // 终点 = 菜单面板。右沿 / 顶边钉住按钮，只向左、向下长。
    val targetW = with(density) { MenuWidth.toPx() }
    val targetH = with(density) { (MenuRowHeight * (items?.size ?: 0) + MenuPanelPadding * 2).toPx() }
    val targetLeft = anchor.right - origin.x - targetW
    val targetTop = anchor.top - origin.y

    // 唯一的动画量：0 = 就是那颗按钮，1 = 就是菜单面板。
    val p = remember { Animatable(0f) }
    val frames = remember { intArrayOf(0) }
    LaunchedEffect(items, closing) {
        val target = if (items != null && !closing) 1f else 0f
        if (p.value == target) {
            // 首帧（收着）或收回刚落地：收回落地时才是真正"菜单关了"的那一帧。
            if (target == 0f && items != null) controller.finishClose()
            return@LaunchedEffect
        }
        val opening = target == 1f
        val ms = if (opening) Motion.Morph else Motion.MorphRetract
        val spec = tween<Float>(
            ms,
            easing = if (opening) Motion.MorphCurve else Motion.Decelerate,
        )
        if (opening) {
            AppLog.i(
                "ui",
                "胶囊菜单形变 起点=(${startLeft.roundToInt()},${startTop.roundToInt()} " +
                    "${startW.roundToInt()}x${startH.roundToInt()}) " +
                    "终点=(${targetLeft.roundToInt()},${targetTop.roundToInt()} " +
                    "${targetW.roundToInt()}x${targetH.roundToInt()}) ${ms}ms " +
                    "节点=同一个 投影=跟随",
            )
        } else {
            AppLog.i("ui", "胶囊菜单收回 ${ms}ms")
        }
        // 真帧计数：`SideEffect` 数的是重组次数（约两倍），拿它当"帧"会误导排障。
        frames[0] = 0
        val started = System.currentTimeMillis()
        val ticker = launch {
            while (true) {
                withFrameNanos { }
                frames[0] += 1
            }
        }
        // TODO(诊断包 apk-m261)：半程打一行宿主真实几何，和 `glass 着色器几何` 对齐时间轴，
        // 好判断"着色器有没有跟着面板长"。下一版删掉。
        val probe = launch {
            while (true) {
                withFrameNanos { }
                val q = p.value
                if (q >= 0.5f) {
                    val l = startLeft + (targetLeft - startLeft) * q
                    val tp = startTop + (targetTop - startTop) * q
                    val ww = startW + (targetW - startW) * q
                    val hh = startH + (targetH - startH) * q
                    AppLog.i(
                        "ui",
                        "胶囊菜单 诊断 半程 p=$q 节点=(${l.roundToInt()},${tp.roundToInt()} " +
                            "${ww.roundToInt()}x${hh.roundToInt()}) 上层=${ww.roundToInt() + padPx * 2}" +
                            "x${hh.roundToInt() + padPx * 2}",
                    )
                    break
                }
            }
        }
        p.animateTo(target, spec)
        ticker.cancel()
        probe.cancel()
        val elapsed = System.currentTimeMillis() - started
        if (opening) {
            AppLog.i("ui", "胶囊菜单形变 完成 帧=${frames[0]} 实耗=${elapsed}ms")
        } else {
            AppLog.i("ui", "胶囊菜单收回 完成 帧=${frames[0]} 实耗=${elapsed}ms")
            controller.finishClose()
        }
    }

    val pv = p.value
    val left = startLeft + (targetLeft - startLeft) * pv
    val top = startTop + (targetTop - startTop) * pv
    val w = startW + (targetW - startW) * pv
    val h = startH + (targetH - startH) * pv
    // 圆角：按钮时是正圆（高的一半），终点是卡片圆角。同一个半径字段，形状连续。
    val endRadiusPx = with(density) { Radius.card.toPx() }
    val radiusDp = (startH / 2f + (endRadiusPx - startH / 2f) * pv) / density.density
    // 图标先走（前 25%），条目后到（35% 之后淡入）：不重叠、也不在薄荷里挤成一团。
    val iconAlpha = (1f - pv / 0.25f).coerceIn(0f, 1f)
    val rowsAlpha = ((pv - 0.35f) / 0.65f).coerceIn(0f, 1f)
    // 面浓度：按钮是 Default（0.22），菜单是 0.60 —— 用 tint 叠出来（等价于 faceWhite 0.22→0.60），
    // 全程共用同一个 `Default` 实例，绝不每帧新建 spec（那会每帧重建着色器）。
    val faceAlpha = MenuFaceOverlayAlpha * pv

    val actionPress = remember { MutableInteractionSource() }

    Box(Modifier.fillMaxSize()) {
        // 遮罩：只负责"点空白收起"，不压暗（灰罩会把玻璃观感全毁掉）。
        // **只在菜单存在时**才有这块：收起状态下它会把整页的点击全吃掉。
        if (items != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { controller.close() },
            )
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                .size(with(density) { w.toDp() }, with(density) { h.toDp() }),
        ) {
            GlassSurface(
                frost = frost,
                contentOrigin = contentOrigin,
                glass = glass,
                shape = RoundedCornerShape(radiusDp.dp),
                // 投影**不关**，也不做开关：它画在 `matchParentSize` 上、圆角从 shape 里读，
                // 所以面板每帧长多少，影子就跟着变多少（用户 2026-12-01：阴影要跟着一起变形）。
                shadow = true,
                // 起点与胶囊同一个档（Default），面浓度由 fillColor 按 p 补到菜单那一档（0.60）。
                liquid = LiquidGlassSpec.Default,
                fillColor = MaterialTheme.colorScheme.surface.copy(alpha = faceAlpha),
                interactionSource = actionPress,
            ) {
                // 形变期间面板比内容小：内容按最终尺寸排好、裁在面板里。
                Box(Modifier.fillMaxSize().clipToBounds()) {
                    // 图标层：贴在右上角（= 按钮原本的位置），随 p 淡出并微微收小。
                    Box(
                        modifier = Modifier
                            .size(with(density) { startW.toDp() }, with(density) { startH.toDp() })
                            .align(Alignment.TopEnd)
                            .graphicsLayer {
                                alpha = iconAlpha
                                val s = if (iconAlpha <= 0.01f) 1f else 1f - 0.1f * pv
                                scaleX = s
                                scaleY = s
                            }
                            // TODO(诊断包 apk-m261)：确认那圈蓝环是不是图标层 —— 下一版删掉。
                            .drawBehind { drawRect(color = Color.Magenta, style = Stroke(3f)) },
                    ) {
                        // 和页头里同样的摆法：`CapsuleIcon` 自己是 44−8=36dp 的盒子，
                        // 靠这一层 Row 在 40dp 圆里居中（少这层图标会往左上偏 2dp）。
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            CompositionLocalProvider(LocalGlassPress provides actionPress) { actions() }
                        }
                    }

                    // 条目层：**按最终宽度排版**、贴右上角 —— 面板向左长时从左边露出来，
                    // 文字全程不重排（跟着面板宽度走的话，35%~60% 那段会看到文字在换行）。
                    Column(
                        modifier = Modifier
                            .width(MenuWidth)
                            .align(Alignment.TopEnd)
                            .padding(vertical = MenuPanelPadding)
                            .graphicsLayer { alpha = rowsAlpha },
                    ) {
                        items?.forEach { item ->
                            key(item.label) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(MenuRowHeight)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            // 只有完全展开才收点击：形变途中的误触会点到"半截"的条目
                                            enabled = pv >= 0.97f,
                                        ) {
                                            controller.close()
                                            item.onClick()
                                        }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Text(
                                        text = item.label,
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

/** 菜单宽度（和之前的 DropdownMenu 版一致）。 */
private val MenuWidth = 208.dp

/** 条目行高：目标高度按它**算出来**，形变第一帧才不会先闪一下终态。 */
private val MenuRowHeight = 42.dp

/** 面板上下留白（每边）。 */
private val MenuPanelPadding = 6.dp

/**
 * 把"菜单面浓度（`LiquidGlassSpec.Menu`）比胶囊默认档多出来的那部分"换算成底色叠加 alpha：
 * `1 − (1 − 0.22)(1 − a) = 0.60` → `a ≈ 0.487`。
 *
 * 直接写 0.487 会在有人调 faceWhite 时失效，所以从两个档位现算。
 */
private val MenuFaceOverlayAlpha: Float =
    (LiquidGlassSpec.Menu.faceWhite - LiquidGlassSpec.Default.faceWhite) /
        (1f - LiquidGlassSpec.Default.faceWhite)
