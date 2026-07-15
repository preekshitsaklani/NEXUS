package com.nexus.app.ai.orchestrator

import org.json.JSONObject

/**
 * Result of one tool run. [dataJson] is the tool's own JSON payload; it is
 * embedded verbatim (as an object when parseable, else as a string) into the
 * synthesis prompt via [toPromptJson].
 */
data class ToolResult(
    val success: Boolean,
    val source: String,
    val dataJson: String,
    val error: String?
) {
    fun toPromptJson(): String {
        val out = JSONObject()
        out.put("success", success)
        out.put("source", source)
        val data = try {
            JSONObject(dataJson)
        } catch (_: Exception) {
            dataJson // not an object — embed raw string so nothing is lost
        }
        out.put("data", data)
        out.put("error", error ?: JSONObject.NULL)
        return out.toString()
    }
}

/** A capability the orchestrator can route a classified intent to. */
interface Tool {
    val intent: Intent
    /** Short progress text shown in chat while running, e.g. "Checking stock price…". */
    val statusLine: String
    suspend fun run(entities: Map<String, String>): ToolResult
}
