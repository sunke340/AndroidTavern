package app.tavern

import app.tavern.core.lorebook.LorebookEntry
import app.tavern.data.log.AppLog
import app.tavern.data.worldinfo.WorldBookRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 世界书条目编辑（R7，2026-11-30）：全局书的正文/关键字/顺序/开关，含新增与删除。
 *
 * 单独一个类的原因和 `ScopedBooksController` 一样：这套是"草稿 → 保存 → 重新读文件"的
 * 独立流程，塞进 `ChatViewModel` 会让棘轮再涨 90 行。VM 只传 5 个 lambda 进来。
 *
 * 卡内嵌书不进这里：它写在卡 PNG 里，改它要走卡编辑那条（备份 + 校验），另说。
 */
class WorldBookEntryEditor(
    private val state: () -> UiState,
    private val update: ((UiState) -> UiState) -> Unit,
    /** 当前打开的那本全局书的条目（`openBook` 的缓存）；没开书时为 null。 */
    private val currentBookEntries: () -> List<LorebookEntry>?,
    private val worldBooks: WorldBookRepository,
    /** 重新读一遍这本书（VM 的 `loadWorldBook`）。 */
    private val reloadBook: suspend (String) -> Unit,
    private val closeEntryDetail: () -> Unit,
    private val coroutineScope: CoroutineScope,
    private val onNotice: (String) -> Unit,
) {

    /** [uid] 为 null = 新增。 */
    fun open(uid: Int?) {
        val name = state().nav.worldBookView?.name ?: return
        val existing = uid?.let { id -> currentBookEntries()?.firstOrNull { it.uid == id } }
        val draft = if (existing == null) {
            WorldBookEntryDraft(
                bookName = name,
                uid = null,
                keysText = "",
                content = "",
                orderText = "100",
                enabled = true,
            )
        } else {
            WorldBookEntryDraft(
                bookName = name,
                uid = existing.uid,
                keysText = existing.keys.joinToString(", "),
                content = existing.content,
                orderText = existing.order.toString(),
                enabled = !existing.disabled,
            )
        }
        update { it.copy(edit = it.edit.copy(worldBookEntryDraft = draft)) }
        AppLog.i("wi", "编辑条目 $name#${uid ?: "新"}")
    }

    fun close() {
        update { it.copy(edit = it.edit.copy(worldBookEntryDraft = null)) }
    }

    fun edit(transform: (WorldBookEntryDraft) -> WorldBookEntryDraft) {
        update { current ->
            current.copy(
                edit = current.edit.copy(
                    worldBookEntryDraft = current.edit.worldBookEntryDraft?.let(transform),
                ),
            )
        }
    }

    /** 保存：缺 uid 走新增（仓库分配 uid），否则改写这一条。 */
    fun save() {
        val draft = state().edit.worldBookEntryDraft ?: return
        val keys = draft.keysText.split(',', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val entry = LorebookEntry(
            uid = draft.uid ?: 0,
            keys = keys,
            content = draft.content,
            order = draft.orderText.trim().toIntOrNull() ?: 100,
            disabled = !draft.enabled,
        )
        coroutineScope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (draft.uid == null) {
                    worldBooks.addEntry(draft.bookName, entry) != null
                } else {
                    worldBooks.saveEntry(draft.bookName, entry)
                }
            }
            if (!ok) {
                onNotice("保存失败：书文件读不出来")
                return@launch
            }
            reloadBook(draft.bookName)
            close()
            closeEntryDetail()
            onNotice(if (draft.uid == null) "已新增条目" else "已保存条目")
            AppLog.i("wi", "保存条目 ${draft.bookName}#${draft.uid ?: "新"}")
        }
    }

    /** 删除当前编辑的条目。 */
    fun delete() {
        val draft = state().edit.worldBookEntryDraft ?: return
        val uid = draft.uid ?: return
        coroutineScope.launch {
            val ok = withContext(Dispatchers.IO) { worldBooks.deleteEntry(draft.bookName, uid) }
            if (!ok) {
                onNotice("删除失败：条目可能已经不在了")
                return@launch
            }
            reloadBook(draft.bookName)
            close()
            closeEntryDetail()
            onNotice("已删除条目")
            AppLog.i("wi", "删除条目 ${draft.bookName}#$uid")
        }
    }
}
