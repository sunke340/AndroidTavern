package app.tavern.core.model

/**
 * 一本书在**某一层**（会话 / 角色卡）的覆盖。语义与 [ConfigOverride] 一致：
 * `null` / 缺席 = 跟随下一层；`true` / `false` 才是明确选择。
 *
 * - [enabled]：整本书参不参与。
 * - [entries]：按条目 `uid` 的开关（`true` 强开、`false` 强关）；没有这个 uid = 跟随。
 *
 * 只存用户**真正改过**的条目，不存整本快照 —— 一本 200 条的书整份抄进 prefs 没有意义。
 */
public data class BookOverride(
    public val enabled: Boolean? = null,
    public val entries: Map<Int, Boolean> = emptyMap(),
) {
    public val isEmpty: Boolean get() = enabled == null && entries.isEmpty()
}

/**
 * 内嵌书在 [ConfigOverride.bookOverrides] 里的键。
 *
 * 全局书用书名（导入时的文件名），内嵌书没有名字，用这个常量。书名来自文件名，
 * 不可能等于它（`@` 在 SAF 里通常是非法字符，且这个名字不会来自用户输入）。
 */
public const val CARD_BOOK_KEY: String = "@card"
