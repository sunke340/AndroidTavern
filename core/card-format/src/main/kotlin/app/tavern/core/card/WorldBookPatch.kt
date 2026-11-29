package app.tavern.core.card

import app.tavern.core.lorebook.LorebookEntry
import app.tavern.core.lorebook.LorebookPosition
import app.tavern.core.lorebook.SelectiveLogic
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * 世界书文件的**写回**（R7，2026-11-30）：只改用户能编辑的几个字段，其余键原样保留。
 *
 * 为什么不是"解析成模型再整体序列化"：一本书的每个条目有 30+ 个字段，原版还会写 `originalData`、
 * `extensions` 之类的键；我们的模型只认识其中一部分，整体重写等于把不认识的全丢掉。
 * 这里的做法是**在原始 JSON 树上打补丁**：只替换目标条目的 `key` / `keysecondary` / `content` /
 * `order` / `disable`，根对象、别的条目、别的键一个都不碰。
 *
 * 写入用 prettyPrint：原版文件也是缩进过的，导回 PC 版看着一致。
 */
private val displayJson = Json {
    prettyPrint = true
    prettyPrintIndent = "  "
}

/** 把条目的可编辑字段合并进它自己的 JSON 对象（其它键不动）。 */
private fun mergeEditable(target: JsonObject, entry: LorebookEntry): JsonObject {
    val decorators = entry.decorators.joinToString("\n")
    val content = if (decorators.isEmpty()) entry.content else "$decorators\n${entry.content}"
    val merged = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>(target)
    merged["key"] = JsonArray(entry.keys.map { JsonPrimitive(it) })
    merged["keysecondary"] = JsonArray(entry.secondaryKeys.map { JsonPrimitive(it) })
    merged["content"] = JsonPrimitive(content)
    merged["order"] = JsonPrimitive(entry.order)
    merged["disable"] = JsonPrimitive(entry.disabled)
    return JsonObject(merged)
}

private fun entryKeyFor(entries: JsonObject, uid: Int): String? =
    entries.keys.firstOrNull { key ->
        key == uid.toString() || (entries[key] as? JsonObject)?.get("uid")?.let {
            (it as? JsonPrimitive)?.content?.toIntOrNull() == uid
        } == true
    }

/**
 * 改一条已存在的条目。找不到 uid 时返回 null（界面据此提示"条目已经不在了"）。
 */
public fun patchWorldBookEntry(rawJson: String, entry: LorebookEntry): String? {
    val root = runCatching { displayJson.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
    val entries = root["entries"] as? JsonObject ?: return null
    val key = entryKeyFor(entries, entry.uid) ?: return null
    val target = entries[key] as? JsonObject ?: return null

    val nextEntries = JsonObject(LinkedHashMap(entries).apply { put(key, mergeEditable(target, entry)) })
    val nextRoot = JsonObject(LinkedHashMap(root).apply { put("entries", nextEntries) })
    return displayJson.encodeToString(nextRoot)
}

/**
 * 新增一条，uid 取现有最大值 + 1（原版也用自增 uid）。
 *
 * @return 新 JSON 与新 uid；文件结构不对返回 null。
 */
public fun addWorldBookEntry(rawJson: String, entry: LorebookEntry): Pair<String, Int>? {
    val root = runCatching { displayJson.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
    val entries = root["entries"] as? JsonObject ?: return null

    val maxUid = entries.keys.mapNotNull { key ->
        (entries[key] as? JsonObject)?.get("uid")?.let { (it as? JsonPrimitive)?.content?.toIntOrNull() }
            ?: key.toIntOrNull()
    }.maxOrNull() ?: -1
    val uid = maxUid + 1

    // 新条目给一份原版模板够用的字段；其余缺省值原版读的时候会自己补
    val template = JsonObject(
        linkedMapOf(
            "uid" to JsonPrimitive(uid),
            "key" to JsonArray(entry.keys.map { JsonPrimitive(it) }),
            "keysecondary" to JsonArray(entry.secondaryKeys.map { JsonPrimitive(it) }),
            "comment" to JsonPrimitive(entry.keys.firstOrNull().orEmpty()),
            "content" to JsonPrimitive(
                if (entry.decorators.isEmpty()) entry.content
                else entry.decorators.joinToString("\n") + "\n" + entry.content,
            ),
            "constant" to JsonPrimitive(entry.constant),
            "selective" to JsonPrimitive(entry.selective),
            "selectiveLogic" to JsonPrimitive(entry.selectiveLogic.value),
            "order" to JsonPrimitive(entry.order),
            "position" to JsonPrimitive(entry.position.value),
            "disable" to JsonPrimitive(entry.disabled),
            "probability" to JsonPrimitive(entry.probability),
            "useProbability" to JsonPrimitive(entry.useProbability),
            "depth" to JsonPrimitive(entry.depth),
            "group" to JsonPrimitive(entry.group),
            "groupOverride" to JsonPrimitive(entry.groupOverride),
            "groupWeight" to JsonPrimitive(entry.groupWeight),
            "role" to JsonPrimitive(entry.role ?: 0),
            "sticky" to JsonPrimitive(entry.sticky ?: 0),
            "cooldown" to JsonPrimitive(entry.cooldown ?: 0),
            "delay" to JsonPrimitive(entry.delay ?: 0),
            "triggers" to JsonArray(entry.triggers.map { JsonPrimitive(it) }),
            "ignoreBudget" to JsonPrimitive(entry.ignoreBudget),
            "excludeRecursion" to JsonPrimitive(entry.excludeRecursion),
            "preventRecursion" to JsonPrimitive(entry.preventRecursion),
            "delayUntilRecursion" to JsonPrimitive(entry.delayUntilRecursion),
            "addMemo" to JsonPrimitive(true),
            "vectorized" to JsonPrimitive(false),
        ),
    )
    val nextEntries = JsonObject(LinkedHashMap(entries).apply { put(uid.toString(), template) })
    val nextRoot = JsonObject(LinkedHashMap(root).apply { put("entries", nextEntries) })
    return displayJson.encodeToString(nextRoot) to uid
}

/** 删一条；找不到返回 null。 */
public fun deleteWorldBookEntry(rawJson: String, uid: Int): String? {
    val root = runCatching { displayJson.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
    val entries = root["entries"] as? JsonObject ?: return null
    val key = entryKeyFor(entries, uid) ?: return null
    val nextEntries = JsonObject(LinkedHashMap(entries).apply { remove(key) })
    val nextRoot = JsonObject(LinkedHashMap(root).apply { put("entries", nextEntries) })
    return displayJson.encodeToString(nextRoot)
}
