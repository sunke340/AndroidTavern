package app.tavern

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.view.Window
import androidx.compose.runtime.withFrameNanos
import app.tavern.data.log.AppLog

/**
 * 玻璃区"逐帧闪烁"探针（`apk-m289`）。
 *
 * ## 为什么需要它
 *
 * 用户报"液态玻璃下方有内容滑过时，折射轻微闪烁"。30fps 录屏**看不见**它：按 30fps 逐帧分析
 * 时，磨砂区对齐后的残差在空间上是平滑的（没有 8px 网格峰）、时间上方向一致（交替指数为正）——
 * 也就是说录屏里这块区域是"平滑地在变"。而 120Hz 屏幕上的 60Hz 逐帧交替，30fps 采样会把它
 * 伪装成平滑变化。所以必须**直接抓显示帧**，不经过相机。
 *
 * ## 度量：交替比
 *
 * 匀速滑动（内容在玻璃下平移）时，隔两帧的变化应该约等于相邻两帧变化的 **2 倍**；
 * 如果画面在"逐帧交替"（A/B/A/B），隔两帧几乎相同 → 比值 **接近 0**。
 *
 * ```
 * 交替比 R = mean|f[i] - f[i-2]| / mean|f[i] - f[i-1]|
 * ```
 *
 * - `R ≈ 2`：平滑运动（可能只是"走样噪声"，不是逐帧交替）；
 * - `R → 0`：逐帧交替（60Hz 闪烁）——那时该查磨砂层"写入/采样"的次序或离屏缓冲。
 *
 * ## 怎么用
 *
 * 每次进程只跑一次：打开一个聊天、**滑动列表**，探针自动抓约 72 帧玻璃区（`PixelCopy`，
 * 取的是合成后的窗口画面），算完打一行 `tag=glass` 的 `闪烁探针 …` 日志。
 * 抓帧会给那一次滑动带来一点卡顿，属正常。
 *
 * ⚠️ 排查完把 [Enabled] 置 false（或整文件删掉），别留在日常包里。
 */
internal object GlassProbe {

    /** 排查总开关：出结论后置 false。 */
    private const val Enabled = true

    /** 每次进程只跑一次。 */
    private var armed = true

    /** 玻璃区在窗口里的位置（由 `ChatScreen` 的输入区上报）。 */
    var rectInWindow: Rect? = null

    /** 目标帧数与硬上限（防卡死）。 */
    private const val TargetFrames = 72
    private const val MaxFrames = 240
    private const val MaxMillis = 4_000L

    /** 同时在飞的 `PixelCopy` 请求数上限。 */
    private const val MaxInFlight = 3

    /** 亮度取样步长（每 [Step] 个像素取一个）：够算均值，又不用为每帧付全像素拷贝。 */
    private const val Step = 2

    /** 第一次滑动时调用；不是滑动线程持有者的话直接返回。 */
    suspend fun runOnce(view: View) {
        if (!Enabled || !armed) return
        val rect = rectInWindow?.let { r ->
            Rect(
                r.left.coerceAtLeast(0),
                r.top.coerceAtLeast(0),
                r.right.coerceAtLeast(0),
                r.bottom.coerceAtLeast(0),
            )
        } ?: return
        if (rect.width() < 64 || rect.height() < 32) return
        // 只取玻璃区的中间 60%×70%：用户指的就是中间；顺带把每帧的拷贝量降到 1/3，
        // 才追得上 120Hz（追不上的话"相邻帧对"太少，交替比就没意义了）。
        val ix = (rect.width() * 0.2f).toInt()
        val iy = (rect.height() * 0.15f).toInt()
        val core = Rect(rect.left + ix, rect.top + iy, rect.right - ix, rect.bottom - iy)
        if (core.width() < 64 || core.height() < 32) return
        val window = view.context.findActivity()?.window ?: return
        armed = false
        runCatching { capture(window, core) }.onFailure { e ->
            // 别吞取消：离开聊天页时 LaunchedEffect 会取消这个协程，那不是失败
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLog.e("glass", "闪烁探针失败 ${e.javaClass.simpleName}", e)
        }
    }

