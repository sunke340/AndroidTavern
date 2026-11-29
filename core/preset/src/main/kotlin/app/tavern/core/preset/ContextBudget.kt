package app.tavern.core.preset

/**
 * 上下文长度与"提示词能用多少"的换算。
 *
 * 原版（`script.js:4560` → `getMaxPromptTokens()`）：
 * `可用的提示词预算 = 上下文长度 − 最大回复长度`，世界书预算再按它的百分比算。
 * 上下文长度来自预设的 `openai_max_context`（默认 4095）；回复长度来自 `openai_max_tokens`。
 *
 * 本项目在此之上多一层：模型档案可以覆盖上下文长度（手机直连，同一套预设可能配不同上下文的模型）。
 * 优先级：**档案 > 预设 > 默认**。
 */
public const val DEFAULT_CONTEXT_TOKENS: Int = 4095

/** 解析这一轮真正可用的上下文长度（输入 + 输出合计）。 */
public fun resolveContextTokens(profileContext: Int?, presetContext: Int?): Int =
    profileContext?.takeIf { it > 0 }
        ?: presetContext?.takeIf { it > 0 }
        ?: DEFAULT_CONTEXT_TOKENS

/**
 * 提示词可用的 token 数 = 上下文 − 最大回复；`null` / 0 的回复长度表示"不限"，按 0 减。
 * 至少留 1，避免预算算出 0 之后所有世界书条目都被判成溢出。
 */
public fun promptBudgetTokens(contextTokens: Int, maxResponseTokens: Int?): Int =
    (contextTokens - (maxResponseTokens?.takeIf { it > 0 } ?: 0)).coerceAtLeast(1)
