package app.tavern.core.lorebook

import app.tavern.core.model.BookOverride
import kotlin.test.Test
import kotlin.test.assertEquals

class BookSelectionTest {

    @Test
    fun `书级 会话优先于卡 再退回默认`() {
        assertEquals(true, BookLayers(BookOverride(enabled = true), BookOverride(enabled = false)).enabled(false))
        assertEquals(false, BookLayers(null, BookOverride(enabled = false)).enabled(true))
        assertEquals(true, BookLayers(null, null).enabled(true))
        // 会话没写书级（null）就继续看卡
        assertEquals(false, BookLayers(BookOverride(entries = mapOf(1 to true)), BookOverride(enabled = false)).enabled(true))
    }

    @Test
    fun `条目级 会话优先于卡 再退回文件默认`() {
        val session = BookOverride(entries = mapOf(1 to false, 2 to true))
        val card = BookOverride(entries = mapOf(1 to true, 3 to false))
        val layers = BookLayers(session, card)

        assertEquals(false, layers.entry(1, fallback = true))
        assertEquals(true, layers.entry(2, fallback = false))
        assertEquals(false, layers.entry(3, fallback = true))
        // 两层都没改：用文件里的值
        assertEquals(true, layers.entry(4, fallback = true))
        assertEquals(false, layers.entry(4, fallback = false))
        assertEquals(null, layers.entryOrNull(4))
    }

    @Test
    fun `全局书 显式覆盖压过选择集合 集合压过书自身开关`() {
        val on = BookLayers(BookOverride(enabled = true))
        val off = BookLayers(BookOverride(enabled = false))
        // 显式 true 即使不在选择集合里也生效
        assertEquals(true, globalBookEnabled("A", on, onlyBookNames = emptySet(), fallback = false))
        // 显式 false 即使在集合里也关掉
        assertEquals(false, globalBookEnabled("A", off, onlyBookNames = setOf("A"), fallback = true))
        // 没有显式覆盖：看集合
        assertEquals(true, globalBookEnabled("A", BookLayers(), onlyBookNames = setOf("A"), fallback = false))
        assertEquals(false, globalBookEnabled("A", BookLayers(), onlyBookNames = emptySet(), fallback = true))
        // 集合是 null = 跟随书自身开关
        assertEquals(true, globalBookEnabled("A", BookLayers(), onlyBookNames = null, fallback = true))
        assertEquals(false, globalBookEnabled("A", BookLayers(), onlyBookNames = null, fallback = false))
    }
}
