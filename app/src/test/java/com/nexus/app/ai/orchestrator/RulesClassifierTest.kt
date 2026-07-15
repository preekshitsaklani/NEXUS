package com.nexus.app.ai.orchestrator

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RulesClassifierTest {

    private val c = RulesClassifier()
    private fun classify(t: String) = runBlocking { c.classify(t) }

    @Test
    fun url_routesToSummarize_withCommandRemainder() {
        val r = classify("https://youtu.be/abc123 study 3 days")!!
        assertEquals(Intent.SUMMARIZE_URL, r.intent)
        assertEquals("https://youtu.be/abc123", r.entities["urls"])
        assertEquals("study 3 days", r.entities["command"])
        assertEquals("rules", r.via)
    }

    @Test
    fun multipleUrls_joinedWithNewline() {
        val r = classify("https://a.com https://b.com summarize")!!
        assertEquals("https://a.com\nhttps://b.com", r.entities["urls"])
    }

    @Test
    fun watchlist_extractsTitle() {
        val r = classify("add Dune Part Two to my watchlist")!!
        assertEquals(Intent.WATCHLIST_ADD, r.intent)
        assertEquals("Dune Part Two", r.entities["title"])
    }

    @Test
    fun calendar_keywordRoutes() {
        val r = classify("remind me tomorrow at 5pm to call mom")!!
        assertEquals(Intent.CALENDAR, r.intent)
        assertEquals("remind me tomorrow at 5pm to call mom", r.entities["text"])
    }

    @Test
    fun stockPrice_explicitPhrase() {
        val r = classify("whats the current apple stock price")!!
        assertEquals(Intent.STOCK_QUOTE, r.intent)
        assertEquals("whats the current apple stock price", r.entities["query"])
    }

    @Test
    fun sharePrice_alsoMatches() {
        assertEquals(Intent.STOCK_QUOTE, classify("tesla share price?")!!.intent)
    }

    @Test
    fun ambiguousInputs_fallThroughAsNull() {
        assertNull(classify("hows apple doing on the market"))
        assertNull(classify("review of the latest dune movie"))
        assertNull(classify("explain recursion to me"))
        assertNull(classify("who won the f1 race yesterday"))
    }
}
