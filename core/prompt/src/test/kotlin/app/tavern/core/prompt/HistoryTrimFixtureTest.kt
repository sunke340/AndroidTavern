package app.tavern.core.prompt

import app.tavern.core.model.ChatMessage
import app.tavern.core.model.ChatRole
import app.tavern.core.preset.PresetDefaults
import app.tavern.core.tokenizer.Tokens
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * R8：按预算裁剪历史（ST 式）。夹具 `P1-6-history-trim` 是原版 1.19.1 实录：
 * 上下文 600 / 回复 100（预算 500），20 轮种子消息，其中第 4 轮是一条超长消息。
 * 原版从最新往旧放、放不下就停，所以只保留了最后一段后缀（第 4 轮用户消息被裁掉）。
 */
class HistoryTrimFixtureTest {

    private val fixture = Fixtures.load("P1-6-history-trim")

    @Test
    fun `按预算裁出的历史与原版逐条相等`() {
        assertTrue(fixture.userTurns.isNotEmpty(), "夹具缺少 userTurns")
        val history = buildList {
            add(ChatMessage(ChatRole.Assistant, "FIRST-OMEGA"))
            fixture.userTurns.forEachIndexed { index, turn ->
                add(ChatMessage(ChatRole.User, turn))
                // 最后一轮是"刚要发出去"的那条：它的助手回复还不存在
                if (index != fixture.userTurns.lastIndex) {
                    add(ChatMessage(ChatRole.Assistant, "ok"))
                }
            }
        }
        val budget = fixture.tokenBudget ?: error("夹具缺少 maxPromptTokens")

        val reports = mutableListOf<HistoryTrimReport>()
        val actual = PromptBuilder().build(
            character = syntheticCard,
            userName = fixture.userName,
            history = history,
            order = fixture.promptOrder.ifEmpty { PresetDefaults.ORDER },
            tokenBudget = budget,
            // 原版对每条消息的计费：3（每条固定）+ 角色名 + 正文（server 端 countTokensOpenAIAsync
            // 的规则；整批还有 3 token 收尾，这里不用它 —— 夹具的裁定边界不受这 3 影响）。
            countTokens = { message ->
                Tokens.count("gpt-4-turbo", message.role.name.lowercase()) +
                    Tokens.count("gpt-4-turbo", message.content) + 3
            },
            onHistoryTrim = { reports += it },
        )

        // 报告（2026-12-01）：真机上要靠这几个数判断"预算太大所以没裁"还是"裁剪没跑"。
        // 夹具是"确实裁过"的那种：保留的严格少于全量，且保留的 token 不超过剩余预算。
        val trim = reports.single()
        assertTrue(trim.total == history.size, "报告总数应等于送进去的历史条数：$trim")
        assertTrue(trim.kept in 1 until trim.total, "夹具应当裁掉一部分：$trim")
        val historyBudget = trim.historyBudget ?: error("夹具给了预算，报告里不该是 null")
        assertTrue(trim.keptTokens <= historyBudget, "保留的历史超预算：$trim")

        if (actual != fixture.messages) {
            val report = buildString {
                appendLine("消息数 actual=${actual.size} expected=${fixture.messages.size}（预算 $budget）")
                for (i in 0 until maxOf(actual.size, fixture.messages.size)) {
                    val a = actual.getOrNull(i)
                    val e = fixture.messages.getOrNull(i)
                    if (a != e) {
                        appendLine("--- [$i]")
                        appendLine("  actual  : ${a?.role} ${a?.content}")
                        appendLine("  expected: ${e?.role} ${e?.content}")
                    }
                }
            }
            throw AssertionError(report)
        }
    }
}
