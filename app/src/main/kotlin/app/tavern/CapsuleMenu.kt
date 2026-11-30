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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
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

    /**
     * 菜单开着没有。页面拿它让**锚点胶囊隐身**（只透明、不参与布局）：形变的第一帧
     * 看起来才是"胶囊自己变成了菜单"，而不是"按钮下方另起一块"（2026-12-01 回执第 7 条）。
     */
    val isOpen: Boolean get() = spec != null

    /**
     * 有没有宿主。没接上时 `show()` 什么都不画 —— 这是本模块最容易静默失败的地方
     * （页面在骨架**之前**读 CompositionLocal 就会拿到这种孤儿实例），所以留一行日志。
     */
    internal var attached = false

    fun show(anchor: Rect, items: List<CapsuleMenuItem>) {
        if (!attached) AppLog.w("ui", "胶囊菜单请求没有宿主")
        spec = CapsuleMenuSpec(anchor, items)
    }

    fun dismiss() {
        spec = null
    }
}

/** 菜单里的一项。 */
class CapsuleMenuItem(val label: String, val onClick: () -> Unit)

internal data class CapsuleMenuSpec(val anchor: Rect, val items: List<CapsuleMenuItem>)

/** 页面骨架提供给内容区的控制器；没有宿主时 `show()` 只是不会画出来。 */
val LocalCapsuleMenu = staticCompositionLocalOf { CapsuleMenuController() }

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
    val gapPx = with(density) { 6.dp.toPx() }
    val origin = contentOrigin()

    // 目标矩形**算出来**，不等测量：条目行高固定（11dp 上下内边距 + 一行正文），
    // 菜单高 = 条目数 × 行高 + 上下 6dp。这样第一帧就能从按钮矩形开始形变，不会先闪一下终态。
    val rowHeightPx = with(density) { MenuRowHeight.toPx() }
    val paddingPx = with(density) { 6.dp.toPx() }
    val targetHeightPx = rowHeightPx * spec.items.size + paddingPx * 2
    // 全部换算到**宿主坐标系**（宿主与内容层同一原点，所以要扣掉 origin）。
    // 以前 targetLeft 漏了 `- origin.x`，翻页/转场时内容层有个 1/4 屏的位移，菜单会横跳。
    val targetLeftPx = spec.anchor.right - origin.x - widthPx
    val targetTopPx = spec.anchor.bottom - origin.y + gapPx
    val anchorLeftPx = spec.anchor.left - origin.x
    val anchorTopPx = spec.anchor.top - origin.y

    // 真几何变形（用户 2026-11-30 定；2026-12-01 改成**变换**而不是逐帧改布局尺寸）：
    // 布局只做一次（终态），形变交给"左上角位置插值 + 绕左上角缩放" —— 每帧改布局会让玻璃面
    // 重新录底片，掉几帧就变成"直接出现在按钮下方"（用户 2026-12-01 真机回执第 7 条）。
    val morph = remember(spec) { Animatable(0f) }
    LaunchedEffect(spec) {
        AppLog.i(
            "ui",
            "胶囊菜单形变 起点=(${anchorLeftPx.roundToInt()},${anchorTopPx.roundToInt()} " +
                "${spec.anchor.width.roundToInt()}x${spec.anchor.height.roundToInt()}) " +
                "终点=(${targetLeftPx.roundToInt()},${targetTopPx.roundToInt()} " +
                "${widthPx.roundToInt()}x${targetHeightPx.roundToInt()}) ${Motion.Slow}ms",
        )
        morph.animateTo(1f, tween(Motion.Slow, easing = Motion.Decelerate))
    }

    val p = morph.value
    fun lerp(from: Float, to: Float): Float = from + (to - from) * p

    // 缩放比：起点那一帧正好是胶囊的大小，终点是 1。
    // **绕左上角缩放**（transformOrigin = 0,0）+ 位置从胶囊左上角插值到菜单左上角：
    // 不用 translation —— 这样与 graphicsLayer 的"平移/缩放谁先"无关，p=0 一定盖住胶囊。
    val morphScaleX = lerp(spec.anchor.width / widthPx, 1f)
    val morphScaleY = lerp(spec.anchor.height / targetHeightPx, 1f)
    val morphLeftPx = lerp(anchorLeftPx, targetLeftPx)
    val morphTopPx = lerp(anchorTopPx, targetTopPx)
    // 圆角从"胶囊的圆"（高的一半）过渡到菜单的卡片圆角
    val radiusDp = lerp(spec.anchor.height / 2f, with(density) { Radius.card.toPx() }) / density.density
    // 正文晚一点出现：前 35% 只看到面在长，避免字在胶囊大小里挤成一团
    val contentAlpha = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)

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
        if (spec.anchor.width > 0f) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(morphLeftPx.roundToInt(), morphTopPx.roundToInt()) }
                    .size(with(density) { widthPx.toDp() }, with(density) { targetHeightPx.toDp() })
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0f)
                        // 名字别跟作用域属性同名（`scaleX = scaleX` 会自我赋值成 1，形变就没了）
                        scaleX = morphScaleX
                        scaleY = morphScaleY
                    },
            ) {
                GlassSurface(
                    frost = frost,
                    contentOrigin = contentOrigin,
                    glass = glass,
                    shape = RoundedCornerShape(radiusDp.dp),
                    // 菜单是 208dp 的一块，压在正文上：跟胶囊钮共用 Default(0.22) 会透到读不清
                    // （用户 2026-11-27 真机）。单独一档，见 LiquidGlassSpec.Menu。
                    liquid = LiquidGlassSpec.Menu,
                ) {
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

/** 菜单条目行高：目标高度按它**算出来**，形变第一帧才不会先闪一下终态。 */
private val MenuRowHeight = 42.dp
