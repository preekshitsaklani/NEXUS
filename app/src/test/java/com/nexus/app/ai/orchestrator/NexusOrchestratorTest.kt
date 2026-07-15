package com.nexus.app.ai.orchestrator

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexusOrchestratorTest {

    private class FakeTool(
        override val intent: Intent,
        private val result: ToolResult,
        var ran: Boolean = false
    ) : Tool {
        override val statusLine = "Working…"
        override suspend fun run(entities: Map<String, String>): ToolResult {
            ran = true; return result
        }
    }

    private fun orch(
        classified: ClassifiedIntent,
        tool: FakeTool? = null,
        generate: suspend (String, Int) -> String = { _, _ -> "synthesized answer" }
    ) = NexusOrchestrator(
        classifiers = listOf(object : IntentClassifier {
            override suspend fun classify(text: String) = classified
        }),
        tools = tool?.let { mapOf(it.intent to it as Tool) } ?: emptyMap(),
        generate = generate,
        onStatus = {}
    )

    @Test
    fun dataIntent_runsToolAndSynthesizes() = runBlocking {
        val tool = FakeTool(
            Intent.STOCK_QUOTE,
            ToolResult(true, "yahoo", """{"symbol":"AAPL","price":213.5}""", null)
        )
        val out = orch(
            ClassifiedIntent(Intent.STOCK_QUOTE, mapOf("query" to "apple"), 1f, "rules"),
            tool
        ).handle("apple stock price")
        assertTrue(tool.ran)
        val answer = out as OrchestratorOutcome.Answer
        assertEquals("synthesized answer", answer.text)
        assertEquals("yahoo", answer.source)
    }

    @Test
    fun delegateIntents_passThroughWithoutTools() = runBlocking {
        val classified = ClassifiedIntent(Intent.CALENDAR, mapOf("text" to "remind me"), 1f, "rules")
        val out = orch(classified).handle("remind me")
        assertEquals(classified, (out as OrchestratorOutcome.Delegate).classified)
    }

    @Test
    fun chatFallback_delegates() = runBlocking {
        val out = orch(ClassifiedIntent(Intent.CHAT, emptyMap(), 0f, "llm")).handle("hello")
        assertEquals(Intent.CHAT, (out as OrchestratorOutcome.Delegate).classified.intent)
    }

    @Test
    fun failedTool_returnsHonestMessage_withoutCallingLlm() = runBlocking {
        var generateCalled = false
        val tool = FakeTool(Intent.WEB_ANSWER, ToolResult(false, "ddg", "{}", "offline"))
        val out = orch(
            ClassifiedIntent(Intent.WEB_ANSWER, mapOf("question" to "x"), 1f, "llm"),
            tool,
            generate = { _, _ -> generateCalled = true; "should not be used" }
        ).handle("x") as OrchestratorOutcome.Answer
        assertFalse("LLM must not run on tool failure", generateCalled)
        assertTrue(out.text.contains("couldn't get that live data"))
        assertEquals(null, out.source)  // no fabricated source on failure
    }

    @Test
    fun statusSequence_understandingThenToolThenComposingThenClear() = runBlocking {
        val statuses = mutableListOf<String?>()
        val tool = FakeTool(Intent.STOCK_QUOTE, ToolResult(true, "yahoo", """{"p":1}""", null))
        NexusOrchestrator(
            classifiers = listOf(object : IntentClassifier {
                override suspend fun classify(text: String) =
                    ClassifiedIntent(Intent.STOCK_QUOTE, mapOf("query" to "x"), 1f, "rules")
            }),
            tools = mapOf(Intent.STOCK_QUOTE to tool as Tool),
            generate = { _, _ -> "answer" },
            onStatus = { statuses.add(it) }
        ).handle("x")
        assertEquals("Understanding your request…", statuses.first())
        assertTrue(statuses.contains("Working…"))          // FakeTool.statusLine
        assertTrue(statuses.contains("Composing answer…"))
        assertEquals(null, statuses.last())                // cleared at the end
    }

    @Test
    fun statusCleared_whenDelegating() = runBlocking {
        val statuses = mutableListOf<String?>()
        NexusOrchestrator(
            classifiers = listOf(object : IntentClassifier {
                override suspend fun classify(text: String) =
                    ClassifiedIntent(Intent.CHAT, emptyMap(), 0f, "llm")
            }),
            tools = emptyMap(),
            generate = { _, _ -> "" },
            onStatus = { statuses.add(it) }
        ).handle("hello")
        assertEquals(null, statuses.last())                // never left hanging
    }

    @Test
    fun synthesisPrompt_containsUserTextAndToolJson() {
        val p = NexusOrchestrator.buildSynthesisPrompt("apple price?", """{"success":true}""")
        assertTrue(p.contains("apple price?"))
        assertTrue(p.contains("{\"success\":true}"))
    }
}
