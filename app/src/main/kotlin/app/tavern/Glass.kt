package app.tavern

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tavern.data.log.AppLog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
// 别名和 LiquidGlass.kt 保持一致（那边也用 `ComposeRenderEffect`，避免和 android.graphics 弄混）
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** 玻璃高斯半径。有 RenderEffect 时把放大后的磨砂再磨细一遍；没有也不影响下限。 */
internal val GlassBlur = 12.dp

/**
 * 模糊交给**着色器**做（`apk-m300`）。
 *
 * 原因见 `LiquidGlass.kt` 的 `sampleBlurred`：系统模糊对大 sigma 是"降采样→盒式→升采样"的近似，
 * 网格固定在空间里，移动的内容过它会被"重新采样"，糊块颜色因此轻微变化（用户 2026-12-03 的判断：
 * 同一段内容、同一块玻璃，只是相对位置变了，颜色不该变）。着色器里固定偏移采样是真正的卷积。
 *
 * 打开时：玻璃节点不再挂 `Modifier.blur`，磨砂图层也不挂 `RenderEffect`，模糊只在这段 AGSL 里算。
 * 兜底（着色器不可用 / 老系统）仍然走系统模糊。
 *
 * **⚠️ 2026-12-03 真机实测：这条路在这台机器上不可行，已关掉（`apk-m300` → 回退）。**
 * 9 抽头版本 GPU 帧时间从 7–9ms 涨到 **58–68ms（最长 103ms）**，滚动从 120fps 掉到 ~85fps，
 * 也没有打"着色器失败" —— 说明 shader 编过了但每次 `uContent.eval` 大约要 +7ms GPU。
 * 所以**不能再把卷积塞进这个着色器**；要修"系统模糊非平移不变"，只能换更便宜的路子
 * （例如小 sigma 的多级系统模糊、或时间维混合），见接手卡。
 */
private const val BlurInShader = false

/**
 * 模糊放在**磨砂图层自己的分辨率**上，而不是"放大到整屏之后再糊"（`apk-m299`，对照→候选定稿）。
 *
 * 为什么：`apk-m298` 把模糊关掉之后，用户确认"发送框里的文字滚动完全顺滑" —— 说明"黑/白糊块
 * 不停轻微变化"就是**模糊这一段**造成的（折射、分辨率、重录频率此前都已逐个排除）。
 *
 * 机制上的判断：Skia 的大 sigma 模糊是"降采样 → 三次盒式模糊 → 升采样"的近似，降采样网格
 * **固定在空间里**、内容在自己下面滑，等价于"移动的图像过一张固定的粗网格"，于是糊块会轻微
 * 变形（不是纯平移）。把模糊挪到 1/4 分辨率上（sigma 12dp/4 = 3dp）后再放大，降采样因子跟着
 * 变小、网格也变粗，理论上这股"网格痕迹"会弱得多，同时模糊成本降到 1/16。
 *
 * **m299 照旧闪、观感也没变** —— 与"糊在哪一层/sigma 多大"无关，就是系统模糊那套近似本身。
 * `apk-m300`（着色器里 9 抽头）撞性能墙（每次 `uContent.eval` 约 +7ms GPU）。
 * `apk-m301` 改走另一条：**多级小 sigma** —— 在 1/FrostScale 的图层上叠几级很小的模糊
 * （每级 2.6px，远小于 42px 的"大 sigma"），期望每级都不触发 Skia 的降采样近似。
 */
private const val BlurOnFrostLayer = false

/** 图层上叠几级小 sigma 模糊（`apk-m301` 对照）。4 级：等效 sigma = 单级 × 2。 */
private const val FrostLevels = 4

/**
 * 玻璃节点向外扩多少个 σ（`apk-m302` 对照）。
 *
 * 原来只扩 1σ，但高斯的实际影响范围是 ~3σ —— 可见面的边缘仍然会被"节点外那圈被 clamp 的边"
 * 影响。Flutter 的 BackdropFilter 就是栽在这上面（"错误的 tile mode 会让内容从前景下面滚过时
 * 刺眼地闪"）。扩到 3.5σ 之后，可见区离节点边缘 ≥3.5σ，边缘对可见区的贡献可以忽略。
 *
 * 代价：节点面积大一圈（胶囊约 +37%），模糊成本按面积走。
 */
private const val BlurPadSigma = 1f
// `apk-m302` 试过 3.5σ（让被 clamp 的节点边缘完全不进可见区，对应 Flutter 那条 tile mode 线索）：
// 真机**还是闪**，白付 37% 节点面积 —— 已退回 1σ。

