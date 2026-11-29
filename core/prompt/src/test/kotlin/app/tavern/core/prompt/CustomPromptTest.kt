package app.tavern.core.prompt

import app.tavern.core.preset.PromptOrderEntry
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * R7：预设里新增的自定义提示词会按 `prompt_order` 的位置发出去。
 *
 * 原版里 `prompts[].content` 不为空的条目都会进 system 消息 —— 已知的注入点由
 * PromptBuilder 的专门分支处理，未知 identifier 走"按正文发"这条。
 */
class CustomPromptTest {

    @Test
    fun `自定义提示词按顺序发出 且注入点不会变成空消息`() {
        val order = listOf(
            PromptOrderEntry("main", true),
            PromptOrderEntry("custom-rules", true),
            PromptOrderEntry("chatHistory", true),
        )
        val prompts = mapOf(
            "main" to "MAIN",
            "custom-rules" to "规则：{{char}} 与 {{user}} 的对话",
        )
        val history = listOf(
            app.tavern.core.model.ChatMessage(app.tavern.core.model.ChatRole.User, "hi"),
        )
        val actual = PromptBuilder().build(
            syntheticCard,
            userName = "小周",
            history = history,
            order = order,
            prompts = prompts,
        )

        val contents = actual.map { it.content }
        assertEquals(true, contents.contains("规则：Synthetic 与 小周 的对话"))
        // 注入点没正文：不能凭空多出一条空 system
        assertEquals(false, contents.any { it.isBlank() })
    }
}
