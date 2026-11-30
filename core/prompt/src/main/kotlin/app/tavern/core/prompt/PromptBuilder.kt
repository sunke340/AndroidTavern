package app.tavern.core.prompt

import app.tavern.core.model.ChatMessage
import app.tavern.core.model.ChatRole

import app.tavern.core.card.CharacterCard
import app.tavern.core.lorebook.LorebookScanResult
import app.tavern.core.preset.PresetDefaults
import app.tavern.core.preset.PromptOrderEntry

/**
 * 提示词拼装。产出必须与夹具逐字相等——夹具是原版 1.19.1 实际发给 API 的请求体。
 *
 * **顺序由 `prompt_order` 决定**（原版预设里的那张表），不再写死在代码里：
 * 每个 `identifier` 对应一段内容，`enabled = false` 的整段不发。默认顺序见
 * [PresetDefaults.ORDER]：
 *
 * ```
 * main → worldInfoBefore → charDescription → charPersonality → scenario
 *      → worldInfoAfter → dialogueExamples → chatHistory → jailbreak
 * ```
 *
 * 其中 `chatHistory` 这一段 = `[Start a new Chat]` 标记 + 全部历史消息（原版是
 * `chatCompletion.insertAtStart(newChatMessage, 'chatHistory')`，即标记属于这一段的开头，
 * 不是独立的一段）；`dialogueExamples` 同理，块首是 `[Example Chat]`。
 *
 * 世界书内容由 `:core:lorebook` 扫出来（[LorebookScanResult]），这里只负责**按位置插进去**。
 * 刻意不做的事：不读文件、不碰设置、不算 token。
 * 还没做的注入点：`enhanceDefinitions` 之外的扩展、群聊。
 * 人设（`personaDescription`）已接：原版把它当**独立的一条 system 消息**，位置由 `prompt_order`
 * 决定（默认在 `worldInfoBefore` 之后、`charDescription` 之前）。夹具 `P1-8-persona-prompt`。
 */
/**
 * 群聊这一轮的上下文（P2-1）。
 *
 * 原版的群聊请求**只有说话人不同**：`char_name` = [speaker]（角色三段也只取那张卡），
 * 历史块首换成 `[Start a new group chat. Group members: …]`，末尾多一条
 * `[Write the next reply only as <speaker>.]`，示例对话**保留**名字前缀。
 * 四种激活策略只影响"谁说话"，不改请求形状。夹具：`P2-1-group-*`。
 */
public data class GroupContext(
    /** 成员名（顺序即 `group_names`）。 */
    public val members: List<String>,
    /** 这一轮谁说话。 */
    public val speaker: String,
)

/**
 * 这一轮历史裁剪的结果。**只用于日志与「查看本次请求」**，不影响请求内容。
 *
 * 2026-12-01 加：真机上"消息记录还是全量"分不清是预算大到不必裁、还是裁剪没跑。
 * 把四个数亮出来（条数 + token + 预算），一行就能判断。
 */
public data class HistoryTrimReport(
    /** 实际发出去的历史条数（含本轮用户消息）。 */
    public val kept: Int,
    /** 库里的历史条数。 */
    public val total: Int,
    /** 保留的那一段按 [PromptBuilder.build] 的 `countTokens` 算出的 token 数。 */
    public val keptTokens: Int,
    /** 历史这一段可用的 token（总预算 − 前面已占用的 system / 示例）。null = 没给预算。 */
    public val historyBudget: Int?,
)