/**
 * 降采样倍数：内容层按 1/[FrostScale] 录一份小层，放大时的线性插值就是"糊"。
 *
 * ⚠️ `apk-m288` 从 8 降到 4，是为了查"内容在玻璃下方滑过时折射轻微闪烁"：
 * 真机录屏逐帧分析（190 帧）显示，**闪烁集中在胶囊两端的圆角**——对齐掉整体平移后的残差
 * 左端 3.17 / 中段 1.26 / 右端 2.76。那正好是折射位移最大、降采样走样最重的地方。
 * 假设：1/8 栅格化没有 mipmap，两端把大片内容压进窄带 → 逐帧相位跳变。
 * 预测：降到 4 之后两端残差应接近中段。代价是磨砂层面积 ×4（录制成本）。
 *
 * 改回 8 就是退回旧观感；两个值都验证过再定稿（别只看一版）。
 *
 * **`apk-m296` 试过 1f（全分辨率、不放大）**：真机结论是**闪烁照旧** —— 分辨率排除。
 * `apk-m297` 又把胶囊的折射关掉：**还是闪** —— 折射位移排除。
 * `apk-m298` 把模糊也关掉：用户确认"**完全顺滑**" —— 于是锁定模糊这一段。
 * `apk-m299` 把模糊挪到图层自己的分辨率上：照旧闪 → 与"糊在哪一层 / sigma 多大"无关。
 * `apk-m300` 想在 AGSL 里自己卷积：GPU 帧时间 7–9ms → 58–68ms，性能墙，已废。
 * `apk-m301`（1/8 图层 + 4 级 2.6px）**还是闪** —— 因为"内容降到 1/8"这一步本身就是
 * Dimezis 说的 `inputScale` temporal aliasing（见接手卡）。
 * `apk-m302`（当前对照）：回到 4f 与系统模糊，只把**外扩从 1σ 加到 3.5σ**，让玻璃节点边缘
 * 完全不参与模糊（Flutter 那条"tile mode / 边缘参与 → 内容滚过时闪烁"的线索）。
 *
 * 为什么要这一版：横向看别人的实现（Haze 的 `contentLayer.record { drawContentSafely() }`、
 * Backdrop 的 `layer.record(size)`）**都录全分辨率**，模糊作用在原始分辨率上；而"按 1/N 栅格化
 * 再放大"是我们为了省成本自研的（ADR 0005）。喂给着色器的底片每帧都不一样时，1/N 栅格化会让
 * 同一行字每帧落在不同的亚像素相位上，栅格覆盖率逐帧微变 —— 这正是"折射轻微闪烁"的候选主因。
 * 这一版就是判定它：闪不闪。
 *
 * 代价：磨砂层面积 ×16（整页 1260×2800）。所以这一版**同时**打了磨砂重录耗时与滚动帧统计，
 * 用来看"去掉 1/N 之后要付多少钱"（日志 `tag=glass 磨砂重录…`、`tag=scroll 滚动帧统计…`）。
 */
internal var FrostScale = 4f
    private set

/** 上一次打过日志的磨砂层尺寸（只在尺寸变化时报一次，不刷屏）。 */
private var loggedFrostSize = IntSize.Zero

/** 玻璃白底浓度：越高越像奶白塑料，越低越透。手感调这里。 */
private const val GlassFillAlpha = 0.34f

/**
 * 边缘高光是**一圈宽带**，不是一条线 —— 参考系统相机那种：上下一整片白，宽 3~5dp。
 * 由外向内叠几层（宽度, 透明度），叠加后就是"边缘最亮、往内渐淡"的厚度感。
 */
private val RimLayers = listOf(
    // 透明度别太高：高光是白色叠加，太白会把下面的磨砂层盖死，看起来像实心白圈。
    // 降低后边缘仍亮，但能透出被糊过的背景（用户 2026-11-23：高光需要有磨砂感）。
    1.0.dp to 0.55f,
    2.5.dp to 0.32f,
    5.0.dp to 0.18f,
    8.0.dp to 0.09f,
)

/**
 * 有色面的描边（发送钮这种）：**只勾一圈**。
 *
 * 为什么不能沿用 [RimLayers] 的多层叠加：那 4 层是四块**硬边**描边，面与环的色差小的时候
 * （白玻璃）叠出来像"柔和倒角"；一旦面被染色（发送钮 32% 主色）就变成**4 个同心圈**
 * （2026-11-23 用户截图：钮里像套了 4 个圆环）。一条细线才是"边缘立起来"。
 */
private val RimHairlineWidth = 1.2.dp
private const val RimHairlineAlpha = 0.9f

/** 按下放大：整块玻璃（投影、高光、内容）一起放，不做"只有图标动"也不压暗。 */
private const val PressScale = 1.25f

/**
 * 一次"按下去"至少占用的时长（ms）。
 *
 * 快速点按时 Press 和 Release 可能只隔十几毫秒，弹簧还没来得及长到能看见就收回来了 ——
 * 用户看到的是"点了但没反应"。给一个下限，反馈才稳定出现（2026-11-23 用户反馈）。
 */
private const val MinPressVisibleMs = 90L



/**
 * 投影：一圈**四周均匀**的模糊黑影（不下沉），不用 elevation ——
 * elevation 阴影画在内容后面，配半透明底会在内部透出亮度台阶。
 */
