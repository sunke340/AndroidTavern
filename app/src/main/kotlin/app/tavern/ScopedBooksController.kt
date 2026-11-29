package app.tavern

import app.tavern.core.card.CharacterCard
import app.tavern.core.card.bookEntries
import app.tavern.core.model.BookOverride
import app.tavern.core.model.CARD_BOOK_KEY
import app.tavern.core.model.ConfigOverride
import app.tavern.data.config.ConfigOverrideRepository
import app.tavern.data.log.AppLog
import app.tavern.data.worldinfo.WorldBookRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 会话 / 卡层级的**世界书配置**（R3，2026-11-30）。
 *
 * 为什么单独一个类：这部分逻辑有 10 个动作、两层继承、还要读写 prefs，塞进 `ChatViewModel`
 * 会让上帝类再涨 200 行（棘轮会红）。控制器只依赖"当前状态 + 两个仓库 + 一个协程作用域"，
 * 页面通过 `viewModel.scopedBooks.*` 调。
 *
 * 语义：书级 + 条目级都是 **会话 > 卡 > 全局/文件**；null/缺席 = 跟随，只有用户真改过的条目
 * 才写进 `ConfigOverride.bookOverrides`。旧 `CardBookOverride`（按卡的 off/forcedOn）
 * 作为卡层文件回退，不需要迁移就还能读。
 */
