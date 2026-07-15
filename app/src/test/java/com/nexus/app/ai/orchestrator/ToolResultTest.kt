package com.nexus.app.ai.orchestrator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolResultTest {

    @Test
    fun toPromptJson_success_embedsDataAsObject() {
        val r = ToolResult(
            success = true, source = "stooq",
            dataJson = """{"symbol":"AAPL","price":213.5}""", error = null
        )
        val json = org.json.JSONObject(r.toPromptJson())
        assertTrue(json.getBoolean("success"))
        assertEquals("stooq", json.getString("source"))
        assertEquals("AAPL", json.getJSONObject("data").getString("symbol"))
        assertTrue(json.isNull("error"))
    }

    @Test
    fun toPromptJson_failure_carriesError() {
        val r = ToolResult(false, "stooq", "{}", "timeout")
        val json = org.json.JSONObject(r.toPromptJson())
        assertEquals(false, json.getBoolean("success"))
        assertEquals("timeout", json.getString("error"))
    }

    @Test
    fun toPromptJson_survivesMalformedDataJson() {
        val r = ToolResult(true, "x", "not json at all", null)
        val json = org.json.JSONObject(r.toPromptJson())
        assertEquals("not json at all", json.getString("data")) // falls back to string
    }
}