    private suspend fun capture(window: Window, rect: Rect) {
        val w = rect.width()
        val h = rect.height()
        val sw = w / Step
        val sh = h / Step
        val handler = Handler(Looper.getMainLooper())
        val frames = ArrayList<Pair<Int, FloatArray>>(TargetFrames)
        val inFlight = intArrayOf(0)
        var frame = 0
        val startedAt = SystemClock.elapsedRealtime()
        while (frames.size < TargetFrames &&
            frame < MaxFrames &&
            SystemClock.elapsedRealtime() - startedAt < MaxMillis
        ) {
            withFrameNanos { }
            frame += 1
            if (inFlight[0] >= MaxInFlight) continue
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val index = frame
            inFlight[0] += 1
            val requested = runCatching {
                PixelCopy.request(
                    window,
                    rect,
                    bitmap,
                    { status ->
                        inFlight[0] -= 1
                        if (status == PixelCopy.SUCCESS) {
                            frames.add(index to luminance(bitmap, sw, sh))
                        }
                        bitmap.recycle()
                    },
                    handler,
                )
            }.isSuccess
            if (!requested) {
                inFlight[0] -= 1
                bitmap.recycle()
            }
        }
        // 收尾：等还在飞的请求回来（最多再等 0.5s）
        val deadline = SystemClock.elapsedRealtime() + 500
        while (inFlight[0] > 0 && SystemClock.elapsedRealtime() < deadline) {
            withFrameNanos { }
        }
        analyse(frames, frame, w, h)
    }

    private fun luminance(bitmap: Bitmap, sw: Int, sh: Int): FloatArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = FloatArray(sw * sh)
        var k = 0
        var sy = 0
        while (sy < sh) {
            val y = sy * Step
            var sx = 0
            while (sx < sw) {
                val c = pixels[y * w + sx * Step]
                out[k] = (c shr 16 and 0xFF) * 0.299f +
                    (c shr 8 and 0xFF) * 0.587f +
                    (c and 0xFF) * 0.114f
                k += 1
                sx += 1
            }
            sy += 1
        }
        return out
    }

    private fun analyse(frames: List<Pair<Int, FloatArray>>, seen: Int, w: Int, h: Int) {
        val sorted = frames.sortedBy { it.first }
        if (sorted.size < 8) {
            AppLog.i("glass", "闪烁探针 采集太少（${sorted.size}/$seen 帧），跳过")
            return
        }
        var adjacent = 0.0
        var adjacentN = 0
        var parity = 0.0
        var parityN = 0
        for (i in 2 until sorted.size) {
            val (i0, a) = sorted[i]
            val (i1, b) = sorted[i - 1]
            val (i2, c) = sorted[i - 2]
            if (i0 - i1 == 1) {
                adjacent += meanAbsDiff(a, b)
                adjacentN += 1
            }
            if (i0 - i2 == 2) {
                parity += meanAbsDiff(a, c)
                parityN += 1
            }
        }
        if (adjacentN == 0 || parityN == 0) {
            AppLog.i("glass", "闪烁探针 没有连续帧对（采集 ${sorted.size}/$seen），跳过")
            return
        }
        val dAdj = adjacent / adjacentN
        val dPar = parity / parityN
        val ratio = if (dAdj > 1e-4) dPar / dAdj else -1.0
        val gaps = sorted.zipWithNext { a, b -> b.first - a.first }
        val step = if (gaps.isEmpty()) 0 else gaps.sorted()[gaps.size / 2]
        AppLog.i(
            "glass",
            "闪烁探针 区域=${w}x$h 采集 ${sorted.size}/$seen 帧（步长中位 $step，" +
                "连续对 $adjacentN / 隔两帧对 $parityN）：" +
                "相邻差 ${f2(dAdj)} 同奇偶差 ${f2(dPar)} 交替比 ${f2(ratio)}" +
                "（≈2 平滑 / ≈0 逐帧交替；步长必须=1 才作数）",
        )
    }

    private fun meanAbsDiff(a: FloatArray, b: FloatArray): Double {
        val n = minOf(a.size, b.size)
        if (n == 0) return 0.0
        var s = 0.0
        for (i in 0 until n) s += kotlin.math.abs(a[i] - b[i])
        return s / n
    }

    private fun f2(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
