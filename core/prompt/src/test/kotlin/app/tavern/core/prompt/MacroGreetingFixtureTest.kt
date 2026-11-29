package app.tavern.core.prompt

import app.tavern.core.model.ChatMessage
import app.tavern.core.model.ChatRole
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * R4：第一条消息（开场白）里的宏会被替换。
 *
 * 夹具 `P0-5-macros` 是 2026-11-30 从原版 1.19.1 实录的：把内存里的 `chat[0].mes` 改成
 * `<user> 和 {{user}} 在跟 <BOT> 与 {{char}} 说话；<CHAR>、<CHARIFNOTGROUP>。`，
 * 用户名设成「小周」再 Generate。原版拼提示词前会重新 `substituteParams(chat[0].mes)`
 * （script.js:4490），所以请求里的第一条已经是替换后的文本。
 */
class MacroGreetingFixtureTest {
    private val fixture = Fixtures.load("P0-5-macros")
    private val definition = syntheticCard

    private val rawGreeting =
        "<user> 和 {{user}} 在跟 <BOT> 与 {{char}} 说话；<CHAR>、<CHARIFNOTGROUP>。"

    @Test
    fun `开场白里的旧式宏与原版逐条相等`() {
        val history = listOf(ChatMessage(role = ChatRole.Assistant, content = rawGreeting))
        val actual = PromptBuilder().build(definition, fixture.userName, history)

        if (actual != fixture.messages) {
            val report = buildString {
                appendLine("消息数与夹具不一致：actual=${actual.size} expected=${fixture.messages.size}")
                for (i in 0 until maxOf(actual.size, fixture.messages.size)) {
                    val a = actual.getOrNull(i)
                    val e = fixture.messages.getOrNull(i)
                    if (a != e) {
                        appendLine("--- [$i] 不一致")
                        appendLine("  actual  : ${a?.role} ${a?.content}")
                        appendLine("  expected: ${e?.role} ${e?.content}")
                    }
                }
            }
            throw AssertionError(report)
        }
    }

    @Test
    fun `尖括号宏大小写不敏感 且不碰其它尖括号文本`() {
        val text = "<user>|<User>|<BOT>|<bot>|<CHAR>|<CHARIFNOTGROUP>|<GROUP>|<b>粗</b>"
        val actual = substituteMacros(text, "青禾", "小周")

        assertEquals(
            "小周|小周|青禾|青禾|青禾|青禾|<GROUP>|<b>粗</b>",
            actual,
        )
    }

    @Test
    fun `花括号宏与 CRLF 仍按原样处理`() {
        assertEquals("青禾 与 小周", substituteMacros("{{char}} 与 {{user}}\r\n", "青禾", "小周").trim())
    }
}