// 模糊半径：投影是**四周均匀扩散**的一圈软光晕（2026-11-23 用户：不能只往下偏）。
// 早先 18dp 配 4dp 下沉时，小圆钮（44dp）等于套了个灰环、边缘高光被吃掉；
// 现在只靠模糊半径控制扩散范围，不下沉。
// internal：胶囊菜单要在日志里报"原先的投影宽度"（区分"面板外那圈是投影"还是"是玻璃外扩"），
// 自己抄一份数字迟早会和这里漂开。
internal val ShadowBlur = 14.dp
internal const val ShadowAlpha = 0.10f

/**
 * 「只在下沿投影」用的那一条：高度和浓度。
 *
 * 整条页头是半透明的，若照常画"整块模糊矩形"，影子会从面里透出来把整条糊灰；
 * 所以只画一条贴在形状下沿的细带，模糊后向上向下各散一点 —— 上面那点正好当内阴影。
 */
private val BottomShadowHeight = 10.dp
private const val BottomShadowAlpha = 0.16f

/**
 * 把**内容直接**按 1/[FrostScale] 录进 [frost] —— 这份就是磨砂素材，不经过全屏中间层。
 *
 * 为什么可以不经中间层：「先录整页、再缩小」的那份全屏层除了喂磨砂没有第二个消费者，
 * 却要占一张约 14MB 的全屏纹理（1260×2800 ARGB）并每帧回填一次（真机首帧 4–9ms）。
 *
 * [content] 按**原始坐标**画（调用方通常传 `this@drawWithContent.drawContent()`），
 * 缩放由这里统一加；不透明底色也要调用方自己先铺 —— 小层必须是实心的，
 * 弹层 / 底栏采到透明底片会被染黑。
 */
internal fun DrawScope.recordFrostOf(
    frost: GraphicsLayer,
    size: IntSize,
    content: DrawScope.() -> Unit,
) {
    val frostSize = IntSize(
        (size.width / FrostScale).toInt().coerceAtLeast(1),
        (size.height / FrostScale).toInt().coerceAtLeast(1),
    )
    // 只在层尺寸变化时报一次：确认档位生效了没有、层有多大（成本跟这个面积成正比）
    if (size != loggedFrostSize) {
        loggedFrostSize = size
        AppLog.i(
            "glass",
            "磨砂层 内容=${size.width}x${size.height} 层=${frostSize.width}x${frostSize.height} " +
                "scale=$FrostScale",
        )
    }
    frost.record(
        size = frostSize,
    ) {
        scale(1f / FrostScale, 1f / FrostScale, pivot = Offset.Zero) { content() }
    }
    // 模糊挂在**图层**上：图层是 1/FrostScale 的，所以 sigma 也要按比例缩（见 [BlurOnFrostLayer]）。
    // 只设一次：图层是 remember 出来的，重复赋值只会反复脏化图层。
    if (BlurOnFrostLayer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && frost.renderEffect == null) {
        // 多级小 sigma（`apk-m301`）：屏幕上一共要糊 [GlassBlur] 那么多，摊到 [FrostLevels] 级上，
        // 每级的 sigma = 总量 / √级数（多级高斯叠加的等效 sigma = s·√n）。
        // 关键：**每级都要足够小**，小到 Skia 不再走"降采样 → 盒式 → 升采样"那套近似 ——
        // 那套近似的降采样网格钉在空间里，内容平移时会被重新采样，才是"糊块颜色会变"的根源。
        val totalPx = GlassBlur.toPx() / FrostScale
        val levelPx = totalPx / kotlin.math.sqrt(FrostLevels.toFloat())
        var fx: ComposeRenderEffect? = null
        repeat(FrostLevels) { fx = BlurEffect(fx, levelPx, levelPx) }
        frost.renderEffect = fx
        AppLog.i(
            "glass",
            "磨砂模糊：${FrostLevels} 级 × ${levelPx}px（层像素），等效全屏约 " +
                "${levelPx * kotlin.math.sqrt(FrostLevels.toFloat()) * FrostScale}px，scale=$FrostScale",
        )
    }
}

/**
 * 把刚录好的内容层 [from] 按 1/[FrostScale] 再录一份小层 —— 这份就是磨砂素材。
 * 必须在内容层 `record` 之后、同一个 DrawScope 里调用。
 */
internal fun DrawScope.recordFrost(frost: GraphicsLayer, from: GraphicsLayer, size: IntSize) =
    recordFrostOf(frost, size) { drawLayer(from) }

/**
 * 让节点比父给它的尺寸每边多出 [pad]，并往左上挪同样的距离。
 *
 * 模糊要采样到面**外面**的内容，否则离屏缓冲只有这块面那么大，边缘会被 clamp 成一条条直纹。
 * 多出来的部分由外层的 `clip(shape)` 裁掉。
 */
private fun Modifier.expandForBlur(pad: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        Constraints.fixed(constraints.maxWidth + pad * 2, constraints.maxHeight + pad * 2),
    )
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(-pad, -pad) }
}

