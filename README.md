# jadx-headless-mcp

[![Build on main](https://github.com/1013503897/jadx-headless-mcp/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/1013503897/jadx-headless-mcp/actions/workflows/build.yml) · [Releases](https://github.com/1013503897/jadx-headless-mcp/releases) · [Apache 2.0](LICENSE) · [简体中文](README.zh-CN.md)

**Android static analysis for MCP clients, powered by [JADX](https://github.com/skylot/jadx).**

Inspect an APK’s manifest, follow references across classes and read individual methods from Claude Code, Codex or another Model Context Protocol (MCP) client. The server embeds `jadx-core` in a single JVM and reads APK, DEX and JAR files without running the app or opening the JADX GUI.

[Quick start](#quick-start) · [Comparison](#comparison) · [Example](#example) · [Tools](#tools) · [Configuration](docs/reference.md) · [Migration](docs/reference.md#migrating-from-v082)

## Quick start

Use **JDK 17 or later**. [v0.9.0](https://github.com/1013503897/jadx-headless-mcp/releases/tag/v0.9.0) provides 19 tools. If you are upgrading from v0.8.2, [update calls to the nine retired tools](docs/reference.md#migrating-from-v082) before reconnecting.

### 1. Install the server

| Distribution | Setup |
|---|---|
| [ZIP](https://github.com/1013503897/jadx-headless-mcp/releases/download/v0.9.0/jadx-headless-mcp-0.9.0.zip) | Extract the archive and keep `bin/` and `lib/` together. Use the launcher in step 2. |
| [Portable JAR](https://github.com/1013503897/jadx-headless-mcp/releases/download/v0.9.0/jadx-headless-mcp-0.9.0-all.jar) | [Verify the checksum](docs/reference.md#release-verification) and use the [JAR configuration](docs/reference.md#clients-using-mcpservers). |
| [Claude Code plugin](docs/reference.md#claude-code-plugin) | The plugin downloads and verifies the JAR. Continue with step 3. |

To build from source, run `./gradlew installDist` from the repository root, or `.\gradlew.bat installDist` on Windows. Gradle writes the distribution to `build/install/jadx-headless-mcp/`.

### 2. Connect a client

For clients that use `mcpServers`, set `command` to the absolute path of the launcher. On Windows, use `bin/jadx-headless-mcp.bat`.

```json
{
  "mcpServers": {
    "jadx-headless": {
      "command": "/absolute/path/to/jadx-headless-mcp/bin/jadx-headless-mcp"
    }
  }
}
```

For other configuration formats, see [Claude Code](docs/reference.md#claude-code), [Codex](docs/reference.md#codex) and [VS Code](docs/reference.md#vs-code).

### 3. Open an APK

Reconnect the client and call `status`. An empty server returns `{"state":"EMPTY"}`. Try a request with the absolute path to your APK.

> Open `/work/demo.apk`. Report its package name and version, identify the launcher activity and list that activity’s method signatures.

The client calls `load_apk` and `get_app_info`, then passes `main_activity.class` to `get_class_summary`. If `main_activity` is `null`, use `list_classes` to choose a class.

## Comparison

| Project | Setup | MCP connection | Example workflow |
|---|---|---|---|
| **jadx-headless-mcp** (this project) | Single headless JAR | stdio or [Streamable HTTP](docs/reference.md#streamable-http) | Switch between APK, DEX and JAR files in one session with `load_apk`. |
| [Samael-Z/jadx-headless-mcp](https://github.com/Samael-Z/jadx-headless-mcp#readme) | Headless Java server | Streamable HTTP | Search a code index and reuse cached source across restarts. |
| [JADX-AI-MCP](https://github.com/zinja-coder/jadx-ai-mcp#readme) + [jadx-mcp-server](https://github.com/zinja-coder/jadx-mcp-server#readme) | JADX GUI plugin and Python server | stdio or HTTP | Ask about the class or text selected in the JADX editor. |
| [Mobile Hacking Lab’s JADX plugin](https://github.com/mobilehackinglab/jadx-mcp-plugin#readme) | JADX GUI plugin and Python FastMCP adapter | stdio | List classes and inspect methods in the APK open in JADX. |

## Example

[`demo.Outer`](src/test/resources/fixtures/nested-src/demo/Outer.java) in the test suite defines two overloads. After [building and loading the example JAR](docs/reference.md#example-jar), call `list_members` with `kind="method"` and `filter="overloaded"`. The two matching signatures are `overloaded(int): int` and `overloaded(String): String`.

To read just the second implementation, send these `tools/call` parameters. The overload index starts at zero.

```json
{
  "name": "get_method_body",
  "arguments": {
    "class_name": "demo.Outer",
    "method_name": "overloaded",
    "overload_index": 1,
    "output": "text"
  }
}
```

With `output="text"` the server returns the method body directly.

```java
public String overloaded(String str) {
    return str;
}
```

## Tools

The server exposes the same 19 tools over stdio and Streamable HTTP. Class summaries and member lists use metadata, so you can inspect a class before requesting decompiled code.

| Tool | Purpose |
|---|---|
| `status` | Check the active file, load state, class count and resource count. |
| `load_apk` | Load and index an APK, DEX or JAR by absolute path. |
| `unload_apk` | Release the active file and its indexes. |
| `get_app_info` | Read the package, version, SDK levels, permissions and launcher activity. |
| `get_android_manifest` | Read the full manifest or request a specific `section`. |
| `list_classes` | Page through class names by package or use `app_only=true`. |
| `resolve_class` | Resolve a partial or nested class name and list candidates when ambiguous. |
| `search_classes_by_keyword` | Search class, method or field names, or restrict a code search by package. |
| `search_method_by_name` | Find methods across classes, including nested classes. |
| `get_class_summary` | Inspect method signatures, fields and nested classes. |
| `list_members` | Filter and paginate methods, fields or nested classes. |
| `get_class_source` | Read Java source with automatic smali fallback. |
| `get_method_body` | Read one overload as structured JSON or plain text. |
| `get_smali_of_class` | Read a class’s smali disassembly in pages. |
| `get_method_smali` | Read smali for all overloads of a method. |
| `get_xrefs` | Find references to a class, method or field, optionally with line numbers. |
| `get_strings` | Filter string resources by name or value. |
| `list_resource_files` | List files available in the current resource mode. |
| `get_resource_file` | Read a resource as decoded text or Base64. |

## Deployment

By default, the client starts a local process over stdio. Each process holds one file at a time. Calling `load_apk` again replaces it.

[Streamable HTTP](docs/reference.md#streamable-http) lets several clients connect to one process. All sessions share the active file and resolve paths on the server. **The HTTP endpoint has no built-in authentication.** Keep it on loopback or restrict access through an authenticated proxy or VPN.

[Startup options](docs/reference.md#startup-options) · [Memory tuning](docs/reference.md#memory-tuning) · [Release verification](docs/reference.md#release-verification) · [Migration guide](docs/reference.md#migrating-from-v082)

## Integrations

[REA](https://github.com/morluto/rea) uses `jadx-headless-mcp` for [Android static analysis](https://github.com/morluto/rea/blob/main/third_party/README.md).

[![Featured on Made with REA](https://madewithrea.com/badges/featured.svg)](https://madewithrea.com/builds/jadx-headless-mcp-headless-mcp-server-for-llm-driven-apk-analysis)

## License

Licensed under [Apache 2.0](LICENSE). Built with [JADX](https://github.com/skylot/jadx) and the [MCP Kotlin SDK](https://github.com/modelcontextprotocol/kotlin-sdk).

---

If this tool helped you analyze an Android app, [give it a star on GitHub](https://github.com/1013503897/jadx-headless-mcp).
