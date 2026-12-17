package com.atxx.jhmcp

import io.modelcontextprotocol.kotlin.sdk.server.ClientConnection
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.Proxy

/**
 * End-to-end test THROUGH the MCP tool layer: it registers the real tools on a real [Server] via the
 * same [registerTools] used by main(), then drives a loaded session by invoking the registered tool
 * handlers by name — exercising input-schema argument parsing and the CallToolResult shape, which the
 * helper-level unit tests do not cover. Tool handlers never touch their ClientConnection receiver, so
 * a throwing Proxy stands in for it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class McpToolLayerTest {

    private lateinit var holder: SessionHolder
    private lateinit var server: Server
    private lateinit var conn: ClientConnection

    @BeforeAll
    fun setup() {
        val jar = NestedFixture.buildJar()
        holder = SessionHolder(
            SessionConfig(threads = 1, resourceMode = ResourceMode.NONE, decompileTimeoutMs = 30_000L),
        )
        runBlocking { holder.load(jar.absolutePath) }

        server = Server(
            serverInfo = Implementation(name = "jadx-headless-mcp-test", version = "0.0.0"),
            options = ServerOptions(
                capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = null)),
            ),
        )
        registerTools(server, holder)

        conn = Proxy.newProxyInstance(
            ClientConnection::class.java.classLoader,
            arrayOf(ClientConnection::class.java),
        ) { _, method, _ ->
            throw UnsupportedOperationException("ClientConnection.${method.name} is not available in this unit test")
        } as ClientConnection
    }

    @AfterAll
    fun tearDown() {
        runBlocking {
            server.close()
            holder.unload()
        }
    }

    private fun call(name: String, args: JsonObject = buildJsonObject {}): CallToolResult {
        val tool = server.tools[name] ?: error("tool '$name' not registered")
        return runBlocking { tool.handler.invoke(conn, CallToolRequest(CallToolRequestParams(name = name, arguments = args))) }
    }

    private fun CallToolResult.text(): String =
        content.filterIsInstance<TextContent>().joinToString("\n") { it.text.orEmpty() }

    private fun CallToolResult.obj(): JsonObject {
        assertFalse(isError == true, text())
        return json.parseToJsonElement(text()).jsonObject
    }

    @Test
    fun `catalog contains exactly the 19 supported tools`() {
        val expected = setOf(
            "status", "load_apk", "unload_apk", "get_app_info", "get_android_manifest",
            "list_classes", "get_class_source", "get_smali_of_class", "get_class_summary", "resolve_class",
            "get_method_body", "get_method_smali", "search_method_by_name", "search_classes_by_keyword",
            "get_strings", "list_resource_files", "get_resource_file", "list_members", "get_xrefs",
        )
        assertEquals(expected, server.tools.keys)
    }

    @Test
    fun `schemas describe the grouped queries`() {
        fun schema(name: String) = server.tools.getValue(name).tool.inputSchema
        fun property(name: String, arg: String) = schema(name).properties.orEmpty().getValue(arg).jsonObject
        assertEquals("false", property("list_classes", "app_only").getValue("default").jsonPrimitive.content)
        assertEquals("json", property("get_method_body", "output").getValue("default").jsonPrimitive.content)
        for ((name, kinds) in mapOf(
            "get_xrefs" to setOf("class", "method", "field"),
            "list_members" to setOf("method", "field", "inner"),
        )) {
            assertEquals(setOf("class_name", "kind"), schema(name).required.orEmpty().toSet())
            val options = property(name, "kind").getValue("enum").jsonArray
            assertEquals(kinds, options.map { it.jsonPrimitive.content }.toSet())
        }
    }

    @Test
    fun `member pages include signatures field types and raw nested names`() {
        fun members(kind: String, offset: Int = 0, limit: Int = 100) = call("list_members", buildJsonObject {
            put("class_name", "demo.Outer")
            put("kind", kind)
            put("offset", offset)
            put("limit", limit)
        }).obj()
        val methods = members("method").getValue("items").jsonArray
        assertTrue(methods.any { it.jsonObject.getValue("signature").jsonPrimitive.content.startsWith("outerMethod(") })
        val fields = members("field").getValue("items").jsonArray
        val field = fields.single { it.jsonObject.getValue("name").jsonPrimitive.content == "outerField" }
        assertEquals("int", field.jsonObject.getValue("type").jsonPrimitive.content)
        val inners = members("inner").getValue("items").jsonArray
        assertEquals(2, inners.size)
        assertTrue(inners.any { it.jsonObject.getValue("raw_name").jsonPrimitive.content == "demo.Outer\$Nested" })
        val last = members("inner", offset = 1, limit = Int.MAX_VALUE)
        assertEquals(inners.drop(1), last.getValue("items").jsonArray)
        assertEquals("2", last.getValue("total_matching").jsonPrimitive.content)
        assertEquals("1", last.getValue("count").jsonPrimitive.content)
        assertTrue(members("inner", limit = 0).getValue("items").jsonArray.isEmpty())
        assertTrue(members("inner", offset = Int.MAX_VALUE).getValue("items").jsonArray.isEmpty())
        val filtered = call("list_members", buildJsonObject {
            put("class_name", "demo.Outer")
            put("kind", "method")
            put("filter", "OUTERMETH")
            put("names_only", true)
        }).obj()
        assertEquals(listOf("outerMethod"), filtered.getValue("items").jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun `xref kinds select the requested target`() {
        for ((kind, member) in mapOf("class" to null, "method" to "outerMethod", "field" to "outerField")) {
            val result = call("get_xrefs", buildJsonObject {
                put("class_name", "demo.Outer")
                put("kind", kind)
                if (member != null) put("member_name", member)
                put("limit", 1)
            }).obj()
            val expected = if (member == null) "demo.Outer" else "demo.Outer.$member"
            assertEquals(expected, result.getValue("target").jsonPrimitive.content)
            assertTrue(result.getValue("items").jsonArray.size <= 1)
            assertEquals("false", result.getValue("resolve_line").jsonPrimitive.content)
        }
    }

    @Test
    fun `method text output matches the body of the selected overload`() {
        fun method(index: Int, output: String? = null) = buildJsonObject {
            put("class_name", "demo.Outer")
            put("method_name", "overloaded")
            put("overload_index", index)
            if (output != null) put("output", output)
        }
        for (index in 0..1) {
            val result = call("get_method_body", method(index)).obj()
            assertEquals("2", result.getValue("overload_count").jsonPrimitive.content)
            assertEquals(index.toString(), result.getValue("overload_index").jsonPrimitive.content)
            assertEquals(result, call("get_method_body", method(index, "json")).obj())
            assertEquals(result.getValue("body").jsonPrimitive.content, call("get_method_body", method(index, "text")).text())
        }
        assertTrue(call("get_method_body", method(2)).isError == true)
        assertTrue(call("get_method_body", method(0, "xml")).isError == true)
    }

    @Test
    fun `invalid grouped arguments produce actionable errors`() {
        fun invalid(tool: String, kind: String? = null, vararg extras: Pair<String, Any>) {
            val result = call(tool, buildJsonObject {
                put("class_name", "demo.Outer")
                if (kind != null) put("kind", kind)
                for ((k, v) in extras) putAny(k, v)
            })
            assertTrue(result.isError == true, "$tool($kind): ${result.text()}")
        }
        for (tool in listOf("list_members", "get_xrefs")) {
            invalid(tool)
            invalid(tool, "unknown")
            invalid(tool, "method", "limit" to -1)
        }
        invalid("list_members", "field", "offset" to -1)
        invalid("get_xrefs", "field")
        invalid("get_xrefs", "method", "member_name" to " ")
        invalid("get_xrefs", "class", "member_name" to "outerMethod")
        val conflict = call("list_classes", buildJsonObject { put("prefix", "demo"); put("app_only", true) })
        assertTrue(conflict.isError == true && "prefix" in conflict.text())
        val missingManifest = call("list_classes", buildJsonObject { put("app_only", true) })
        assertTrue(missingManifest.isError == true && "AndroidManifest" in missingManifest.text())
    }

    @Test
    fun `immediate EOF closes the stdio server without a handshake`() {
        val isolated = Server(
            serverInfo = Implementation(name = "stdio-test", version = "0.0.0"),
            options = ServerOptions(capabilities = ServerCapabilities()),
        )
        var closed = false
        isolated.onClose { closed = true }
        val output = ByteArrayOutputStream()
        runBlocking {
            withTimeout(10_000) { runStdio(isolated, byteArrayOf().inputStream(), output) }
        }
        assertTrue(closed)
        assertTrue(isolated.sessions.isEmpty())
        assertEquals(0, output.size())
    }

    @Test
    fun `bad replacement paths preserve the active APK and its status`() {
        val before = holder.snapshot()
        val directory = File(requireNotNull(before.apkPath)).parentFile
        for (path in listOf(directory, File(directory, "missing.apk"))) {
            val result = call("load_apk", buildJsonObject { put("path", path.absolutePath) })
            assertTrue(result.isError == true)
            assertEquals(before, holder.snapshot())
            assertTrue(call("list_classes").text().contains("demo.Outer"))
        }
    }

    @Test
    fun `negative pagination returns tool errors`() {
        assertTrue(call("list_classes", buildJsonObject { put("limit", -1) }).isError == true)
        assertTrue(call("list_resource_files", buildJsonObject { put("limit", -1) }).isError == true)
        for (key in listOf("offset", "count", "limit", "max_scan")) {
            val result = call("search_classes_by_keyword", buildJsonObject {
                put("search_term", "demo")
                put(key, -1)
            })
            assertTrue(result.isError == true, key)
        }
    }

    @Test
    fun `search keeps only the requested page without overflowing large counts`() {
        fun page(offset: Int, count: Int) = json.parseToJsonElement(
            call("search_classes_by_keyword", buildJsonObject {
                put("search_term", "demo")
                put("offset", offset)
                put("count", count)
            }).text(),
        ).jsonObject

        val all = page(0, 100).getValue("items").jsonArray
        assertTrue(all.size >= 2)
        assertEquals(all.drop(1), page(1, Int.MAX_VALUE).getValue("items").jsonArray)
        assertEquals(all.drop(1).take(1), page(1, 1).getValue("items").jsonArray)
        assertTrue(page(Int.MAX_VALUE, 10).getValue("items").jsonArray.isEmpty())
        assertEquals("0", page(0, 0).getValue("scanned").jsonPrimitive.content)
    }

    @Test
    fun `list_classes counts prefix matches even for empty and out of range pages`() {
        fun page(prefix: String, offset: Int, limit: Int) = call("list_classes", buildJsonObject {
            put("prefix", prefix)
            put("offset", offset)
            put("limit", limit)
        }).obj()
        val all = page("demo", 0, Int.MAX_VALUE)
        val names = all.getValue("items").jsonArray
        assertTrue(names.size >= 2)
        assertEquals(names.size.toString(), all.getValue("total").jsonPrimitive.content)
        assertEquals(names.drop(1), page("demo", 1, Int.MAX_VALUE).getValue("items").jsonArray)
        val none = page("demo", Int.MAX_VALUE, 0)
        assertEquals(all["total"], none["total"])
        assertTrue(none.getValue("items").jsonArray.isEmpty())
        assertTrue(page("dem", 0, 1).getValue("items").jsonArray.isEmpty())
    }

    @Test
    fun `list_classes returns the fixture classes`() {
        val r = call("list_classes")
        assertFalse(r.isError == true, "list_classes errored: ${r.text()}")
        assertTrue(r.text().contains("demo.Outer"), "list_classes missing demo.Outer: ${r.text()}")
    }

    @Test
    fun `resolve_class maps a nested raw name to its dotted FQN`() {
        val r = call("resolve_class", buildJsonObject { put("class_name", "demo.Outer\$Nested") })
        assertFalse(r.isError == true, "resolve_class errored: ${r.text()}")
        assertTrue(r.text().contains("demo.Outer.Nested"), "resolve_class result=${r.text()}")
    }

    @Test
    fun `get_class_source decompiles the fixture class`() {
        val r = call("get_class_source", buildJsonObject { put("class_name", "demo.Outer") })
        assertFalse(r.isError == true, "get_class_source errored: ${r.text()}")
        val src = r.text()
        assertTrue(src.contains("outerMethod") || src.contains("class Outer"), "src=$src")
    }

    @Test
    fun `get_class_summary lists methods without full decompile`() {
        val r = call("get_class_summary", buildJsonObject { put("class_name", "demo.Outer") })
        assertFalse(r.isError == true, "get_class_summary errored: ${r.text()}")
        assertTrue(r.text().contains("outerMethod"), "summary=${r.text()}")
    }

    @Test
    fun `unknown class yields an error result, not an exception`() {
        val r = call("get_class_source", buildJsonObject { put("class_name", "demo.DoesNotExist") })
        assertTrue(r.isError == true, "expected isError for a missing class; got ${r.text()}")
    }

    @Test
    fun `get_class_source offset paging reassembles the whole class`() {
        val full = call("get_class_source", buildJsonObject {
            put("class_name", "demo.Outer"); put("max_bytes", 100_000)
        }).text()
        val totalBytes = full.toByteArray(Charsets.UTF_8).size
        assertTrue(totalBytes > 16, "fixture too small to exercise paging: $totalBytes bytes")

        val reassembled = StringBuilder()
        var offset = 0
        var guard = 0
        while (offset < totalBytes && guard++ < 10_000) {
            val page = call("get_class_source", buildJsonObject {
                put("class_name", "demo.Outer"); put("max_bytes", 16); put("offset", offset)
            }).text()
            assertTrue(page.startsWith("// [source window]"), "expected a window header, got: ${page.take(60)}")
            reassembled.append(page.substringAfter("\n\n"))
            val next = Regex("next_offset=(\\d+)").find(page)?.groupValues?.get(1)?.toInt() ?: break
            assertTrue(next > offset, "paging must advance (offset=$offset next=$next)")
            offset = next
        }
        assertEquals(full, reassembled.toString(), "paged windows must reassemble the full source")
    }
}
