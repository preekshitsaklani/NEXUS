package com.nexus.app.ai.orchestrator

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmIntentClassifierTest {

    @Test
    fun parse_validJson() {
        val r = LlmIntentClassifier.parseClassifierJson(
            """{"intent":"STOCK_QUOTE","confidence":0.92,"entities":{"query":"apple stock"}}"""
        )
        assertEquals(Intent.STOCK_QUOTE, r.intent)
        assertEquals("apple stock", r.entities["query"])
        assertEquals(0.92f, r.confidence, 0.001f)
        assertEquals("llm", r.via)
    }

    @Test
    fun parse_jsonWrappedInProse() {
        val r = LlmIntentClassifier.parseClassifierJson(
            "Sure! Here is the classification:\n{\"intent\":\"WEB_ANSWER\",\"entities\":{\"question\":\"f1 winner\"}}\nHope that helps."
        )
        assertEquals(Intent.WEB_ANSWER, r.intent)
        assertEquals("f1 winner", r.entities["question"])
    }

    @Test
    fun parse_unknownIntent_fallsBackToChat() {
        val r = LlmIntentClassifier.parseClassifierJson("""{"intent":"BANANA","entities":{}}""")
        assertEquals(Intent.CHAT, r.intent)
    }

    @Test
    fun parse_garbage_fallsBackToChat() {
        val r = LlmIntentClassifier.parseClassifierJson("i have no idea")
        assertEquals(Intent.CHAT, r.intent)
        assertEquals(0f, r.confidence, 0.001f)
    }

    @Test
    fun parse_missingEntities_defaultsEmpty() {
        val r = LlmIntentClassifier.parseClassifierJson("""{"intent":"MEDIA_INFO"}""")
        assertEquals(Intent.MEDIA_INFO, r.intent)
        assertTrue(r.entities.isEmpty())
    }

    @Test
    fun prompt_containsTaxonomyAndUserText() {
        val p = LlmIntentClassifier.buildPrompt("review of dune part two")
        Intent.values().forEach { assertTrue("missing ${it.name}", p.contains(it.name)) }
        assertTrue(p.contains("review of dune part two"))
        assertTrue(p.contains("ONLY"))
    }

    @Test
    fun classify_usesGenerateAndParses() = runBlocking {
        val c = LlmIntentClassifier { _, _ ->
            """{"intent":"MEDIA_INFO","confidence":0.8,"entities":{"title":"Dune Part Two","question":"review"}}"""
        }
        val r = c.classify("review of dune part two")!!
        assertEquals(Intent.MEDIA_INFO, r.intent)
        assertEquals("Dune Part Two", r.entities["title"])
    }

    @Test
    fun classify_generateThrows_fallsBackToChat() = runBlocking {
        val c = LlmIntentClassifier { _, _ -> throw RuntimeException("engine busy") }
        assertEquals(Intent.CHAT, c.classify("anything")!!.intent)
    }
}
