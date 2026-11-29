package app.tavern.core.preset

import kotlin.test.Test
import kotlin.test.assertEquals

class ContextBudgetTest {

    @Test
    fun `档案优先于预设，预设优先于默认`() {
        assertEquals(128_000, resolveContextTokens(128_000, 8_192))
        assertEquals(8_192, resolveContextTokens(null, 8_192))
        assertEquals(DEFAULT_CONTEXT_TOKENS, resolveContextTokens(null, null))
        // 0 / 负数一律当"没填"，不许变成 0 预算
        assertEquals(8_192, resolveContextTokens(0, 8_192))
        assertEquals(DEFAULT_CONTEXT_TOKENS, resolveContextTokens(-1, null))
    }

    @Test
    fun `预算等于上下文减回复长度`() {
        assertEquals(3_795, promptBudgetTokens(4_095, 300))
        assertEquals(4_095, promptBudgetTokens(4_095, null))
        assertEquals(4_095, promptBudgetTokens(4_095, 0))
        assertEquals(127_700, promptBudgetTokens(128_000, 300))
    }

    @Test
    fun `预算至少留 1`() {
        assertEquals(1, promptBudgetTokens(100, 100))
        assertEquals(1, promptBudgetTokens(100, 500))
    }
}
