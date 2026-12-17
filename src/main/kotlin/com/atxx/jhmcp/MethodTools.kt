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

/**
 * Method-level tools: single-method source/smali, and cross-class method name search.
 */
internal fun Server.registerMethodTools(holder: SessionHolder) {
    addTool(
        name = "get_method_body",
        description = "Read one overload. JSON includes body, mode, fallback status and markers.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("class_name") { put("type", "string") }
                putJsonObject("method_name") { put("type", "string") }
                putJsonObject("overload_index") { put("type", "integer"); put("description", "Zero-based overload index."); put("default", 0) }
                putJsonObject("smali_fallback") { put("type", "boolean"); put("description", "Use smali if Java fails."); put("default", true) }
                putJsonObject("max_bytes") { put("type", "integer"); put("description", "Body byte limit.") }
                putJsonObject("output") {
                    put("type", "string")
                    put("enum", buildJsonArray { add("json"); add("text") })
                    put("default", "json")
                }
            },
            required = listOf("class_name", "method_name")
        )
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val fqn = req.arguments.strArg("class_name") ?: return@addTool errorResult("class_name is required")
        val name = req.arguments.strArg("method_name") ?: return@addTool errorResult("method_name is required")
        val asText = if (req.arguments?.containsKey("output") == true) {
            when (req.arguments.strArg("output")) {
                "text" -> true
                "json" -> false
                else -> return@addTool errorResult("output must be json or text")
            }
        } else false
        val idx = (req.arguments.intArg("overload_index") ?: 0).coerceAtLeast(0)
        val fallback = req.arguments.boolArg("smali_fallback") ?: true
        val cap = req.arguments.intArg("max_bytes") ?: s.maxSourceBytes
        val overloads = s.findMethods(fqn, name)
        if (overloads.isEmpty()) return@addTool methodNotFound(s, fqn, name)
        val m = overloads.getOrNull(idx) ?: return@addTool errorResult(
            "overload_index $idx out of range: $fqn.$name has ${overloads.size} overload(s)"
        )
        val smart = s.getMethodBodySmart(m, cap, fallback)
        if (asText) return@addTool textResult(smart.text)
        okJson(buildJsonObject {
            put("class_name", m.declaringClass?.fullName ?: fqn)
            put("method_name", name)
            put("full_name", m.fullName)
            put("overload_index", idx)
            put("overload_count", overloads.size)
            put("mode", smart.kind)
            put("fell_back", smart.fellBack)
            put("markers", buildJsonArray { smart.markers.forEach { add(it) } })
            put("body", smart.text)
        })
    }

    addTool(
        name = "get_method_smali",
        description = "Read smali for all overloads of a method.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("class_name") { put("type", "string") }
                putJsonObject("method_name") { put("type", "string") }
                putJsonObject("max_bytes") { put("type", "integer"); put("description", "Per-call truncation.") }
            },
            required = listOf("class_name", "method_name")
        )
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val fqn = req.arguments.strArg("class_name") ?: return@addTool errorResult("class_name is required")
        val name = req.arguments.strArg("method_name") ?: return@addTool errorResult("method_name is required")
        val cap = req.arguments.intArg("max_bytes") ?: s.maxSourceBytes
        val (cls, err) = s.resolveClassArg(fqn)
        if (cls == null) return@addTool err!!
        val ms = s.getMethodSmali(cls, name)
        if (!ms.found) {
            return@addTool errorResult(
                "no smali for method ${cls.fullName}.$name" + (ms.note?.let { " ($it)" } ?: "") +
                    ". Check get_class_summary for the exact name (constructors are <init>/<clinit>)."
            )
        }
        val joined = ms.blocks.joinToString("\n\n")
        val header = "// ${cls.fullName}.$name — ${ms.blocks.size} overload(s)\n\n"
        textResult(truncateToBytes(header + joined, cap))
    }

    addTool(
        name = "search_method_by_name",
        description = "Search for methods by name across all classes. Exact match preferred, falls back to substring.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("method_name") { put("type", "string") }
                putJsonObject("limit") { put("type", "integer"); put("default", 100) }
            },
            required = listOf("method_name")
        )
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val name = req.arguments.strArg("method_name") ?: return@addTool errorResult("method_name is required")
        val limit = req.arguments.intArg("limit") ?: 100
        if (limit < 0) return@addTool errorResult("limit must be non-negative")
        val hits = s.searchMethods(name, limit)
        okJson(buildJsonObject {
            put("query", name)
            put("count", hits.size)
            put("items", buildJsonArray {
                hits.forEach { m ->
                    addJsonObject {
                        put("class_name", m.declaringClass?.fullName.orEmpty())
                        put("method_name", m.name)
                        put("full_name", m.fullName)
                    }
                }
            })
        })
    }
}
