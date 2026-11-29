package app.tavern.core.card

import app.tavern.core.lorebook.LorebookEntry
import app.tavern.core.lorebook.WorldBookDecorators
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WorldBookPatchTest {

    private val raw = """
        {
          "entries": {
            "0": {
              "uid": 0,
              "key": ["old-a", "old-b"],
              "keysecondary": [],
              "comment": "keep me",
              "content": "old content",
              "order": 100,
              "disable": false,
              "myUnknownField": {"deep": [1, 2, 3]},
              "extensions": {"foo": "bar"}
            },
            "7": {
              "uid": 7,
              "key": ["other"],
              "content": "other content",
              "order": 50,
              "disable": true,
              "x": 1
            }
          },
          "originalData": {"unknownRootKey": true}
        }
    """.trimIndent()

    private fun parse(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    @Test
    fun `改一条只动可编辑字段，未知字段与别的条目原样保留`() {
        val entry = LorebookEntry(
            uid = 0,
            keys = listOf("新关键字", "second"),
            content = "新的正文",
            order = 42,
            disabled = true,
        )
        val out = assertNotNull(patchWorldBookEntry(raw, entry))
        val root = parse(out)
        val entries = root["entries"]!!.jsonObject
        val zero = entries["0"]!!.jsonObject

        assertEquals("""["新关键字","second"]""".replace("\"", "\""), zero["key"].toString())
        assertEquals("新的正文", zero["content"]!!.jsonPrimitive.content)
        assertEquals(42, zero["order"]!!.jsonPrimitive.content.toInt())
        assertEquals(true, zero["disable"]!!.jsonPrimitive.content.toBoolean())
        // comment 与两个未知字段保留
        assertEquals("keep me", zero["comment"]!!.jsonPrimitive.content)
        assertEquals("""{"deep":[1,2,3]}""", zero["myUnknownField"].toString())
        assertEquals("""{"foo":"bar"}""", zero["extensions"].toString())
        // 另一条与根对象的未知键都在
        assertEquals("other content", entries["7"]!!.jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("""{"unknownRootKey":true}""", root["originalData"].toString())
    }

    @Test
    fun `装饰器在写回时重新拼回正文开头`() {
        val entry = LorebookEntry(
            uid = 0,
            keys = listOf("k"),
            content = "正文",
            decorators = listOf(WorldBookDecorators.ACTIVATE),
        )
        val out = assertNotNull(patchWorldBookEntry(raw, entry))
        val content = parse(out)["entries"]!!.jsonObject["0"]!!.jsonObject["content"]!!.jsonPrimitive.content
        assertEquals("@@activate\n正文", content)
    }

    @Test
    fun `新增条目 uid 取最大值加一`() {
        val (out, uid) = assertNotNull(addWorldBookEntry(raw, LorebookEntry(keys = listOf("新"), content = "内容")))
        assertEquals(8, uid)
        val entries = parse(out)["entries"]!!.jsonObject
        assertEquals("内容", entries["8"]!!.jsonObject["content"]!!.jsonPrimitive.content)
        // 老条目一个都没动
        assertEquals("other content", entries["7"]!!.jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun `删除条目后别的条目还在`() {
        val out = assertNotNull(deleteWorldBookEntry(raw, 7))
        val entries = parse(out)["entries"]!!.jsonObject
        assertNull(entries["7"])
        assertEquals("old content", entries["0"]!!.jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun `文件结构不对返回 null`() {
        assertNull(patchWorldBookEntry("""{"foo":1}""", LorebookEntry(uid = 0)))
        assertNull(deleteWorldBookEntry("not json", 0))
    }
}