/**
 * 把本帧 layout 出来的**真实**节点尺寸写进 [LiquidEffectCache]。
 *
 * 尺寸本身是普通字段（不让 `onSizeChanged` 那套 state 在形变时把 SDF 拖后一帧）；但**同时**
 * 会推进一个 `generation` state —— 因为 `graphicsLayer{}` 的块只在元素更新/图层失效时才跑，
 * 光改布局尺寸它不会醒（见 [LiquidEffectCache.generation]）。
 */
private fun Modifier.layerSizeInto(cache: LiquidEffectCache): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    cache.noteLayerSize(IntSize(placeable.width, placeable.height))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * 着色器几何的缓存：**一个玻璃面只编译一次 AGSL，之后只改 uniform**。
 *
 * 以前是"尺寸变了就 `new RuntimeShader`"——形变每帧都变，等于每帧让驱动重编译一遍，
 * 首次展开（还没缓存）那几帧明显超预算，观感就是"变形过程中左右瞬移"（2026-12-01 真机）。
 */
private class LiquidEffectCache {
    var layerSize: IntSize = IntSize.Zero
        private set

    /**
     * 尺寸每变一次 +1。只在 `graphicsLayer{}` 的块里读它 —— 块内读状态按 Compose 的约定
     * **只让图层重画**（不重组、不重新测量）。
     *
     * 为什么需要它：块**不会**因为"布局尺寸变了"自己重跑（只有元素更新/图层失效才跑）。
     * 切后台回来时页头带被重新量成 98dp，但 `GlassSurface` 的参数一个没变、组合被跳过 →
     * 着色器停在 56dp 的形状上（亮线画在页头中间）。有了这代 state，尺寸一变图层就重画、
     * 块重跑、uniform 更新到新尺寸；形变期间也不会多出一轮组合。
     */
    private val sizeGeneration = mutableIntStateOf(0)
    val generation: Int get() = sizeGeneration.intValue

    private var lastLoggedSize: IntSize = IntSize.Zero
    private var lastLoggedAt = 0L

    private var handle: LiquidShaderHandle? = null
    private var failed = false
    private var effect: ComposeRenderEffect? = null

    // 上次写进 uniform 的那组值：没变就不重复写。
    private var builtSize: IntSize = IntSize.Zero
    private var builtShape: Shape? = null
    private var builtSpec: LiquidGlassSpec? = null
    private var builtTint: Color? = null
    private var builtTintAlpha = -1f
    private var builtFace: Color? = null
    private var builtMask = false
    private var builtGeneration = -1
    private var builtBlurSigma = -1f

    fun noteLayerSize(size: IntSize) {
        if (size == layerSize) return
        layerSize = size
        sizeGeneration.intValue += 1
        // 诊断：只记"变化很大"的尺寸（≥64px 且 500ms 内一条），形变与切后台各留一行。
        val now = System.currentTimeMillis()
        val jumped = kotlin.math.abs(size.width - lastLoggedSize.width) >= 64 ||
            kotlin.math.abs(size.height - lastLoggedSize.height) >= 64
        if (jumped && now - lastLoggedAt >= 500) {
            lastLoggedSize = size
            lastLoggedAt = now
            AppLog.i("glass", "布局尺寸 层=${size.width}x${size.height}")
        }
    }

    fun effectFor(
        layerSize: IntSize,
        padPx: Int,
        shape: Shape,
        density: androidx.compose.ui.unit.Density,
        tint: Color,
        tintAlpha: Float,
        faceColor: Color,
        spec: LiquidGlassSpec,
        maskToShape: Boolean,
        generation: Int,
        blurSigmaPx: Float = 0f,
    ): ComposeRenderEffect? {
        if (failed) return null
        // 逐字段比，不拼 key 对象：这条会在**每次绘制**跑（十几块玻璃 × 120Hz），别在这儿分配。
        // `spec` 用同一性比：`LiquidGlassSpec` 是共享实例，换了就是换了材质。
        if (
            builtGeneration == generation && builtSize == layerSize && builtShape == shape &&
            builtSpec === spec && builtTint == tint && builtTintAlpha == tintAlpha &&
            builtFace == faceColor && builtMask == maskToShape && builtBlurSigma == blurSigmaPx
        ) {
            return effect
        }
        if (layerSize.width <= 0 || layerSize.height <= 0) return null

        var shader = handle
        if (shader == null) {
            val started = System.nanoTime()
            shader = createLiquidShaderHandle() ?: run {
                failed = true
                return null
            }
            handle = shader
            // 首建耗时：真机"第一次展开卡一下"就是它（正常 1–3ms；冷启动可能几十 ms）
            AppLog.i(
                "glass",
                "着色器首建 ${(System.nanoTime() - started) / 1_000_000}ms " +
                    "面=${layerSize.width}x${layerSize.height}",
            )
        }
        applyLiquidGlassUniforms(
            handle = shader,
            nodeSize = layerSize,
            shapeSize = IntSize(layerSize.width - padPx * 2, layerSize.height - padPx * 2),
            shape = shape,
            density = density,
            tint = tint,
            tintAlpha = tintAlpha,
            faceColor = faceColor,
            spec = spec,
            maskToShape = maskToShape,
            blurSigmaPx = blurSigmaPx,
        )
        // 换一个轻量 wrapper：保证渲染节点这次取到新 effect（着色器本体不重建）。
        effect = liquidGlassEffect(shader)
        builtGeneration = generation
        builtSize = layerSize
        builtShape = shape
        builtSpec = spec
        builtTint = tint
        builtTintAlpha = tintAlpha
        builtFace = faceColor
        builtMask = maskToShape
        builtBlurSigma = blurSigmaPx
        return effect
    }
}

