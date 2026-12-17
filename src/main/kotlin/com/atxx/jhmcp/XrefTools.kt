package com.atxx.jhmcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal fun Server.registerXrefTools(holder: SessionHolder) {
    addTool(
        name = "get_xrefs",
        description = "Find references. Supply member_name for methods or fields only.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("class_name") { put("type", "string") }
                putJsonObject("kind") {
                    put("type", "string")
                    put("enum", buildJsonArray { add("class"); add("method"); add("field") })
                }
                putJsonObject("member_name") { put("type", "string") }
                putJsonObject("limit") { put("type", "integer"); put("default", 200) }
                putJsonObject("resolve_line") {
                    put("type", "boolean")
                    put("description", "Include line numbers. Decompiles referencing classes.")
                    put("default", false)
                }
            },
            required = listOf("class_name", "kind"),
        ),
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val args = req.arguments
        val fqn = args.strArg("class_name") ?: return@addTool errorResult("class_name is required")
        val kind = args.strArg("kind")
        val limit = args.intArg("limit") ?: 200
        if (limit < 0) return@addTool errorResult("limit must be non-negative")
        val resolveLine = args.boolArg("resolve_line") ?: false

        when (kind) {
            "class" -> {
                if (args?.containsKey("member_name") == true) {
                    return@addTool errorResult("Omit member_name for kind=class")
                }
                val (cls, err) = s.resolveClassArg(fqn)
                if (cls == null) return@addTool err!!
                renderUsage(cls.fullName, cls.useIn, limit, s, resolveLine)
            }
            "method", "field" -> {
                val member = (args?.get("member_name") as? JsonPrimitive)
                    ?.takeIf { it.isString && it.content.isNotBlank() }?.content
                    ?: return@addTool errorResult("member_name is required for kind=$kind")
                if (kind == "method") {
                    val m = s.findMethod(fqn, member) ?: return@addTool methodNotFound(s, fqn, member)
                    renderUsage(m.fullName, m.useIn, limit, s, resolveLine)
                } else {
                    val (cls, err) = s.resolveClassArg(fqn)
                    if (cls == null) return@addTool err!!
                    val f = s.metadataFields(cls).firstOrNull { it.name == member }
                        ?: return@addTool errorResult("field not found: ${cls.fullName}.$member — see get_class_summary")
                    renderUsage(f.fullName, f.useIn, limit, s, resolveLine)
                }
            }
            else -> errorResult("kind must be class, method or field")
        }
    }
}
