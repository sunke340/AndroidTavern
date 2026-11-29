package app.tavern.core.preset

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * 预设文件的**写回**（R7，2026-11-30）：只动 `prompts` 与 `prompt_order` 里相关的部分，
 * 其余 60 来个键（采样、各家 provider 专有字段、`extensions`…）原样保留。
 *
 * 原版预设顶层有 62 个键，我们的模型只认识少数几个；整体重写等于把不认识的丢光，
 * 所以这里和世界书一样走"原始 JSON 树打补丁"。
 */
private val presetJson = Json {
    prettyPrint = true
    prettyPrintIndent = "  "
}

private fun parseRoot(raw: String): JsonObject? =
    runCatching { presetJson.parseToJsonElement(raw).jsonObject }.getOrNull()

private fun rootWith(root: JsonObject, prompts: JsonArray): JsonObject =
    JsonObject(LinkedHashMap(root).apply { put("prompts", prompts) })

private fun promptArray(root: JsonObject): JsonArray? = root["prompts"] as? JsonArray

private fun promptIdentifier(prompt: JsonObject): String? =
    (prompt["identifier"] as? JsonPrimitive)?.content

/** 把所有 `prompt_order` 表里的 [identifier] 删掉（或者只改其中一张，见 [deletePrompt]）。 */
private fun ordersWithout(root: JsonObject, identifier: String): Pair<JsonArray?, JsonObject> {
    val orders = root["prompt_order"] as? JsonArray ?: return null to root
    val next = JsonArray(
        orders.map { table ->
            val obj = table as? JsonObject ?: return@map table
            val list = obj["order"] as? JsonArray ?: return@map obj
            val filtered = JsonArray(
                list.filterNot { row ->
                    (row as? JsonObject)?.let { promptIdentifier(it) } == identifier
                },
            )
            JsonObject(LinkedHashMap(obj).apply { put("order", filtered) })
        },
    )
    return next to JsonObject(LinkedHashMap(root).apply { put("prompt_order", next) })
}

/** 改一条提示词的正文（`prompts[].content`）。找不到返回 null。 */
public fun patchPromptContent(raw: String, identifier: String, content: String): String? {
    val root = parseRoot(raw) ?: return null
    val prompts = promptArray(root) ?: return null
    var found = false
    val next = JsonArray(
        prompts.map { element ->
            val prompt = element as? JsonObject ?: return@map element
            if (promptIdentifier(prompt) != identifier) return@map prompt
            found = true
            JsonObject(LinkedHashMap(prompt).apply { put("content", JsonPrimitive(content)) })
        },
    )
    if (!found) return null
    return presetJson.encodeToString(rootWith(root, next))
}

/**
 * 新增一条自定义提示词：`prompts` 追加一个对象，并在**每一张** `prompt_order` 表末尾追加一行。
 *
 * 原版靠 `prompt_order` 决定发不发，只写 `prompts` 是发不出去的。
 *
 * @return 新 JSON；identifier 已存在 / 文件结构不对返回 null。
 */
public fun addPrompt(
    raw: String,
    identifier: String,
    name: String,
    content: String,
): String? {
    val root = parseRoot(raw) ?: return null
    val prompts = promptArray(root) ?: return null
    if (prompts.any { (it as? JsonObject)?.let(::promptIdentifier) == identifier }) return null

    val created = JsonObject(
        linkedMapOf(
            "identifier" to JsonPrimitive(identifier),
            "name" to JsonPrimitive(name),
            "system_prompt" to JsonPrimitive(true),
            "role" to JsonPrimitive("system"),
            "content" to JsonPrimitive(content),
            "injection_position" to JsonPrimitive(0),
            "injection_depth" to JsonPrimitive(4),
            "forbid_overrides" to JsonPrimitive(false),
        ),
    )
    val nextPrompts = JsonArray(prompts + created)
    val orders = root["prompt_order"] as? JsonArray
    val nextRoot = if (orders == null) {
        rootWith(root, nextPrompts)
    } else {
        val nextOrders = JsonArray(
            orders.map { table ->
                val obj = table as? JsonObject ?: return@map table
                val list = obj["order"] as? JsonArray ?: return@map obj
                val appended = JsonArray(
                    list + JsonObject(
                        linkedMapOf(
                            "identifier" to JsonPrimitive(identifier),
                            "enabled" to JsonPrimitive(true),
                        ),
                    ),
                )
                JsonObject(LinkedHashMap(obj).apply { put("order", appended) })
            },
        )
        JsonObject(
            LinkedHashMap(root).apply {
                put("prompts", nextPrompts)
                put("prompt_order", nextOrders)
            },
        )
    }
    return presetJson.encodeToString(nextRoot)
}

/** 删一条提示词：`prompts` 与所有 `prompt_order` 表里同时删掉。 */
public fun deletePrompt(raw: String, identifier: String): String? {
    val root = parseRoot(raw) ?: return null
    val prompts = promptArray(root) ?: return null
    val filtered = JsonArray(
        prompts.filterNot { (it as? JsonObject)?.let(::promptIdentifier) == identifier },
    )
    if (filtered.size == prompts.size) return null
    val (_, nextRoot) = ordersWithout(root, identifier)
    return presetJson.encodeToString(rootWith(nextRoot, filtered))
}
