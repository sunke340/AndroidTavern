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
import androidx.compose.ui.unit.IntSize
import app.tavern.data.log.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 玻璃区"逐帧闪烁"探针（`apk-m289` 起）。
 *
 * ## 为什么需要它
 *
 * 用户报"液态玻璃下方有内容滑过时，折射轻微闪烁"。30fps 录屏**看不见**它：按 30fps 逐帧分析
 * 时，磨砂区对齐后的残差在空间上平滑（无 8px 网格峰）、时间上方向一致（交替指数为正）。
 * 而 120Hz 屏幕上的逐帧交替，30fps 采样会把它伪装成平滑变化。所以必须直接抓显示帧。
 *
 * ## 三个指标
 *
 * 设 `d[i] = f[i] - f[i-1]`（逐像素，取亮度）：
 *
 * 1. **交替比** `R = mean|f[i]-f[i-2]| / mean|f[i]-f[i-1]| = mean|d[i]+d[i-1]| / mean|d[i]|`
 *    - 匀速平移 → `d[i] ≈ d[i-1]` → **R ≈ 2**；
 *    - 逐帧交替（A/B/A/B）→ `d[i] ≈ -d[i-1]` → **R ≈ 0**；
 *    - 互不相关 → R ≈ 1.41。
 * 2. **反相关** `C = mean(sign(d[i]) · sign(d[i-1]))`：平滑 +0.3…+0.8；逐帧来回跳 −0.5…−1。
 * 3. **位移序列**：相邻两帧的垂直位移（行均值剖面的互相关）。滚动应该是同号、量级相近；
 *    逐帧来回跳会看到正负交替。
 *
 * ## 怎么用
 *
 * 每次进程只跑一次：打开一个聊天、**持续滑动列表 2–3 秒**，探针自动抓约 72 帧玻璃区中间那块
 * （`PixelCopy` 取合成后的窗口画面），算完打一行 `tag=glass` 的 `闪烁探针 …`。
 * 逐帧取像素放在后台线程，尽量不拖慢被测量的帧。
 *
 * ⚠️ 排查完把 [Enabled] 置 false（或整文件删掉）。
 */
internal object GlassProbe {

    /** 排查总开关：出结论后置 false（2026-12-03 已结：平台固有，见接手卡）。 */
    private const val Enabled = false

    /** 0 = 还没开始；1 = 运动段抓完、等静止对照；2 = 全部完成。 */
    private var phase = 0

    /** 玻璃区在窗口里的位置（由 `ChatScreen` 的输入区上报）。 */
    var rectInWindow: Rect? = null

    private const val TargetFrames = 72

    /** 静止对照的帧数：用来排除"PixelCopy 自己在两块缓冲间交替"这种采集假象。 */
    private const val StaticFrames = 24
    private const val MaxFrames = 240
    private const val MaxMillis = 4_000L
    private const val MaxInFlight = 3

    /** 亮度取样步长（每 [Step] 个像素取一个）。 */
    private const val Step = 2

    /** 滑动开始：抓运动段。 */
    suspend fun onScrollStart(view: View) {
        if (!Enabled || phase != 0) return
        val rect = rectInWindow ?: return
        if (rect.width() < 64 || rect.height() < 32) return
        // 只取玻璃区中间 60%×70%：用户说的就是中间；也把每帧拷贝量降下来，才追得上 120Hz。
        val ix = (rect.width() * 0.2f).toInt()
        val iy = (rect.height() * 0.15f).toInt()
        val core = Rect(rect.left + ix, rect.top + iy, rect.right - ix, rect.bottom - iy)
        if (core.width() < 64 || core.height() < 32) return
        val window = view.context.findActivity()?.window ?: return
        phase = 1
        runCatching { capture(window, core, TargetFrames, "运动") }.onFailure { e ->
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLog.e("glass", "闪烁探针失败 ${e.javaClass.simpleName}", e)
        }
    }

    /**
     * 滑动结束：抓一段**静止对照**。
     *
     * 为什么要这一段：`PixelCopy` 取的是窗口合成后的画面，如果它自己在两块缓冲之间交替，
     * 会造出"逐帧交替"的假象。静止时真实画面不变，这时还算出交替就是采集的问题；
     * 算不出来，运动段那个 −0.33 的反相关就是真的。
     */
    suspend fun onScrollEnd(view: View) {
        if (!Enabled || phase != 1) return
        phase = 2
        val rect = rectInWindow ?: return
        if (rect.width() < 64 || rect.height() < 32) return
        val ix = (rect.width() * 0.2f).toInt()
        val iy = (rect.height() * 0.15f).toInt()
        val core = Rect(rect.left + ix, rect.top + iy, rect.right - ix, rect.bottom - iy)
        if (core.width() < 64 || core.height() < 32) return
        val window = view.context.findActivity()?.window ?: return
        kotlinx.coroutines.delay(300) // 等惯性滑完
        runCatching { capture(window, core, StaticFrames, "静止对照") }.onFailure { e ->
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppLog.e("glass", "闪烁探针失败 ${e.javaClass.simpleName}", e)
        }
    }

