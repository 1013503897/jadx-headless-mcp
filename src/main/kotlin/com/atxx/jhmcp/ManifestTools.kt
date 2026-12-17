package com.atxx.jhmcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** AndroidManifest-derived tools: get_app_info and get_android_manifest. */
internal fun Server.registerManifestTools(holder: SessionHolder) {
    addTool(
        name = "get_app_info",
        description = "Package, version, SDK levels and permissions. Includes main_activity (class, raw, package) or null.",
        inputSchema = ToolSchema(properties = buildJsonObject {})
    ) { _: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val xml = s.manifestText
        if (xml == null) errorResult("AndroidManifest.xml not found")
        else okJson(parseManifestSummary(xml))
    }

    addTool(
        name = "get_android_manifest",
        description = "Read decoded manifest XML. Use section to reduce large responses.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("section") {
                    put("type", "string")
                    put("description", "permissions, activities, services, providers, receivers, or application.")
                }
                putJsonObject("max_bytes") { put("type", "integer"); put("description", "Output byte limit.") }
            }
        )
    ) { req: CallToolRequest ->
        val s = holder.current() ?: return@addTool noApkLoaded()
        val xml = s.manifestText ?: return@addTool errorResult("AndroidManifest.xml not found")
        val section = req.arguments.strArg("section")?.lowercase()
        val cap = req.arguments.intArg("max_bytes") ?: s.maxSourceBytes
        val sliced = if (section.isNullOrBlank()) xml else sliceManifest(xml, section)
            ?: return@addTool errorResult("unknown section: $section (expected permissions|activities|services|providers|receivers|application)")
        textResult(truncateToBytes(sliced, cap))
    }
}