public class PromptBuilder {
    /**
     * @param order 发送顺序（来自预设的 `prompt_order`；默认是原版默认预设那张表）
     * @param prompts 带内容的提示词（`main` / `nsfw` / `jailbreak` …；空串＝不发）
     */
    public fun build(
        character: CharacterCard,
        userName: String,
        history: List<ChatMessage> = emptyList(),
        worldInfo: LorebookScanResult = LorebookScanResult(),
        order: List<PromptOrderEntry> = PresetDefaults.ORDER,
        prompts: Map<String, String> = PresetDefaults.PROMPTS,
        /**
         * 生效人设的描述。空串 = 没写 / 没选人设 —— 那一段就不发（原版同样只在有值时插）。
         * 位置由 `prompt_order` 里的 `personaDescription` 决定，不在这里写死。
         */
        personaDescription: String = "",
        /** 作者注；null = 没设（那就不插）。插不插还要看 [AuthorNote.activeAt]。 */
        authorNote: AuthorNote? = null,
        /** 世界书里 `position = ANTop`（2）的条目：拼在作者注**前面**（`\n` 分隔）。 */
        authorNoteTop: List<String> = emptyList(),
        /** 世界书里 `position = ANBottom`（3）的条目：拼在作者注**后面**。 */
        authorNoteBottom: List<String> = emptyList(),
        /**
         * 提示词可用预算（token）。null = 不裁剪（老行为）。
         *
         * 给了预算就按原版的做法裁历史：**从最新往旧**一条条放，放不下就**停**（不是跳过继续），
         * 只保留能装下的那一段后缀（`openai.js` 的 chatHistory 插入循环）。
         * 前面已经加进去的 system / 示例算在预算里；历史里被裁掉的消息不发送。
         */
        tokenBudget: Int? = null,
        /**
         * 单条消息的 token 数（含原版每条消息的固定开销，**按角色算**）。
         * [tokenBudget] 不为 null 时必须给。
         */
        countTokens: (ChatMessage) -> Int = { it.content.length },
        /**
         * 历史裁剪跑完后回调一次（[HistoryTrimReport]）。null = 不关心。
         * 只报数，不参与裁剪 —— 请求内容与不给这个回调时**逐字一致**。
         */
        onHistoryTrim: ((HistoryTrimReport) -> Unit)? = null,
        /**
         * 这些 identifier 的正文**不许**被卡里的 `system_prompt` / `post_history_instructions` 顶掉。
         * 来自预设里每条提示词的 `forbid_overrides`（夹具 `P0-5-forbid-overrides`）。
         */
        forbidOverrideIds: Set<String> = emptySet(),
        /**
         * 出口条目（世界书 `position = outlet`）：`{{outlet::名字}}` 会被替换成这些正文，
         * `\n` 分隔。原版这一条走 `macros.js` 的 `{{outlet::(.+?)}}`（夹具 `P1-3-outlet`）。
         */
        outlets: Map<String, List<String>> = emptyMap(),
        /** 非 null = 这一轮是群聊：说话人、成员、块首与末尾 nudge 都跟着变（见 [GroupContext]）。 */
        group: GroupContext? = null,
    ): List<ChatMessage> {
        val messages = mutableListOf<ChatMessage>()
        // 群聊里"这个角色"= 这一轮的说话人；单聊就是卡名
        val charName = group?.speaker ?: character.name
        // 作者注：先把"这一轮插不插 / 插的是什么"算好（三种位置共用同一段文本）
        val noteText = authorNote?.let { note ->
            val merged = mergeAuthorNote(authorNoteTop, note.text, authorNoteBottom)
            val turns = history.count { it.role == ChatRole.User }
            if (note.copy(text = merged).activeAt(turns)) substitute(merged, charName, userName, outlets) else null
        }
        val noteRole = authorNote?.role ?: ChatRole.System
        // BEFORE_PROMPT：主提示词**之前**（原版 `extension_prompt_types.BEFORE_PROMPT`）
        if (noteText != null && authorNote?.position == AuthorNote.BEFORE_PROMPT) {
            messages += ChatMessage(role = noteRole, content = noteText)
        }

        for (entry in order) {
            if (!entry.enabled) continue
            when (entry.identifier) {
                Id.MAIN, Id.NSFW, Id.JAILBREAK, Id.ENHANCE_DEFINITIONS -> {
                    // 卡里的 system_prompt / post_history_instructions 会**顶替**预设里
                    // 对应那一段的正文（原版 openai.js:1498 与 :1507，两处都先看
                    // forbid_overrides 与"该提示词是否被禁用"；我们这两条默认都不成立）。
                    // `forbid_overrides` 的段：卡里的覆盖值直接不用（正文回落到预设模板）
                    val forbidden = entry.identifier in forbidOverrideIds
                    val override = when {
                        forbidden -> ""
                        entry.identifier == Id.MAIN -> character.systemPrompt
                        entry.identifier == Id.JAILBREAK -> character.postHistoryInstructions
                        else -> ""
                    }
                    val content = override.ifBlank { prompts[entry.identifier].orEmpty() }
                    if (content.isBlank()) continue
                    messages += system(substitute(content, charName, userName, outlets))
                    // IN_PROMPT 的作者注紧跟在主提示词后面（夹具 P1-7-an-pos-0）
                    if (
                        entry.identifier == Id.MAIN && noteText != null &&
                        authorNote.position == AuthorNote.IN_PROMPT
                    ) {
                        messages += ChatMessage(role = noteRole, content = noteText)
                    }
                }

                Id.PERSONA_DESCRIPTION ->
                    if (personaDescription.isNotBlank()) {
                        messages += system(substitute(personaDescription, charName, userName, outlets))
                    }

                Id.WORLD_INFO_BEFORE ->
                    if (worldInfo.beforeChar.isNotBlank()) messages += system(worldInfo.beforeChar)

                Id.CHAR_DESCRIPTION ->
                    if (character.description.isNotBlank()) {
                        messages += system(substitute(character.description, charName, userName, outlets))
                    }

                Id.CHAR_PERSONALITY ->
                    if (character.personality.isNotBlank()) {
                        val formatted = SillyTavernDefaults.PERSONALITY_FORMAT
                            .replace("{{personality}}", character.personality)
                        messages += system(substitute(formatted, charName, userName, outlets))
                    }

                Id.SCENARIO ->
                    if (character.scenario.isNotBlank()) {
                        val formatted = SillyTavernDefaults.SCENARIO_FORMAT
                            .replace("{{scenario}}", character.scenario)
                        messages += system(substitute(formatted, charName, userName, outlets))
                    }

                Id.WORLD_INFO_AFTER ->
                    if (worldInfo.afterChar.isNotBlank()) messages += system(worldInfo.afterChar)

                Id.DIALOGUE_EXAMPLES -> {
                    val keepNames = group != null
                    // 每一"块"示例都自带一个 `[Example Chat]` 标记：世界书里 position=EMTop/EMBottom
                    // 的条目各算一块，卡里的 mes_example 算一块（夹具 P1-3-example-injection）。
                    fun block(raw: String) {
                        val parsed = ExampleDialogue.parse(raw, charName, userName, stripNames = !keepNames)
                        if (parsed.isEmpty()) return
                        messages += system(SillyTavernDefaults.EXAMPLE_CHAT)
                        parsed.forEach { messages += system(it) }
                    }
                    worldInfo.exampleTop.forEach { block(it) }
                    block(character.messageExample)
                    worldInfo.exampleBottom.forEach { block(it) }
                }

                Id.CHAT_HISTORY -> {
                    val blockStart = messages.size
                    messages += newChatMarker(group)
                    // 历史消息原版也会逐条去掉 \r（"waste of tokens"，见 openai.js），这里照做。
                    // **第一条**（开场白）还要过宏替换：原版每次拼提示词都会重新替换 `chat[0].mes`
                    // （script.js:4490），老卡里的 `<user>` 就是靠这一步变成人设名的（R4）。
                    val prepared = history.mapIndexed { index, message ->
                        message.copy(
                            content = if (index == 0) {
                                substituteMacros(message.content, charName, userName)
                            } else {
                                message.content.replace("\r", "")
                            },
                        )
                    }
                    // 预算裁剪（R8）：原版从最新往旧放，第一条放不下就 break，所以留下的是**后缀**。
                    val historyBudget = tokenBudget?.let { budget ->
                        budget - messages.sumOf { countTokens(it) }
                    }
                    val kept = if (historyBudget == null) {
                        prepared
                    } else {
                        var remaining = historyBudget
                        val suffix = ArrayDeque<ChatMessage>()
                        for (message in prepared.asReversed()) {
                            val cost = countTokens(message)
                            if (cost > remaining) break
                            suffix.addFirst(message)
                            remaining -= cost
                        }
                        suffix.toList()
                    }
                    onHistoryTrim?.invoke(
                        HistoryTrimReport(
                            kept = kept.size,
                            total = prepared.size,
                            keptTokens = kept.sumOf { countTokens(it) },
                            historyBudget = historyBudget,
                        ),
                    )
                    messages += kept
                    // 作者注：插进**这一段历史**里（原版是往倒序的历史数组里 splice(depth)）。
                    // 位置 = 末尾往回 [AuthorNote.depth] 条；最少落在标记之后（夹具里它从不出现在
                    // `[Start a new Chat]` 之前）。
                    val note = authorNote
                    if (note != null && note.position == AuthorNote.IN_CHAT && noteText != null) {
                        run {
                            val blockLen = messages.size - blockStart
                            val offset = (blockLen - note.depth).coerceIn(1, blockLen)
                            messages.add(
                                blockStart + offset,
                                ChatMessage(
                                    role = note.role,
                                    content = noteText,
                                ),
                            )
                        }
                    }
                    // 群聊：一条"只写谁"的控制提示（夹具里它紧跟在历史后面、post_history 之前）
                    if (group != null) {
                        messages += system("[Write the next reply only as ${group.speaker}.]")
                    }
                }

                // 未知 identifier：如果预设里给了正文（自定义提示词），按原版当一条 system 发；
                // 注入点的 content 是 null，不会走到这里（parse 时不收空正文）。
                // 这样"编辑预设时新增的一条提示词"才真的会发出去。
                else -> {
                    val content = prompts[entry.identifier].orEmpty()
                    if (content.isNotBlank()) {
                        messages += system(substitute(content, charName, userName, outlets))
                    }
                }
            }
        }

        return messages
    }

