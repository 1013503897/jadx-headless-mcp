package com.atxx.jhmcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import jadx.api.JavaClass
import jadx.api.JavaNode
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal fun Server.registerMemberTools(holder: SessionHolder) {
    addTool(
        name = "list_members",
        description = "List methods, fields or nested classes. Includes signatures, types or raw names.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("class_name") { put("type", "string") }
                putJsonObject("kind") {
                    put("type", "string")
                    put("enum", buildJsonArray { add("method"); add("field"); add("inner") })
                }
                putJsonObject("filter") { put("type", "string"); put("description", "Case-insensitive name substring.") }
                putJsonObject("offset") { put("type", "integer"); put("default", 0) }
                putJsonObject("limit") { put("type", "integer"); put("default", 100) }
                putJsonObject("names_only") { put("type", "boolean"); put("default", false) }
            },
            required = listOf("class_name", "kind"),
        ),
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val args = req.arguments
        val fqn = args.strArg("class_name") ?: return@addTool errorResult("class_name is required")
        val kind = args.strArg("kind")
        val (cls, err) = s.resolveClassArg(fqn)
        if (cls == null) return@addTool err!!
        val offset = args.intArg("offset") ?: 0
        val limit = args.intArg("limit") ?: 100
        if (offset < 0 || limit < 0) return@addTool errorResult("offset and limit must be non-negative")
        val page = MemberPage(
            cls = cls,
            offset = offset,
            limit = limit,
            filter = args.strArg("filter"),
            namesOnly = args.boolArg("names_only") ?: false,
        )

        // Use ClassNode metadata. JavaClass.methods and .fields can trigger decompilation.
        try {
            when (kind) {
                "method" -> page.render(s.metadataMethods(cls)) { m ->
                    put("name", m.name)
                    put("full_name", "${cls.fullName}.${m.name}")
                    put("signature", s.methodSignature(m))
                    put("is_constructor", m.isConstructor)
                    put("def_pos", m.defPos)
                }
                "field" -> page.render(s.metadataFields(cls)) { f ->
                    put("name", f.name)
                    put("full_name", f.fullName)
                    put("type", f.type.toString())
                }
                "inner" -> page.render(s.metadataInnerClasses(cls)) { c ->
                    put("full_name", c.fullName)
                    put("raw_name", c.rawName)
                    put("name", c.name)
                }
                else -> errorResult("kind must be method, field or inner")
            }
        } catch (e: Exception) {
            errorResult("Could not list members of ${cls.fullName}: ${e.message}")
        }
    }
}

private class MemberPage(
    val cls: JavaClass,
    val offset: Int,
    val limit: Int,
    val filter: String?,
    val namesOnly: Boolean,
) {
    /** Format signatures and types only for the requested page. */
    fun <T : JavaNode> render(nodes: List<T>, detail: JsonObjectBuilder.(T) -> Unit): CallToolResult {
        // Count matches without allocating a second list or adding offset + limit.
        var total = 0
        val items = buildJsonArray {
            for (node in nodes) {
                if (filter != null && !node.name.contains(filter, ignoreCase = true)) continue
                total++
                if (total <= offset || total - offset > limit) continue
                if (namesOnly) add(node.name) else addJsonObject { detail(node) }
            }
        }
        return okJson(buildJsonObject {
            put("class_name", cls.fullName)
            put("total_matching", total)
            put("offset", offset)
            put("limit", limit)
            put("count", items.size)
            put("items", items)
        })
    }
}
