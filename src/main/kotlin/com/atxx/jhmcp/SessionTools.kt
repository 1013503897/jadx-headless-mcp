package com.atxx.jhmcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Lifecycle & introspection tools: status, load_apk, unload_apk. */
internal fun Server.registerSessionTools(holder: SessionHolder) {
    addTool(
        name = "status",
        description = "Current file, load state, class and resource counts.",
        inputSchema = ToolSchema(properties = buildJsonObject {})
    ) { _: CallToolRequest ->
        val snap = holder.snapshot()
        okJson(buildJsonObject {
            put("state", snap.state)
            snap.apkPath?.let { put("apk_path", it) }
            snap.classCount?.let { put("class_count", it) }
            snap.rawClassCount?.let { put("raw_class_count", it) }
            snap.resourceCount?.let { put("resource_count", it) }
            snap.loadDurationMs?.let { put("load_duration_ms", it) }
            snap.loadedAtEpochMs?.let { put("loaded_at_epoch_ms", it) }
            snap.decompileTimeoutMs?.let { put("decompile_timeout_ms", it) }
            snap.threads?.let { put("threads", it) }
            snap.codeCacheSize?.let { put("code_cache_size", it) }
            snap.resourceMode?.let { put("resources", it) }
            snap.includePackages?.takeIf { it.isNotEmpty() }?.let {
                put("include_packages", buildJsonArray { it.forEach { p -> add(p) } })
            }
            snap.excludePackages?.takeIf { it.isNotEmpty() }?.let {
                put("exclude_packages", buildJsonArray { it.forEach { p -> add(p) } })
            }
        })
    }

    addTool(
        name = "load_apk",
        description = "Replace the current file with an APK, DEX or JAR. Waits for indexing. Options override CLI defaults for this load.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("path") { put("type", "string"); put("description", "Absolute file path.") }
                putJsonObject("include_packages") {
                    put("type", "string")
                    put("description", "Keep comma-separated package or class prefixes.")
                }
                putJsonObject("exclude_packages") {
                    put("type", "string")
                    put("description", "Drop comma-separated package or class prefixes.")
                }
                putJsonObject("threads") {
                    put("type", "integer")
                    put("description", "Indexing workers. 0 = all cores.")
                }
                putJsonObject("code_cache_size") {
                    put("type", "integer")
                    put("description", "LRU class limit. 0 = unlimited.")
                }
                putJsonObject("resources") {
                    put("type", "string")
                    put("description", "full, lite (manifest, strings, arsc), or none (manifest only).")
                }
            },
            required = listOf("path")
        )
    ) { req: CallToolRequest ->
        val path = req.arguments.strArg("path") ?: return@addTool errorResult("path is required")
        val options = try {
            holder.defaults.withLoadOverrides(
                includePackages = req.arguments.strArg("include_packages"),
                excludePackages = req.arguments.strArg("exclude_packages"),
                threads = req.arguments.intArg("threads"),
                codeCacheSize = req.arguments.intArg("code_cache_size"),
                resourceMode = req.arguments.strArg("resources"),
            )
        } catch (e: IllegalArgumentException) {
            return@addTool errorResult(e.message ?: "invalid load options")
        }
        runCatching { holder.load(path, options) }.fold(
            onSuccess = { r ->
                okJson(buildJsonObject {
                    put("state", "LOADED")
                    put("apk_path", r.apkPath)
                    put("class_count", r.classCount)
                    put("raw_class_count", r.rawClassCount)
                    put("resource_count", r.resourceCount)
                    put("load_duration_ms", r.loadDurationMs)
                    put("decompile_timeout_ms", r.decompileTimeoutMs)
                    put("threads", r.threads)
                    put("code_cache_size", r.codeCacheSize)
                    put("resources", r.resourceMode)
                    if (r.includePackages.isNotEmpty()) {
                        put("include_packages", buildJsonArray { r.includePackages.forEach { add(it) } })
                    }
                    if (r.excludePackages.isNotEmpty()) {
                        put("exclude_packages", buildJsonArray { r.excludePackages.forEach { add(it) } })
                    }
                })
            },
            onFailure = { e -> errorResult("load failed: ${e.message}") }
        )
    }

    addTool(
        name = "unload_apk",
        description = "Release the current file and free memory.",
        inputSchema = ToolSchema(properties = buildJsonObject {})
    ) { _: CallToolRequest ->
        val wasLoaded = holder.unload()
        okJson(buildJsonObject {
            put("state", "EMPTY")
            put("was_loaded", wasLoaded)
        })
    }
}