    /** 对应原版预设里 identifier = `main` 的提示词（默认模板）。 */
    public fun mainPrompt(characterName: String, userName: String): ChatMessage =
        system(substitute(PresetDefaults.MAIN, characterName, userName))

    /** 新聊天时插在聊天历史块最前面的标记；群聊换成带成员名的版本（夹具 `P2-1-group-*`）。 */
    public fun newChatMarker(group: GroupContext? = null): ChatMessage =
        ChatMessage(
            role = ChatRole.System,
            content = if (group == null) {
                SillyTavernDefaults.NEW_CHAT
            } else {
                "[Start a new group chat. Group members: ${group.members.joinToString(", ")}]"
            },
        )

    private fun system(content: String): ChatMessage = ChatMessage(role = ChatRole.System, content = content)

    /**
     * 原版 `substituteParams()` 的最小实现：`{{char}}` / `{{charIfNotGroup}}` / `{{user}}`，
     * 外加拿掉 CRLF。
     *
     * `{{charIfNotGroup}}` 对单人卡就等于 `{{char}}`（群聊还没做）；预设里的 main 模板用的就是它。
     * CRLF 那条不是可选项：默认卡里描述是 CRLF，原版发出去的是 LF —— 已在夹具 diff 里逐字确认。
     */
    private fun substitute(
        text: String,
        characterName: String,
        userName: String,
        outlets: Map<String, List<String>> = emptyMap(),
    ): String {
        var out = substituteMacros(text, characterName, userName)
        // 出口：`{{outlet::名字}}` → 该出口激活的正文（`\n` 拼接）。原版在 macros.js 里做同一件事。
        // 原版对"没激活的出口"也是替换成空串（`getOutletPrompt(key) || ''`），所以这里不判 outlets 是否为空
        if (out.contains("{{outlet::")) {
            out = Regex("\\{\\{outlet::(.+?)\\}\\}").replace(out) { match ->
                outlets[match.groupValues[1].trim()]?.joinToString("\n").orEmpty()
            }
        }
        return out
    }