/** 玻璃浮层要的两样东西：磨砂素材 + 内容原点。浮层（页头/底栏/输入区）用它反过来采样"背后的内容"。 */
class GlassBackdrop(
    val frost: GraphicsLayer,
    val contentOrigin: () -> Offset,
)

/**
 * 玻璃面：软投影 + 磨砂底 + 半透明面 + 渐变描边，内容放最后。
 *
 * 磨砂来自 [frost]（内容层按 1/[FrostScale] 录的小层）：按"本节点位置 - 内容位置"把它放大画回来。
 * 整条链路只用 `record` / `drawLayer` / `scale`，不依赖 `RenderEffect`；
 * `Modifier.blur` 只是加分项，设备不支持时观感下限仍在。
 *
 * **调用方负责位置**：本节点要在窗口坐标里能量到（内部自己 `onGloballyPositioned`），
 * 并且 [contentOrigin] 必须是"录那份内容时的那个节点"的窗口位置，两者坐标系必须一致。
 *
 * 边缘用**渐变描边**而不是纯色：上边比背景更亮（受光），下边偏暗，两端渐变成主题色 ——
 * 一圈均匀的 1px 灰线读起来像塑料壳，没有厚度感。
 *
 * 投影**自己画**（模糊的黑胶囊往下压几像素），不用 `Modifier.shadow`：
 * elevation 阴影画在内容后面，配半透明底会在内部留下亮度台阶（2026-11-22 实测 4 级）。
 */
