package com.atxx.jhmcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Multi-scope class search: search_classes_by_keyword. */
internal fun Server.registerSearchTools(holder: SessionHolder) {
    addTool(
        name = "search_classes_by_keyword",
        description = "Find matching classes. Name search uses metadata. Code search decompiles scanned classes, so restrict by package.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("search_term") { put("type", "string") }
                putJsonObject("search_in") {
                    put("type", "string")
                    put("description", "Comma-separated: class, method, field, code.")
                    put("default", "class")
                }
                putJsonObject("package") {
                    put("type", "string")
                    put("description", "Class or package prefix.")
                }
                putJsonObject("offset") { put("type", "integer"); put("default", 0) }
                putJsonObject("count") { put("type", "integer"); put("default", 20) }
                putJsonObject("max_scan") {
                    put("type", "integer")
                    put("description", "Class scan cap. 0 uses scope defaults.")
                    put("default", 0)
                }
            },
            required = listOf("search_term")
        )
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val term = req.arguments.strArg("search_term")
            ?: req.arguments.strArg("keyword")
            ?: return@addTool errorResult("search_term is required")
        if (term.isBlank()) return@addTool errorResult("search_term must not be blank")
        val scopeNames = (req.arguments.strArg("search_in") ?: "class")
            .split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val unknown = scopeNames.filter { it !in setOf("class", "method", "field", "code", "comment") }
        if (unknown.isNotEmpty()) {
            return@addTool errorResult("unknown search_in scopes: ${unknown.joinToString(",")} (allowed: class,method,field,code; 'comment' currently aliased to code)")
        }
        val scopes = scopeNames.mapNotNull {
            when (it) {
                "class" -> JadxSession.SearchScope.CLASS
                "method" -> JadxSession.SearchScope.METHOD
                "field" -> JadxSession.SearchScope.FIELD
                "code", "comment" -> JadxSession.SearchScope.CODE
                else -> null
            }
        }.toSet().ifEmpty { setOf(JadxSession.SearchScope.CLASS) }
        val pkg = req.arguments.strArg("package")?.takeIf { it.isNotBlank() }
        val offset = req.arguments.intArg("offset") ?: 0
        val count = req.arguments.intArg("count")
            ?: req.arguments.intArg("limit")
            ?: 20
        val maxScan = req.arguments.intArg("max_scan") ?: 0
        if (offset < 0 || count < 0 || maxScan < 0) {
            return@addTool errorResult("offset, count (limit) and max_scan must be non-negative")
        }
        val result = s.searchClassesAdvanced(term, scopes, pkg, offset, count, maxScan)
        okJson(buildJsonObject {
            put("search_term", term)
            put("search_in", buildJsonArray { scopes.forEach { add(it.name.lowercase()) } })
            pkg?.let { put("package", it) }
            put("offset", offset)
            put("count", result.hits.size)
            put("scanned", result.scanned)
            put("max_scan_reached", result.maxScanReached)
            put("items", buildJsonArray {
                result.hits.forEach { h ->
                    addJsonObject {
                        put("fqn", h.fqn)
                        put("matched_in", buildJsonArray { h.matchedIn.forEach { add(it.name.lowercase()) } })
                        h.snippet?.let { put("snippet", it) }
                    }
                }
            })
        })
    }
}