    /**
     * 拼作者注注入文本：`top… \n 正文 \n bottom…`，只削掉**首尾各一个**换行
     * （原版 `replace(/(^\n)|(\n$)/g, '')` 的语义 —— 不是 `trim()`，正文为空时中间的
     * 空行会留下，这一点在夹具里能看出来）。
     */
    private fun mergeAuthorNote(top: List<String>, text: String, bottom: List<String>): String {
        var merged = top.joinToString("\n") + "\n" + text + "\n" + bottom.joinToString("\n")
        if (merged.startsWith("\n")) merged = merged.substring(1)
        if (merged.endsWith("\n")) merged = merged.dropLast(1)
        return merged
    }

    /** `prompt_order` 里用到的 identifier。出处见原版 `PromptManager.js` 的默认提示词表。 */
    private object Id {
        const val MAIN = "main"
        const val NSFW = "nsfw"
        const val JAILBREAK = "jailbreak"
        const val ENHANCE_DEFINITIONS = "enhanceDefinitions"
        const val WORLD_INFO_BEFORE = "worldInfoBefore"
        const val WORLD_INFO_AFTER = "worldInfoAfter"
        const val PERSONA_DESCRIPTION = "personaDescription"
        const val CHAR_DESCRIPTION = "charDescription"
        const val CHAR_PERSONALITY = "charPersonality"
        const val SCENARIO = "scenario"
        const val DIALOGUE_EXAMPLES = "dialogueExamples"
        const val CHAT_HISTORY = "chatHistory"
    }
}

/**
 * 原版的宏替换（不含 outlet，那是拼提示词时的事）。
 *
 * 除了 `{{char}}` / `{{charIfNotGroup}}` / `{{user}}`，还认原版 `macros.js` 的**旧式尖括号宏**
 * （`<USER>` / `<BOT>` / `<CHAR>` / `<CHARIFNOTGROUP>`，**不区分大小写**）——
 * 老卡里常见 `<user>`，原版在读取卡字段与每次拼第一条消息时都会替换（2026-11-30，R4）。
 *
 * `<GROUP>` 不处理：本项目没有群聊，拼错一个名字比留个原样标签更糟。
 */
public fun substituteMacros(text: String, characterName: String, userName: String): String {
    var out = text
        .replace("{{charIfNotGroup}}", characterName)
        .replace("{{char}}", characterName)
        .replace("{{user}}", userName)
        .replace("\r", "")
    if (out.contains('<')) {
        out = LEGACY_USER.replace(out, Regex.escapeReplacement(userName))
        out = LEGACY_CHAR.replace(out, Regex.escapeReplacement(characterName))
        out = LEGACY_CHAR_IF_NOT_GROUP.replace(out, Regex.escapeReplacement(characterName))
    }
    return out
}

private val LEGACY_USER = Regex("<USER>", RegexOption.IGNORE_CASE)
private val LEGACY_CHAR = Regex("<(?:BOT|CHAR)>", RegexOption.IGNORE_CASE)
private val LEGACY_CHAR_IF_NOT_GROUP = Regex("<CHARIFNOTGROUP>", RegexOption.IGNORE_CASE)
