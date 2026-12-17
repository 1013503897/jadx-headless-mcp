package com.atxx.jhmcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal fun Server.registerClassTools(holder: SessionHolder) {
    addTool(
        name = "list_classes",
        description = "Page through fully qualified class names.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("prefix") {
                    put("type", "string")
                    put("description", "Class name or package subtree.")
                }
                putJsonObject("app_only") {
                    put("type", "boolean")
                    put("default", false)
                    put("description", "Use the manifest package instead of prefix.")
                }
                putJsonObject("offset") { put("type", "integer"); put("default", 0) }
                putJsonObject("limit") { put("type", "integer"); put("default", 200) }
            }
        )
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val args = req.arguments
        val offset = args.intArg("offset") ?: 0
        val limit = args.intArg("limit") ?: 200
        if (offset < 0 || limit < 0) return@addTool errorResult("offset and limit must be non-negative")

        val prefix = args.strArg("prefix")?.takeIf { it.isNotBlank() }
        val appOnly = if (args?.containsKey("app_only") == true) {
            args.boolArg("app_only") ?: return@addTool errorResult("app_only must be a boolean")
        } else false
        val scope = if (appOnly) {
            if (prefix != null) return@addTool errorResult("Choose either app_only=true or prefix")
            val xml = s.manifestText ?: return@addTool errorResult("AndroidManifest.xml not found")
            MANIFEST_PKG_RE.find(xml)?.groupValues?.get(1)
                ?: return@addTool errorResult("manifest 'package' attribute missing")
        } else prefix

        val names = s.classFqns
        var total = 0
        val items = buildJsonArray {
            if (scope == null) {
                total = names.size
                names.asSequence().drop(offset).take(limit).forEach { add(it) }
            } else {
                // Count all matches without retaining the entire package.
                val subtree = "$scope."
                for (fqn in names) {
                    if (fqn != scope && !fqn.startsWith(subtree)) continue
                    total++
                    if (total > offset && total - offset <= limit) add(fqn)
                }
            }
        }
        okJson(buildJsonObject {
            put("total", total)
            scope?.let { put(if (appOnly) "package" else "prefix", it) }
            put("offset", offset)
            put("limit", limit)
            put("items", items)
        })
    }

    addTool(
        name = "get_class_source",
        description = "Read Java source with smali fallback. For large classes start with get_class_summary. Follow next_offset to page.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("class_name") { put("type", "string"); put("description", "Class FQN, including dotted or $ inner names.") }
                putJsonObject("max_bytes") { put("type", "integer"); put("description", "Output byte limit after decompilation.") }
                putJsonObject("offset") { put("type", "integer"); put("description", "UTF-8 byte offset."); put("default", 0) }
                putJsonObject("smali_fallback") { put("type", "boolean"); put("description", "False keeps partial Java."); put("default", true) }
            },
            required = listOf("class_name")
        )
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val fqn = req.arguments.strArg("class_name") ?: return@addTool errorResult("class_name is required")
        val (cls, err) = s.resolveClassArg(fqn)
        if (cls == null) return@addTool err!!
        val cap = req.arguments.intArg("max_bytes") ?: s.maxSourceBytes
        val fallback = req.arguments.boolArg("smali_fallback") ?: true
        val offset = (req.arguments.intArg("offset") ?: 0).coerceAtLeast(0)
        val window = s.getClassSourceWindow(cls, offset, cap, fallback)
        if (offset == 0 && window.totalBytes <= cap) {
            // Whole class fits the window — return it plain (backwards-compatible, no header).
            textResult(window.text)
        } else {
            val lenBytes = window.text.toByteArray(Charsets.UTF_8).size
            val more = if (window.nextOffset < window.totalBytes) " next_offset=${window.nextOffset}" else " (end)"
            val header = "// [source window] kind=${window.kind} offset=$offset len=$lenBytes " +
                "total_bytes=${window.totalBytes}$more (pass offset to continue, or use get_method_body)\n\n"
            textResult(header + window.text)
        }
    }

    addTool(
        name = "get_class_summary",
        description = "List signatures, fields and nested class names without decompiling.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("class_name") { put("type", "string") }
            },
            required = listOf("class_name")
        )
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val fqn = req.arguments.strArg("class_name") ?: return@addTool errorResult("class_name is required")
        val (cls, err) = s.resolveClassArg(fqn)
        if (cls == null) return@addTool err!!
        okJson(buildJsonObject {
            s.summarizeClass(cls).forEach { (k, v) -> putAny(k, v) }
        })
    }

    addTool(
        name = "get_smali_of_class",
        description = "Read class smali. Page via next_offset. For one method use get_method_smali.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("class_name") { put("type", "string") }
                putJsonObject("max_bytes") { put("type", "integer"); put("description", "Output byte limit.") }
                putJsonObject("offset") { put("type", "integer"); put("description", "UTF-8 byte offset."); put("default", 0) }
            },
            required = listOf("class_name")
        )
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val fqn = req.arguments.strArg("class_name") ?: return@addTool errorResult("class_name is required")
        val (cls, err) = s.resolveClassArg(fqn)
        if (cls == null) return@addTool err!!
        val cap = req.arguments.intArg("max_bytes") ?: s.maxSourceBytes
        val offset = (req.arguments.intArg("offset") ?: 0).coerceAtLeast(0)
        if (offset == 0) {
            // Backwards-compatible path, but annotate paging info when the class overflows the window.
            val (window, total, next) = s.getClassSmaliWindow(cls, 0, cap)
            if (total > cap) {
                val lenBytes = window.toByteArray(Charsets.UTF_8).size
                val header = "// [smali window] offset=0 len=$lenBytes total_bytes=$total next_offset=$next " +
                    "(pass offset=$next to continue, or use get_method_smali)\n\n"
                textResult(header + window)
            } else {
                textResult(window)
            }
        } else {
            val (window, total, next) = s.getClassSmaliWindow(cls, offset, cap)
            val lenBytes = window.toByteArray(Charsets.UTF_8).size
            val more = if (next < total) " next_offset=$next" else " (end)"
            val header = "// [smali window] offset=$offset len=$lenBytes total_bytes=$total$more\n\n"
            textResult(header + window)
        }
    }

    addTool(
        name = "resolve_class",
        description = "Resolve fuzzy or nested names to an exact class name or candidates. Metadata only.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("class_name") { put("type", "string") }
            },
            required = listOf("class_name")
        )
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val fqn = req.arguments.strArg("class_name") ?: return@addTool errorResult("class_name is required")
        val r = s.resolveClassDetailed(fqn)
        okJson(buildJsonObject {
            put("query", fqn)
            put("resolved", r.cls != null)
            r.cls?.let {
                put("full_name", it.fullName)
                put("raw_name", it.rawName)
            }
            put("candidates", buildJsonArray { r.candidates.forEach { add(it) } })
        })
    }
}
