package app.tavern.core.prompt

/**
 * 把卡里的 `mes_example` 拆成若干条示例消息。
 *
 * 行为移植自 SillyTavern 1.19.1（AGPL-3.0，<https://github.com/SillyTavern/SillyTavern>）
 * 的 `public/scripts/openai.js`（`setOpenAIMessageExamples`、`parseExampleIntoIndividual`）。
 * 这段逻辑有三个反直觉的地方，都是**有意与原版保持一致**（不是本项目的设计）：
 *
 * 1. **第一行永远被丢掉**。原版假设它必然是 `<START>` 之类的开场标题。
 * 2. **`<START>` 先被换成 `{Example Dialogue:}`**，但那个标记本身不会出现在结果里 ——
 *    它由调用方换成 `[Example Chat]` 后**整块**插在前面（见 [SillyTavernDefaults.EXAMPLE_CHAT]）。
 * 3. **名字前缀被剥掉**，且用的是"删掉第一个出现的 `名字:`"而不是"去前缀"，
 *    所以正文中间出现 `Synthetic:` 也会被吃掉。
 */
internal object ExampleDialogue {
    fun parse(
        raw: String,
        characterName: String,
        userName: String,
        /** 群聊里**保留** `名字:` 前缀（夹具 `P2-1-group-natural`），单聊才剥。 */
        stripNames: Boolean = true,
    ): List<String> {
        if (raw.isBlank()) return emptyList()

        // 原版是先 substituteParams() 再解析，所以这里也先做宏替换——
        // 否则按名字判断块边界时，永远匹配不到 "{{user}}:" 这种原文。
        val normalized = raw
            .replace("{{char}}", characterName)
            .replace("{{user}}", userName)
            // 旧式尖括号宏（原版 macros.js 的 pre-env 列表，大小写不敏感）
            .replace(Regex("<USER>", RegexOption.IGNORE_CASE), Regex.escapeReplacement(userName))
            .replace(Regex("<(?:BOT|CHAR)>", RegexOption.IGNORE_CASE), Regex.escapeReplacement(characterName))
            .replace(Regex("<CHARIFNOTGROUP>", RegexOption.IGNORE_CASE), Regex.escapeReplacement(characterName))
            .replace(Regex("<START>", RegexOption.IGNORE_CASE), "{Example Dialogue:}")
            .replace("\r", "")

        val lines = normalized.split("\n")
        // 原版循环从 index 1 开始（跳过第一行），所以只有一行时结果必然为空
        if (lines.size <= 1) return emptyList()

        val messages = mutableListOf<String>()
        val current = mutableListOf<String>()
        var inUser = false
        var inBot = false

        fun flush(name: String) {
            val text = current.joinToString("\n")
            messages += (if (stripNames) text.replaceFirst("$name:", "") else text).trim()
            current.clear()
        }

        for (i in 1 until lines.size) {
            val line = lines[i]
            when {
                line.startsWith("$userName:") -> {
                    if (inBot) flush(characterName)
                    inUser = true
                    inBot = false
                }

                line.startsWith("$characterName:") -> {
                    if (inUser) flush(userName)
                    inBot = true
                    inUser = false
                }
            }
            current += line
        }

        // 块末尾没有"下一条消息"来触发切换，得单独收尾
        if (inUser) flush(userName) else if (inBot) flush(characterName)

        return messages
    }
}