    private suspend fun capture(window: Window, rect: Rect, target: Int, label: String) {
        val w = rect.width()
        val h = rect.height()
        val handler = Handler(Looper.getMainLooper())
        val shots = ArrayList<Pair<Int, Bitmap>>(target)
        val inFlight = intArrayOf(0)
        var frame = 0
        val startedAt = SystemClock.elapsedRealtime()
        while (shots.size < target &&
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
                            shots.add(index to bitmap)
                        } else {
                            bitmap.recycle()
                        }
                    },
                    handler,
                )
            }.isSuccess
            if (!requested) {
                inFlight[0] -= 1
                bitmap.recycle()
            }
        }
        val deadline = SystemClock.elapsedRealtime() + 500
        while (inFlight[0] > 0 && SystemClock.elapsedRealtime() < deadline) {
            withFrameNanos { }
        }
        val sorted = shots.sortedBy { it.first }
        // 取像素 + 统计都放后台：`getPixels` 每帧几十万像素，放主线程会把被测量的帧拖慢。
        val line = withContext(Dispatchers.Default) { analyse(sorted, frame, w, h, label) }
        AppLog.i("glass", line)
        sorted.forEach { runCatching { it.second.recycle() } }
    }

    private fun analyse(
        shots: List<Pair<Int, Bitmap>>,
        seen: Int,
        w: Int,
        h: Int,
        label: String,
    ): String {
        if (shots.size < 8) return "闪烁探针[$label] 采集太少（${shots.size}/$seen 帧），跳过"
        val sw = w / Step
        val sh = h / Step
        val lum = ArrayList<Pair<Int, FloatArray>>(shots.size)
        for ((index, bitmap) in shots) lum.add(index to luma(bitmap, sw, sh))
        var adjacent = 0.0
        var adjacentN = 0
        var parity = 0.0
        var parityN = 0
        var corr = 0.0
        var corrN = 0
        for (i in 2 until lum.size) {
            val (i0, a) = lum[i]
            val (i1, b) = lum[i - 1]
            val (i2, c) = lum[i - 2]
            if (i0 - i1 != 1) continue
            adjacent += meanAbsDiff(a, b)
            adjacentN += 1
            if (i0 - i2 == 2) {
                parity += meanAbsDiff(a, c)
                parityN += 1
                corr += signCorr(prev = c, mid = b, cur = a)
                corrN += 1
            }
        }
        if (adjacentN == 0 || parityN == 0) {
            return "闪烁探针[$label] 没有连续帧对（采集 ${lum.size}/$seen），跳过"
        }
        val dAdj = adjacent / adjacentN
        val dPar = parity / parityN
        val ratio = if (dAdj > 1e-4) dPar / dAdj else -1.0
        val anti = if (corrN > 0) corr / corrN else 0.0
        val gaps = lum.zipWithNext { x, y -> y.first - x.first }
        val step = if (gaps.isEmpty()) 0 else gaps.sorted()[gaps.size / 2]
        val shifts = shiftSeries(lum, sh, limit = 18)
        return "闪烁探针[$label] 区域=${w}x$h 采集 ${lum.size}/$seen 帧" +
            "（步长中位 $step，连续对 $adjacentN / 隔两帧对 $parityN）：" +
            "相邻差 ${f2(dAdj)} 同奇偶差 ${f2(dPar)} 交替比 ${f2(ratio)} 反相关 ${f2(anti)}" +
            "（交替比≈2 平滑 / ≈0 逐帧交替；步长必须=1 才作数）" +
            " 位移=${shifts}"
    }

    /** 相邻两帧的垂直位移（行均值剖面互相关，正 = 内容向上走）。 */
    private fun shiftSeries(lum: List<Pair<Int, FloatArray>>, sh: Int, limit: Int): String {
        val profiles = lum.map { (_, a) ->
            val p = FloatArray(sh)
            var k = 0
            while (k < sh) {
                var s = 0.0f
                var x = 0
                while (x < a.size / sh) {
                    s += a[k * (a.size / sh) + x]
                    x += 1
                }
                p[k] = s / (a.size / sh).coerceAtLeast(1)
                k += 1
            }
            p
        }
        val out = ArrayList<String>()
        for (i in 1 until profiles.size) {
            if (lum[i].first - lum[i - 1].first != 1) continue
            val a = profiles[i - 1]
            val b = profiles[i]
            var best = -2.0
            var bestD = 0
            for (d in -20..20) {
                var sum = 0.0
                var sa = 0.0
                var sb = 0.0
                var n = 0
                var y = 0
                while (y < sh) {
                    val y2 = y + d
                    if (y2 in 0 until sh) {
                        sum += a[y] * b[y2]
                        sa += a[y] * a[y]
                        sb += b[y2] * b[y2]
                        n += 1
                    }
                    y += 1
                }
                if (n > 4) {
                    val c = sum / (kotlin.math.sqrt(sa * sb) + 1e-6)
                    if (c > best) {
                        best = c
                        bestD = d
                    }
                }
            }
            out.add((bestD * Step).toString())
            if (out.size >= limit) break
        }
        return out.toString()
    }

    private fun luma(bitmap: Bitmap, sw: Int, sh: Int): FloatArray {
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

    private fun meanAbsDiff(a: FloatArray, b: FloatArray): Double {
        val n = minOf(a.size, b.size)
        if (n == 0) return 0.0
        var s = 0.0
        for (i in 0 until n) s += kotlin.math.abs(a[i] - b[i])
        return s / n
    }

    /** d[i] 与 d[i-1] 的符号一致性：正 = 同向（平滑），负 = 来回跳。 */
    private fun signCorr(prev: FloatArray, mid: FloatArray, cur: FloatArray): Double {
        val n = minOf(prev.size, mid.size, cur.size)
        if (n == 0) return 0.0
        var s = 0.0
        for (i in 0 until n) {
            val d1 = cur[i] - mid[i]
            val d0 = mid[i] - prev[i]
            s += kotlin.math.sign(d1 * d0)
        }
        return s / n
    }

    private fun f2(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

/**
 * 磨砂层**每帧重录耗时**的看门人（`apk-m296` 起，纯诊断）。
 *
 * 为什么需要它：`FrostScale` 从 4 降到 1 是"去掉 1/N 栅格化"的对照实验，代价是磨砂层面积 ×16。
 * 只问"闪不闪"不足以决定这个代价能不能接受，所以同一版把每帧 `recordFrostOf` 的耗时段成
 * 窗口打出来：`tag=glass 磨砂重录[窗口] 帧=N 平均=…ms 最长=…ms 层=WxH scale=…`。
 *
 * - 每满 1 秒或滚动结束时汇总一行（120Hz 下逐帧记会自己把日志写爆）；
 * - 只在真的录过（帧数 > 0）时才打；
 * - 结论出来跟着 [GlassProbe] 一起关掉（`Enabled = false`）。
 */
internal object FrostCostWatch {

    /** 诊断开关：查完置 false（同上）。 */
    private const val Enabled = false

    private var frames = 0
    private var totalMs = 0.0
    private var maxMs = 0.0
    private var layerW = 0
    private var layerH = 0
    private var windowStartedAt = 0L

    /** 每录完一帧叫一次（`DetailPage` 的 `drawWithContent` 里）。
     *
     * 名字刻意不叫 `record`：`tools/check-ui-invariants.sh` 的 INV-04 会把所有 `.record(` +
     * 两个顶层逗号当成"四参数 GraphicsLayer.record"（那是真陷阱，不能放松判据），
     * 这里换个名字比放宽检查划算。
     */
    fun add(ms: Double, contentSize: IntSize) {
        if (!Enabled) return
        if (frames == 0) windowStartedAt = SystemClock.elapsedRealtime()
        frames += 1
        totalMs += ms
        if (ms > maxMs) maxMs = ms
        // 层尺寸跟 `recordFrostOf` 的算法一致（整数除法），日志里能直接看出这一版是不是全分辨率
        layerW = (contentSize.width / FrostScale).toInt().coerceAtLeast(1)
        layerH = (contentSize.height / FrostScale).toInt().coerceAtLeast(1)
        if (SystemClock.elapsedRealtime() - windowStartedAt >= 1_000L) flush("1s")
    }

    /** 汇总并清空当前窗口；滚动结束时由 `ChatScreen` 主动叫一次，尾巴不会丢。 */
    fun flush(reason: String) {
        if (!Enabled || frames == 0) return
        AppLog.i(
            "glass",
            "磨砂重录[$reason] 帧=$frames 平均=${oneDecimal(totalMs / frames)}ms " +
                "最长=${oneDecimal(maxMs)}ms 层=${layerW}x${layerH} scale=$FrostScale",
        )
        frames = 0
        totalMs = 0.0
        maxMs = 0.0
    }

    private fun oneDecimal(v: Double): Double = (v * 10.0).toLong() / 10.0
}
