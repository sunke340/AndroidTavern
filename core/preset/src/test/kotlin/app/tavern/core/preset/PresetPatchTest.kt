package app.tavern.core.preset

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PresetPatchTest {

    private val raw = """
        {
          "temperature": 0.8,
          "customProviderField": {"keep": true},
          "prompts": [
            {"identifier": "main", "name": "Main", "content": "old main", "unknownPerPrompt": 7},
            {"identifier": "jailbreak", "name": "Jailbreak", "content": "old jb"},
            {"identifier": "chatHistory", "name": "Chat History", "content": null}
          ],
          "prompt_order": [
            {"character_id": 100001, "order": [
              {"identifier": "main", "enabled": true},
              {"identifier": "chatHistory", "enabled": true},
              {"identifier": "jailbreak", "enabled": true}
            ]}
          ]
        }
    """.trimIndent()

    private fun parse(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    @Test
    fun `改正文只动那一条，未知键保留`() {
        val out = assertNotNull(patchPromptContent(raw, "main", "new main"))
        val root = parse(out)
        assertEquals("""{"keep":true}""", root["customProviderField"].toString())
        val prompts = root["prompts"]!!.jsonArray.map { it.jsonObject }
        assertEquals("new main", prompts[0]["content"]!!.jsonPrimitive.content)
        assertEquals("7", prompts[0]["unknownPerPrompt"]!!.jsonPrimitive.content)
        assertEquals("old jb", prompts[1]["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun `新增提示词同时进 prompts 与每一张顺序表`() {
        val out = assertNotNull(addPrompt(raw, "custom-1", "自定义", "自定义正文"))
        val root = parse(out)
        val prompts = root["prompts"]!!.jsonArray.map { it.jsonObject }
        assertEquals("自定义正文", prompts.last()["content"]!!.jsonPrimitive.content)
        val order = root["prompt_order"]!!.jsonArray[0].jsonObject["order"]!!.jsonArray
        assertEquals("custom-1", order.last().jsonObject["identifier"]!!.jsonPrimitive.content)
    }

    @Test
    fun `重复 identifier 不许新增`() {
        assertNull(addPrompt(raw, "main", "重复", "x"))
    }

    @Test
    fun `删除提示词会从 prompts 与顺序表里一起删`() {
        val out = assertNotNull(deletePrompt(raw, "jailbreak"))
        val root = parse(out)
        val prompts = root["prompts"]!!.jsonArray.map { it.jsonObject }
        assertEquals(2, prompts.size)
        val order = root["prompt_order"]!!.jsonArray[0].jsonObject["order"]!!.jsonArray
        assertEquals(2, order.size)
        // 其它两条都还在
        assertEquals("main", prompts[0]["identifier"]!!.jsonPrimitive.content)
    }

    @Test
    fun `结构不对或找不到时返回 null`() {
        assertNull(patchPromptContent("""{"foo":1}""", "main", "x"))
        assertNull(patchPromptContent(raw, "nope", "x"))
        assertNull(deletePrompt(raw, "nope"))
    }
}