class ScopedBooksController(
    private val state: () -> UiState,
    private val update: ((UiState) -> UiState) -> Unit,
    private val sessionId: () -> String?,
    private val cardId: () -> String?,
    private val currentCard: () -> CharacterCard?,
    private val configOverrides: ConfigOverrideRepository,
    private val worldBooks: WorldBookRepository,
    private val coroutineScope: CoroutineScope,
    private val onNotice: (String) -> Unit,
) {

    fun openScope(scope: ConfigScope) {
        update { it.copy(nav = it.nav.copy(worldBookScope = scope, scopedBook = null)) }
        AppLog.i("wi", "开书单 scope=$scope")
    }

    fun closeScope() {
        update { it.copy(nav = it.nav.copy(worldBookScope = null, scopedBook = null)) }
    }

    /** 书单里点某一本：内嵌书用 [CARD_BOOK_KEY]，全局书用书名。 */
    fun openBook(key: String) {
        val scope = state().nav.worldBookScope ?: return
        coroutineScope.launch {
            val view = withContext(Dispatchers.IO) { buildView(scope, key) } ?: return@launch
            update { it.copy(nav = it.nav.copy(scopedBook = view)) }
            AppLog.i("wi", "开书 ${view.title} scope=$scope 条目=${view.entries.size}")
        }
    }

    fun closeBook() {
        update { it.copy(nav = it.nav.copy(scopedBook = null)) }
    }

    /** 书单页的数据：内嵌书（有才列）+ 每本全局书，开关显示**该层生效值**。 */
    fun rows(scope: ConfigScope): List<ScopedBookRow> {
        val st = state()
        val rows = ArrayList<ScopedBookRow>()
        val embeddedCount = (st.detail?.bookEntries ?: currentCard()?.bookEntries()).orEmpty().size
        if (embeddedCount > 0) {
            rows += ScopedBookRow(
                key = CARD_BOOK_KEY,
                title = "内嵌世界书",
                entryCount = embeddedCount,
                enabled = effectiveBookEnabled(scope, CARD_BOOK_KEY, fallback = true),
                embedded = true,
            )
        }
        val only = when (scope) {
            ConfigScope.Session -> st.config.sessionOverride.worldBookNames
                ?: st.config.cardOverride.worldBookNames
            ConfigScope.Card -> st.config.cardOverride.worldBookNames
        }
        st.worldBooks.forEach { ref ->
            val fallback = only?.contains(ref.name) ?: ref.enabled
            rows += ScopedBookRow(
                key = ref.name,
                title = ref.name,
                entryCount = ref.entryCount,
                enabled = effectiveBookEnabled(scope, ref.name, fallback),
                embedded = false,
            )
        }
        return rows
    }

    fun setRowEnabled(key: String, enabled: Boolean) {
        val scope = state().nav.worldBookScope ?: return
        coroutineScope.launch {
            mutateBook(scope, key) { (it ?: BookOverride()).copy(enabled = enabled) }
        }
    }

    fun setEntryEnabled(uid: Int, enabled: Boolean) {
        val view = state().nav.scopedBook ?: return
        coroutineScope.launch {
            mutateBook(view.scope, view.key) {
                val base = it ?: BookOverride()
                base.copy(entries = base.entries + (uid to enabled))
            }
        }
    }

    /** 这一本恢复跟随（清掉当前层的书级 + 条目级覆盖）。 */
    fun resetBook() {
        val view = state().nav.scopedBook ?: return
        coroutineScope.launch { mutateBook(view.scope, view.key) { null } }
    }

    /** 整个作用域恢复跟随（书单页右上菜单）。 */
    fun resetScope() {
        val scope = state().nav.worldBookScope ?: return
        coroutineScope.launch {
            val apply: (ConfigOverride) -> ConfigOverride = {
                it.copy(bookOverrides = null, worldBookNames = null)
            }
            save(scope, apply)
            update { st ->
                st.copy(
                    config = if (scope == ConfigScope.Session) {
                        st.config.copy(sessionOverride = apply(st.config.sessionOverride))
                    } else {
                        st.config.copy(cardOverride = apply(st.config.cardOverride))
                    },
                )
            }
            onNotice("已恢复跟随上级")
            AppLog.i("wi", "世界书恢复跟随 scope=$scope")
        }
    }

    // ---- 内部 --------------------------------------------------------------

    private fun effectiveBookEnabled(scope: ConfigScope, key: String, fallback: Boolean): Boolean {
        val st = state()
        val session = st.config.sessionOverride.bookOverrides?.get(key)?.enabled
        val card = st.config.cardOverride.bookOverrides?.get(key)?.enabled
        return when (scope) {
            ConfigScope.Session -> session ?: card ?: fallback
            ConfigScope.Card -> card ?: fallback
        }
    }

    private fun effectiveEntry(scope: ConfigScope, key: String, uid: Int, fallback: Boolean): Boolean {
        val st = state()
        val session = st.config.sessionOverride.bookOverrides?.get(key)?.entries?.get(uid)
        val card = st.config.cardOverride.bookOverrides?.get(key)?.entries?.get(uid)
        return when (scope) {
            ConfigScope.Session -> session ?: card ?: fallback
            ConfigScope.Card -> card ?: fallback
        }
    }

    private fun buildView(scope: ConfigScope, key: String): ScopedBookView? {
        if (key == CARD_BOOK_KEY) {
            val st = state()
            val source = st.detail?.bookEntries ?: currentCard()?.bookEntries().orEmpty()
            if (source.isEmpty()) return null
            val entries = source.map { entry ->
                // 旧 CardBookOverride 是"卡层"的历史形态：合成成 fallback，新卡层覆盖再压上去
                val legacy = when {
                    entry.uid in st.bookForced -> true
                    entry.uid in st.bookDisabled -> false
                    else -> entry.enabled
                }
                val enabled = effectiveEntry(scope, key, entry.uid, legacy)
                WorldBookEntryView(
                    uid = entry.uid,
                    title = entry.keys.takeIf { it.isNotEmpty() }?.joinToString(" / ") ?: "条目 ${entry.uid}",
                    keys = entry.keys,
                    preview = entry.content.replace("\n", " ").take(90),
                    enabled = enabled,
                    disabledInFile = !entry.enabled,
                    forcedOn = enabled && !legacy,
                )
            }
            return ScopedBookView(scope, key, "内嵌世界书", embedded = true, entries = entries)
        }
        val book = runCatching { worldBooks.load(key) }.getOrNull() ?: return null
        val disabled = runCatching { worldBooks.disabledEntries(key) }.getOrDefault(emptySet())
        val forced = runCatching { worldBooks.forcedEntries(key) }.getOrDefault(emptySet())
        val entries = book.entries.map { entry ->
            val global = when {
                entry.uid in forced -> true
                entry.uid in disabled -> false
                else -> !entry.disabled
            }
            val enabled = effectiveEntry(scope, key, entry.uid, global)
            WorldBookEntryView(
                uid = entry.uid,
                title = entry.keys.takeIf { it.isNotEmpty() }?.joinToString(" / ") ?: "条目 ${entry.uid}",
                keys = entry.keys,
                preview = entry.content.replace("\n", " ").take(90),
                enabled = enabled,
                disabledInFile = entry.disabled,
                forcedOn = enabled && !global,
            )
        }
        return ScopedBookView(scope, key, key, embedded = false, entries = entries)
    }

    private suspend fun mutateBook(
        scope: ConfigScope,
        key: String,
        transform: (BookOverride?) -> BookOverride?,
    ) {
        val apply: (ConfigOverride) -> ConfigOverride = { cfg ->
            val next = LinkedHashMap(cfg.bookOverrides.orEmpty())
            val updated = transform(next[key])
            if (updated == null || updated.isEmpty) next.remove(key) else next[key] = updated
            cfg.copy(bookOverrides = next.ifEmpty { null })
        }
        save(scope, apply)
        update { st ->
            st.copy(
                config = if (scope == ConfigScope.Session) {
                    st.config.copy(sessionOverride = apply(st.config.sessionOverride))
                } else {
                    st.config.copy(cardOverride = apply(st.config.cardOverride))
                },
            )
        }
        val view = state().nav.scopedBook
        if (view != null && view.scope == scope && view.key == key) {
            update { it.copy(nav = it.nav.copy(scopedBook = buildView(scope, key))) }
        }
    }

    private suspend fun save(scope: ConfigScope, apply: (ConfigOverride) -> ConfigOverride) {
        withContext(Dispatchers.IO) {
            when (scope) {
                ConfigScope.Session -> sessionId()?.let { id ->
                    runCatching {
                        val key = ConfigOverrideRepository.session(id)
                        configOverrides.save(key, apply(configOverrides.load(key)))
                    }.onFailure { AppLog.w("config", "会话世界书写入失败：${it.message}") }
                }

                ConfigScope.Card -> cardId()?.let { id ->
                    runCatching {
                        val key = ConfigOverrideRepository.card(id)
                        configOverrides.save(key, apply(configOverrides.load(key)))
                    }.onFailure { AppLog.w("config", "卡世界书写入失败：${it.message}") }
                }
            }
        }
    }
}