@Composable
fun GlassSurface(
    /**
     * 磨砂素材（内容小层）。传 null 表示**不采背景**，只画半透面 + 高光边 + 投影 ——
     * 给"自己也在录制范围里"的元素用（比如聊天输入框）：采样自己的图层会变成自反馈。
     */
    frost: GraphicsLayer?,
    contentOrigin: () -> Offset = { Offset.Zero },
    glass: Boolean,
    shape: Shape,
    modifier: Modifier = Modifier,
    /**
     * 按压反馈的来源。传了它，整块玻璃会一起缩一点、并整体压暗；
     * 不传就没有按压反馈（列表底栏这种多按钮表面）。
     */
    interactionSource: MutableInteractionSource? = null,
    /** 覆盖玻璃面的填充色（发送钮用主题色）。null = 原来的半透明面。 */
    fillColor: Color? = null,
    /**
     * 高光环的颜色；null = 纯白。
     *
     * **主题色按钮也不要传主色（或其调白版）**：内部是"白玻面 + 淡色叠加"，已经很亮，
     * 任何带主色的环都比内部暗 —— 真机上是一圈灰紫的沟（2026-11-23 量了像素才认）。
     * 要的是亮边，就只能是≥白的亮度。
     */
    rimColor: Color? = null,
    /** 是否画投影。 */
    shadow: Boolean = true,
    /**
     * 投影只投在**下沿**（整条页头用）。
     *
     * 页头是全宽横条，四周均匀的影子有两边在屏幕外、顶上在状态栏后面，全白画；
     * 而且整块模糊矩形会透过半透明面把整条糊灰。只投下沿才既干净又有层次。
     */
    shadowBottomOnly: Boolean = false,
    /**
     * 投影强度的倍数（只乘 alpha，不改模糊半径）。
     *
     * 默认 1（所有玻璃面同一套投影）。**唯一的例外是聊天输入区**：它压在消息正文上，
     * 全强度的影子会和文字抢注意力（2026-11-24 用户："聊天页下方的阴影存在感有点强"），
     * 那里传 0.5。**不要拿它去"按视觉效果档位压投影"** —— 那条禁令还在（见 ADR 0007）。
     */
    shadowScale: Float = 1f,
    /**
     * 液态玻璃（真折射）。传 null = 老样式（半透明面 + 描边）。
     *
     * 只有 [glass] + [frost] 都有、且系统 ≥ API 33 时生效；否则自动退回老样式。
     * 生效时**面、高光、内阴影全部由着色器画**，Kotlin 这层就不画了（不然会叠两层边）。
     *
     * **默认开启**：所有玻璃表面（底栏、页头胶囊、返回钮、输入框…）共用同一套液态玻璃参数，
     * 只有"整条铺满屏幕边缘"的页头磨砂条传 null（它的边就是屏幕边，折射只会变成噪声）。
     */
    liquid: LiquidGlassSpec? = LiquidGlassSpec.Default,
    /**
     * 模糊半径。默认 [GlassBlur]；**只有排查用的对照包会传别的值**（`apk-m298` 传 0，
     * 把玻璃变成"一块清晰窗口"，用来判"糊块轻微变化"是不是模糊这一段造成的）。
     * 外扩量跟着它走 —— 外扩就是给模糊采样留的边，模糊为 0 时不该再外扩。
     */
    blurRadius: Dp = GlassBlur,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalTavernPalette.current
    val surface = MaterialTheme.colorScheme.surface
    val density = LocalDensity.current
    // 外扩多少：模糊要能采到面**外面**的内容，否则边缘会被 clamp 成直纹；
    // 更要紧的是，节点边缘**不该参与可见区域的模糊** —— 否则那块被 clamp 的边会随内容滚动
    // 参与计算（Flutter 那个 "错误的 tile mode 导致内容滚过时闪烁" 的坑就是这个）。
    // 高斯的实际影响范围约 3σ，所以外扩取 [BlurPadSigma]σ，让可见面的边缘离节点边缘足够远。
    val pad = with(density) { (blurRadius * if (BlurInShader) 1.8f else BlurPadSigma).roundToPx() }
    var nodeOrigin by remember { mutableStateOf(Offset.Zero) }

    // 液态玻璃：把这条磨砂层当"底片"喂给着色器，边缘做真折射。
    //
    // 尺寸**必须**在 draw 期取本帧的（[LiquidEffectCache] + [layerSizeInto]），不能像以前那样
    // 从 `onSizeChanged` 的 state 拿：那个 state 在 layout 里写、要下一帧重组才生效，
    // 于是形变期间着色器永远按**上一帧**的尺寸画 SDF。120Hz 上形变峰值一帧约 7dp，
    // 表现就是"高光圈缩在面板边缘里面、和面板不贴合"（2026-12-01 真机，日志 44 帧/370ms）。
    // 着色器编译失败要能退回描边样式：draw 期建不出来就置这个，下一帧整体走老路径。
    // 注意 `liquidOn` 必须把它算进去 —— 否则失败了还是走"着色器路径"，面板会没有面。
    var shaderFailed by remember { mutableStateOf(false) }
    val spec = liquid
    val liquidOn = glass && frost != null && spec != null && glassSupported && !shaderFailed
    val effectCache = remember { LiquidEffectCache() }
    // 着色器模糊的 sigma（节点像素）
    val blurSigmaPx = with(density) { blurRadius.toPx() }

    // 诊断（2026-11-24）：非默认档（页头带 / 弹层）到底有没有跑着色器、参数是多少。
    // 真机没有 logcat，只能靠日志事后区分"改了参数没感觉"和"根本没生效"。
    LaunchedEffect(liquid, liquidOn) {
        if (liquid != null && liquid !== LiquidGlassSpec.Default) {
            AppLog.i(
                "glass",
                "液态档 face=${liquid.faceWhite} 折射=${liquid.refraction} 着色器=$liquidOn",
            )
        }
    }

    // 按压动画：直接吃 interaction 流，**不要**用 collectIsPressedAsState()。
    //
    // 布尔状态会吞事件：快速点按时 Press 和 Release 落在同一帧里，重组只看到最终的 false，
    // 动画一次都不会播（2026-11-23 用户："有时动画不会出现"）。吃流的话每个事件都到，
    // Release 用 animateTo 打断 Press 的动画 —— Animatable 会把当前值和末速度交给新动画，
    // 所以连按是连续的（tween 会清 0 重新起跑，那一下顿挫就是不丝滑的来源）。
    // 系统「移除动画」：放大属于装饰性反馈，是第一个该减的（淡色、描边仍在，按压不至于完全没反应）。
    val reduceMotion = rememberReduceMotion()
    val press = remember { Animatable(1f) }
    if (interactionSource != null) {
        LaunchedEffect(interactionSource, reduceMotion) {
            var pressedAt = 0L
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        if (reduceMotion) return@collect
                        pressedAt = System.currentTimeMillis()
                        launch { press.animateTo(PressScale, Motion.PressDown) }
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        if (reduceMotion) return@collect
                        val held = System.currentTimeMillis() - pressedAt
                        launch {
                            if (held < MinPressVisibleMs) delay(MinPressVisibleMs - held)
                            press.animateTo(1f, Motion.PressUp)
                        }
                    }
                }
            }
        }
    }

    // 外壳**不裁**：投影与模糊描边都要画到形状外面。
    // 缩放在外壳上：按下时投影、高光、内容一起缩，不会出现"只有图标变小"的错位。
    Box(
        modifier = modifier
            .onGloballyPositioned { nodeOrigin = it.positionInWindow() }
            .graphicsLayer {
                scaleX = press.value
                scaleY = press.value
            },
    ) {
        if (glass && shadow && shadowBottomOnly) {
            // 只投下沿：一条贴着形状底边的细带，模糊后向下散成软影、向上留一点内阴影
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(BottomShadowHeight)
                    .align(Alignment.BottomCenter)
                    .offset(y = BottomShadowHeight / 2)
                    .blur(ShadowBlur * 0.6f, BlurredEdgeTreatment.Unbounded)
                    .drawBehind {
                        drawRect(Color.Black.copy(alpha = BottomShadowAlpha * shadowScale))
                    },
            )
        } else if (glass && shadow) {
            // 投影：一层模糊的黑色胶囊，四周均匀扩散（不下沉）。模糊自带渐变，内部不会出亮度台阶。
            // 必须 Unbounded：默认的 Rectangle 会把模糊结果裁到节点边界，光晕就没了。
            //
            // **不要按档位再压投影**（2026-11-23 用户："发送按钮周围没有阴影"）：
            // "太明显"那次是下沉偏移造成的（灰影堆在下方），已经删掉偏移；再乘 0.35 就等于没有了
            // ——量过：钮外圈只比底色暗 3~5 级（245 vs 248），而输入框是 10~14 级。
            // 现在所有玻璃表面用同一套投影参数，只靠模糊半径决定扩散范围。
            Box(
                Modifier
                    .matchParentSize()
                    .blur(ShadowBlur, BlurredEdgeTreatment.Unbounded)
                    .drawBehind {
                        drawRoundRect(
                            color = Color.Black.copy(alpha = ShadowAlpha * shadowScale),
                            cornerRadius = cornerRadiusOf(shape),
                        )
                    },
            )
        }

        // 着色器的 SDF 是**均匀圆角矩形**（只有一个 `uRadius`）。四角一致时，形状交给它自己用
        // alpha 裁：面板的可见边和高光就成了同一次绘制的结果，不会因渲染管线差一帧而错位
        // （2026-12-01 真机：左/上贴合、右/下差 2~3mm，正好一帧的增量）。四角不一致的形状
        // （只圆上两角的弹层/样张）仍交给祖先 clip —— 否则方角会被 SDF 画成圆角。
        val uniformCorners = remember(shape) {
            val rr = (shape.createOutline(
                Size(1000f, 1000f),
                LayoutDirection.Ltr,
                density,
            ) as? Outline.Rounded)?.roundRect
            rr != null &&
                rr.topLeftCornerRadius.x == rr.topRightCornerRadius.x &&
                rr.topLeftCornerRadius.y == rr.topRightCornerRadius.y &&
                rr.topLeftCornerRadius.x == rr.bottomRightCornerRadius.x &&
                rr.topLeftCornerRadius.y == rr.bottomRightCornerRadius.y &&
                rr.topLeftCornerRadius.x == rr.bottomLeftCornerRadius.x &&
                rr.topLeftCornerRadius.y == rr.bottomLeftCornerRadius.y
        }

        // 本体：磨砂与底色都画在里面。液态档四角一致时不再套祖先 clip（见上）。
        Box(
            Modifier.matchParentSize().then(
                if (liquidOn && uniformCorners) Modifier else Modifier.clip(shape),
            ),
        ) {
            if (glass && frost != null) {
                Box(
                    Modifier
                        .matchParentSize()
                        .expandForBlur(pad)
                        // 先模糊再折射：模糊挂在内层节点，着色器挂在外层（同一节点只能有一个 renderEffect）
                        .then(
                            if (liquidOn) {
                                Modifier
                                    // 本帧 layout 的真实尺寸（面板 + 每边 pad）；draw 期读它建 SDF
                                    .layerSizeInto(effectCache)
                                    .graphicsLayer {
                                        // 在块里读尺寸代数：尺寸一变换就**只重画这一图层**（不重组），
                                        // 块才会拿新尺寸更新 uniform —— 见 LiquidEffectCache.generation。
                                        val generation = effectCache.generation
                                        val layer = effectCache.layerSize
                                        val glassSpec = spec
                                        renderEffect = if (layer.width <= 0 || glassSpec == null) {
                                            null
                                        } else {
                                            val built = effectCache.effectFor(
                                                layerSize = layer,
                                                padPx = pad,
                                                shape = shape,
                                                density = density,
                                                tint = fillColor ?: Color.White,
                                                tintAlpha = fillColor?.alpha ?: 0f,
                                                faceColor = surface,
                                                spec = glassSpec,
                                                maskToShape = uniformCorners,
                                                generation = generation,
                                                blurSigmaPx = if (BlurInShader) blurSigmaPx else 0f,
                                            )
                                            if (built == null) shaderFailed = true
                                            built
                                        }
                                    }
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    Canvas(
                        Modifier.fillMaxSize().then(
                            when {
                                // 着色器自己糊（`apk-m300`），节点上不再挂模糊
                                BlurInShader && liquidOn -> Modifier
                                // 图层已经糊过了就不再糊第二遍（[BlurOnFrostLayer]）
                                BlurOnFrostLayer -> Modifier
                                // 兜底路径（老系统 / 着色器失败）：仍是系统模糊
                                else -> Modifier.blur(blurRadius)
                            },
                        ),
                    ) {
                        val origin = nodeOrigin - contentOrigin()
                        // 这个节点比玻璃面大一圈，所以先把 pad 加回来；小层是 1/FrostScale 的，换算过去。
                        translate(left = pad.toFloat(), top = pad.toFloat()) {
                            scale(FrostScale, FrostScale, pivot = Offset.Zero) {
                                translate(left = -origin.x / FrostScale, top = -origin.y / FrostScale) {
                                    drawLayer(frost)
                                }
                            }
                        }
                    }
                }
            }
            if (!liquidOn) {
                Box(
                    Modifier
                        .matchParentSize()
                        .background(if (glass) surface.copy(alpha = GlassFillAlpha) else surface),
                )
                // 主题色叠加层（发送钮）：叠在玻璃面上而不是替换它，这样淡紫仍然是"磨砂上的一层色"
                if (fillColor != null) {
                    Box(Modifier.matchParentSize().background(fillColor))
                }
            }
        }

        // 顶面薄光：上亮下透，玻璃才有"面"而不是一块色板（液态档由着色器给镜面，不叠）
        if (glass && !liquidOn) {
            Box(
                Modifier
                    .matchParentSize()
                    .clip(shape)
                    .drawBehind {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color.White.copy(alpha = 0.22f),
                                0.55f to Color.Transparent,
                            ),
                        )
                    },
            )
        }

        // 边缘高光：由外向内叠几层，边缘最亮、往内渐淡。
        //
        // 两个几何约束（都是量像素量出来的）：
        // ① **整条亮带画在面内侧**：描边默认以边界线为中心，外半圈落在页面底色上 ——
        //    浅色按钮上就是一条纯白描边、像贴纸（2026-11-23 用户："边缘的光是纯白的"）。
        //    所以把每层往内缩半个线宽，并只在玻璃档裁形状；轻量档的细描边不该被裁细。
        // ② 只裁不缩没用：裁掉外半圈后 1dp 的层只剩 0.5dp，肉眼就是"没有高光"。
        Box(
            Modifier
                .matchParentSize()
                .then(if (glass) Modifier.clip(shape) else Modifier)
                .drawBehind {
                    val radius = cornerRadiusOf(shape)
                    if (glass && !liquidOn) {
                        val rimTint = rimColor ?: Color.White
                        // 有色面（主题色按钮）只勾一圈细线；白玻璃面保留多层倒角（层间无色差不显圈）
                        val layers = if (fillColor != null) {
                            listOf(RimHairlineWidth to RimHairlineAlpha)
                        } else {
                            RimLayers
                        }
                        layers.forEach { (width, alpha) ->
                            val w = width.toPx()
                            val inset = w / 2f
                            drawRoundRect(
                                color = rimTint.copy(alpha = alpha),
                                topLeft = Offset(inset, inset),
                                size = Size(size.width - w, size.height - w),
                                cornerRadius = CornerRadius(
                                    (radius.x - inset).coerceAtLeast(0f),
                                    (radius.y - inset).coerceAtLeast(0f),
                                ),
                                style = Stroke(w),
                            )
                        }
                    } else if (!glass) {
                        drawRoundRect(
                            color = palette.cardBorder,
                            cornerRadius = radius,
                            style = Stroke(1.dp.toPx()),
                        )
                    }
                },
        )

        content()
    }
}

