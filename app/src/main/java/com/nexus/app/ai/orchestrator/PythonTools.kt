package com.nexus.app.ai.orchestrator

import com.chaquo.python.Python
import org.json.JSONObject

/** Tools backed by Chaquopy Python modules. Any exception → success=false. */

class StockQuoteTool : Tool {
    override val intent = Intent.STOCK_QUOTE
    override val statusLine = "Checking stock price…"
    override suspend fun run(entities: Map<String, String>): ToolResult {
        return try {
            val query = entities["query"].orEmpty()
            val json = Python.getInstance().getModule("research.finance_quote")
                .callAttr("get_quote_json", query).toString()
            val ok = JSONObject(json).optBoolean("success", false)
            ToolResult(ok, "yahoo finance", json, if (ok) null else JSONObject(json).optString("error"))
        } catch (e: Exception) {
            ToolResult(false, "yahoo finance", "{}", e.message ?: "stock lookup failed")
        }
    }
}

class WebAnswerTool : Tool {
    override val intent = Intent.WEB_ANSWER
    override val statusLine = "Searching the web…"
    override suspend fun run(entities: Map<String, String>): ToolResult {
        return try {
            val q = entities["question"].orEmpty()
            val json = Python.getInstance().getModule("research.web_answer")
                .callAttr("answer_json", q).toString()
            val ok = JSONObject(json).optBoolean("success", false)
            ToolResult(ok, "duckduckgo", json, if (ok) null else JSONObject(json).optString("error"))
        } catch (e: Exception) {
            ToolResult(false, "duckduckgo", "{}", e.message ?: "web lookup failed")
        }
    }
}

/**
 * Media facts/reviews resolved keylessly from the open web — Wikipedia for
 * accurate facts plus a DuckDuckGo search for reviews/reception. No API keys,
 * so it works for every user out of the box.
 */
class MediaInfoTool : Tool {
    override val intent = Intent.MEDIA_INFO
    override val statusLine = "Searching the web for that…"
    override suspend fun run(entities: Map<String, String>): ToolResult {
        return try {
            val title = entities["title"].orEmpty()
            if (title.isBlank()) return ToolResult(false, "web", "{}", "no title")
            val question = entities["question"] ?: "tell me about it"
            val json = Python.getInstance().getModule("research.media_search")
                .callAttr("media_info_json", title, question).toString()
            val ok = JSONObject(json).optBoolean("success", false)
            ToolResult(ok, "wikipedia + web", json, if (ok) null else JSONObject(json).optString("error"))
        } catch (e: Exception) {
            ToolResult(false, "web", "{}", e.message ?: "media lookup failed")
        }
    }
}
