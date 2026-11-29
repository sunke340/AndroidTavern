package app.tavern

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import app.tavern.core.card.CharacterCard
import app.tavern.core.card.PngCard
import app.tavern.data.cards.CardRepository
import app.tavern.data.log.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * 从零新建角色卡（R7 / 2026-11-30 第 13 条）：
 * 相册图 → 转 PNG → 套一份只有名字的卡片 JSON → 落盘成一张正常卡。
 *
 * 为什么单独一个类：`ChatViewModel` 已经是棘轮盯着的上帝类，这段是纯 Android 端工作
 * （ContentResolver + Bitmap），和"状态机"无关。VM 只负责起协程、刷新列表、打开编辑页。
 *
 * 图片统一用 `Bitmap.compress(PNG)` 重编码：相册里可能是 JPEG/WebP，而卡必须是 PNG
 * （卡片数据写在 PNG 的 `tEXt` chunk 里）。新卡没有需要保留的原图元数据，重编码是安全的。
 */
class CardCreator(
    private val resolver: ContentResolver,
    private val cards: CardRepository,
) {
    /** @return 新卡的文件名 id；读图/编码/写盘任一步失败返回 null。 */
    suspend fun createFromImage(uri: Uri, name: String = "新角色卡"): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = resolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("读不到图片")
                val bitmap = BitmapFactory.decodeByteArray(source, 0, source.size)
                    ?: error("这不是图片")
                val png = ByteArrayOutputStream().use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) error("转 PNG 失败")
                    out.toByteArray()
                }
                val card = CharacterCard.fromJson("{\"name\":\"$name\"}")
                val written = PngCard.write(png, card)
                cards.saveNew(written, name)
            }.onFailure { AppLog.e("card", "新建卡失败", it) }.getOrNull()
        }
}