/**
 * 取形状在当前尺寸下的圆角半径。
 *
 * 原来投影和描边都写死 `CornerRadius(size.height / 2f)`（胶囊专用），
 * 页头那种"只有下方两角是圆的"条形会被画成大圆角。改成从 [Shape] 的 outline 里读。
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.cornerRadiusOf(shape: Shape): CornerRadius {
    val outline = shape.createOutline(size, layoutDirection, this)
    return (outline as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect?.topLeftCornerRadius
        ?: CornerRadius.Zero
}

/** 浮层用：直接吃一个 [GlassBackdrop]。 */
@Composable
fun GlassSurface(
    backdrop: GlassBackdrop,
    glass: Boolean,
    shape: Shape,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    fillColor: Color? = null,
    rimColor: Color? = null,
    shadow: Boolean = true,
    shadowBottomOnly: Boolean = false,
    shadowScale: Float = 1f,
    // 默认必须和另一个重载一致（`LiquidGlassSpec.Default`），写成 null 会把默认关掉 ——
    // 曾经的后果：聊天输入框走这条重载、没显式传，于是全 App 只有它还是旧玻璃（2026-11-23）。
    liquid: LiquidGlassSpec? = LiquidGlassSpec.Default,
    blurRadius: Dp = GlassBlur,
    content: @Composable BoxScope.() -> Unit,
) = GlassSurface(
    frost = backdrop.frost,
    contentOrigin = backdrop.contentOrigin,
    glass = glass,
    shape = shape,
    modifier = modifier,
    interactionSource = interactionSource,
    fillColor = fillColor,
    rimColor = rimColor,
    shadow = shadow,
    shadowBottomOnly = shadowBottomOnly,
    shadowScale = shadowScale,
    liquid = liquid,
    blurRadius = blurRadius,
    content = content,
)
