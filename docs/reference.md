# Configuration and usage reference

[Project overview](../README.md) · [简体中文](reference.zh-CN.md)

| Task | Documentation |
|---|---|
| Connect an MCP client | [Claude Code](#claude-code) · [Claude Code plugin](#claude-code-plugin) · [Codex](#codex) · [VS Code](#vs-code) · [Other clients](#clients-using-mcpservers) |
| Run the server | [Build](#build) · [Command line](#command-line) · [Startup options](#startup-options) · [Streamable HTTP](#streamable-http) |
| Inspect a file | [Tool list](../README.md#tools) · [Query options](#query-options) · [Example JAR](#example-jar) |
| Tune performance | [Architecture](#architecture) · [Memory tuning](#memory-tuning) |
| Upgrade or verify a release | [Migration from v0.8.2](#migrating-from-v082) · [SHA-256 verification](#release-verification) · [Dependency updates](#dependency-updates) |

## MCP client configuration

Choose one way to register `jadx-headless` in each client. The Windows examples assume you installed the distribution under `C:/tools/jadx-headless-mcp/` or saved the portable JAR as `C:/tools/jadx-headless-mcp.jar`. Substitute your own absolute paths.

### Claude Code

For a manual install, run one of these commands. The `-s user` option makes the server available across projects. Omit it to register the server for the current project only.

```powershell
# Launcher
claude mcp add jadx-headless -s user -- C:/tools/jadx-headless-mcp/bin/jadx-headless-mcp.bat

# Portable JAR
claude mcp add jadx-headless -s user -- java -jar C:/tools/jadx-headless-mcp.jar
```

### Clients using `mcpServers`

**Claude Desktop, Cursor, Windsurf, Cline, Roo Code, LM Studio and Gemini CLI** use `mcpServers`. Use the [launcher example](../README.md#quick-start) or point the client at the JAR.

```json
{
  "mcpServers": {
    "jadx-headless": {
      "command": "java",
      "args": ["-jar", "C:/tools/jadx-headless-mcp.jar"]
    }
  }
}
```

The config file depends on the client. For example, Claude Desktop reads `claude_desktop_config.json`, Cursor uses `.cursor/mcp.json` and Windsurf uses `~/.codeium/windsurf/mcp_config.json`.

### VS Code

VS Code with GitHub Copilot reads the `servers` object in `.vscode/mcp.json`.

```json
{
  "servers": {
    "jadx-headless": {
      "type": "stdio",
      "command": "C:/tools/jadx-headless-mcp/bin/jadx-headless-mcp.bat"
    }
  }
}
```

### Codex

Codex reads its server configuration from a TOML table in `~/.codex/config.toml`.

```toml
[mcp_servers.jadx-headless]
command = "java"
args = ["-jar", "C:/tools/jadx-headless-mcp.jar"]
```

### Preloading a file

To preload an APK, append `"--apk", "C:/work/demo.apk"` to the `args` array. When using `java`, keep `"-jar"` and the JAR path first. To switch files during a session, call `load_apk`.

## Claude Code plugin

To use the release pinned in [`.mcp.json`](../.mcp.json), put JDK 17 or later on `PATH` and run these commands in Claude Code.

```text
/plugin marketplace add 1013503897/jadx-headless-mcp
/plugin install jadx-headless@jadx-headless-mcp
```

On first use, the plugin downloads the JAR, checks its SHA-256 digest and caches it. It also provides the `/jadx-headless:open-apk` skill. See [PLUGIN.md](../PLUGIN.md) for local development and release instructions.

## Build

Run `./gradlew installDist` from the repository root to generate the launcher under `build/install/jadx-headless-mcp/bin/`. Keep `bin/` and `lib/` together when moving the distribution. For a single JAR with all dependencies, run the tests and the `shadowJar` task from the repository root.

```bash
./gradlew test shadowJar
```

On Windows, run `.\gradlew.bat test shadowJar`. The JAR appears in `build/libs/jadx-headless-mcp-<version>-all.jar`. Use `distZip` to package the launcher and libraries together.

You can also download a JAR or ZIP from [GitHub Releases](https://github.com/1013503897/jadx-headless-mcp/releases). Follow the README for the version you download.

## Command line

In stdio mode, the client usually starts the server. To check the available options or preload a file from a terminal, use the launcher directly.

```bash
./build/install/jadx-headless-mcp/bin/jadx-headless-mcp --help
./build/install/jadx-headless-mcp/bin/jadx-headless-mcp --apk /work/demo.apk --max-source-bytes 200000
```

The second command waits for MCP requests on stdin. The server reserves stdout for protocol messages and writes logs to stderr.

### Startup options

| Option | Default | Effect |
|---|---|---|
| `--apk <path>` | No file | Loads an APK, DEX or JAR at startup. |
| `--max-source-bytes <n>` | `60000` | Limits the size of a source response. Override it per request with `max_bytes`. |
| `--threads <n>` | `min(CPU, 4)` | Sets the number of JADX preprocessing workers. Use `0` for all cores. |
| `--include-packages <list>` | All | Keeps matching package or class prefixes, e.g. `com.example,org.demo`. |
| `--exclude-packages <list>` | None | Drops matching prefixes, e.g. `androidx,kotlin`. Exclusions take priority. |
| `--code-cache-size <n>` | `64` | Caches decompiled top-level classes and evicts the least recently used first. Use `0` for an unlimited cache. |
| `--resources <full\|lite\|none>` | `full` | `full` exposes all files. `lite` exposes the manifest, string XML files and `resources.arsc`. `none` exposes only the manifest and disables `get_strings`. |
| `--max-scan <n>` | `0` | Caps the number of classes searched for code. With `0`, the cap is 20,000 with a package filter and 5,000 without one. |
| `--decompile-timeout-ms <n>` | `90000` | Limits decompilation time per class. Code searches allow at most 20 seconds per class. |

Both package options accept comma-separated prefixes and can be repeated. To change settings for a single file, pass `threads`, `include_packages`, `exclude_packages`, `code_cache_size` or `resources` to `load_apk`.

## Streamable HTTP

Use Streamable HTTP to run the server separately from the client. Start it on the machine that holds the APK.

```bash
./build/install/jadx-headless-mcp/bin/jadx-headless-mcp --transport http
```

The default endpoint is `http://127.0.0.1:8080/mcp`. For example, to connect Claude Code on the same machine, run the following in a second terminal.

```bash
claude mcp add --transport http jadx-headless http://127.0.0.1:8080/mcp
```

> **The server has no built-in authentication.** Keep the loopback address and use an SSH tunnel for remote access, or use an authenticated reverse proxy or VPN. Binding to `0.0.0.0` exposes the listener on all IPv4 interfaces. Keep it off untrusted networks.

| Option | Default | Effect |
|---|---|---|
| `--transport <stdio\|http>` | `stdio` | Selects the MCP transport. |
| `--host <addr>` | `127.0.0.1` | Sets the HTTP bind address. |
| `--port <n>` | `8080` | Sets the listening port. |
| `--path <p>` | `/mcp` | Sets the endpoint for POST, GET and DELETE. |
| `--allowed-host <h>` | Loopback only | Allows another `Host` value, e.g. `--allowed-host a.example.com`. Repeat for additional hosts. |
| `--no-dns-rebinding-protection` | Off | Disables `Host` and `Origin` validation. Leave protection enabled unless a trusted proxy enforces equivalent checks. |

- **File paths** are resolved on the server. `load_apk` sends the path string. Copy the file to the server first.
- **All sessions share one loaded file** per process. Switching files affects every connected client.
- **Idle sessions** expire after 30 minutes by default in MCP Kotlin SDK 0.16.0. If an expired session ID returns HTTP 404, initialize a new session and call `status` to check the active file.

## Query options

`load_apk` validates the path before releasing the current file. A missing or unreadable path leaves the session intact. Once validation succeeds, the server releases the previous file before parsing the new one. Call `status` after a parsing error to check the session.

| Task | Parameters and behavior |
|---|---|
| Read the manifest | `get_app_info` and `get_android_manifest` require `AndroidManifest.xml`. Use `section="permissions"` or `section="activities"` to read one part of the manifest. |
| Limit the class list | `list_classes` accepts a package `prefix` or `app_only=true`. The latter uses the manifest package and its subpackages. Choose one of these filters. |
| Search names or code | `search_classes_by_keyword` accepts a comma-separated `search_in` list of `class`, `method`, `field` and `code`. For `code`, set `package` to narrow the search and `max_scan` to limit the number of classes processed. |
| Find a method | `search_method_by_name` tries exact matches first, then falls back to substring matches. |
| Page through members | Set `kind` to `method`, `field` or `inner` in `list_members`. Use `filter` for a case-insensitive substring, `names_only=true` for a compact response, and `offset` and `limit` for paging. |
| Read decompiled code | `get_class_source` and `get_method_body` can fall back to smali. Set `smali_fallback=false` to disable fallback. The default JSON from `get_method_body` includes `mode`, `fell_back`, `markers` and `body`. |
| Locate references | In `get_xrefs`, supply `member_name` only for a field or method. Set `resolve_line=true` to request line numbers. This may decompile the referring classes. |

### Example JAR

To reproduce the [method example](../README.md#example) with JDK 17 or later, run these commands from the repository root.

```shell
javac --release 8 -d build/example-classes src/test/resources/fixtures/nested-src/demo/Outer.java
jar --create --file build/example.jar -C build/example-classes .
```

Call `load_apk` with the absolute path to `build/example.jar`. The following `tools/call` parameters select the two overloads in `demo.Outer`.

```json
{
  "name": "list_members",
  "arguments": {
    "class_name": "demo.Outer",
    "kind": "method",
    "filter": "overloaded"
  }
}
```

## Architecture

```text
MCP client
  → stdio or Streamable HTTP (Ktor CIO)
  → MCP Kotlin SDK
  → SessionHolder → JadxSession → JadxDecompiler (jadx-core)
```

`SessionHolder` serializes file loads and unloads. Listing classes and reading summaries use metadata. Reading source or smali, searching code and resolving reference line numbers can trigger work on individual classes.

For large classes, start with `get_class_summary` and request one method with `get_method_body`. To page through class source or smali, pass `next_offset` back as `offset` in UTF-8 bytes.

JADX finishes decompiling the class before the server applies `max_bytes`. To bound the wait, use `--decompile-timeout-ms`. Queue time has a separate limit of 30 seconds or the task timeout, whichever is shorter.

## Memory tuning

The launcher sets `-XX:MaxRAMPercentage=60.0`. To set a fixed heap limit, use `JAVA_OPTS` with the launcher or pass `-Xmx` directly to `java` before `-jar`.

```bash
JAVA_OPTS="-Xmx8g" ./build/install/jadx-headless-mcp/bin/jadx-headless-mcp
java -Xmx8g -jar /opt/tools/jadx-headless-mcp.jar
```

## Migrating from v0.8.2

v0.9.0 replaces nine tool names with the calls below. The old names have no aliases. Update scripts and prompts that refer to them, restart the server and refresh the tool list. If you used the earlier preview, remove `--tool-profile` and its value.

| v0.8.2 tool | Use in v0.9.0 |
|---|---|
| `get_main_activity_class` | Read `main_activity` from `get_app_info`. It contains `class`, `raw` and `package`, or is `null` when no launcher is found. |
| `get_main_application_classes_names` | `list_classes(app_only=true)`. Omit `prefix`. The default page size is 200. |
| `get_methods_of_class` | `list_members(kind="method", …)` |
| `get_fields_of_class` | `list_members(kind="field", …)` |
| `get_inner_classes` | `list_members(kind="inner", …)`. Each entry includes both `full_name` and `raw_name`. |
| `get_method_by_name` | `get_method_body(output="text", …)`. The default `overload_index` is 0. |
| `get_xrefs_to_class` | `get_xrefs(kind="class", …)`. Omit `member_name`. |
| `get_xrefs_to_method` | `get_xrefs(kind="method", …)`. Rename `method_name` to `member_name`. |
| `get_xrefs_to_field` | `get_xrefs(kind="field", …)`. Rename `field_name` to `member_name`. |

Keep `class_name` for member and reference queries, and both `class_name` and `method_name` for `get_method_body`. `list_members` returns up to 100 entries by default. Use `offset` and `limit` for subsequent pages.

## Release verification

Since v0.7.1, each [release](https://github.com/1013503897/jadx-headless-mcp/releases) includes `jadx-headless-mcp.sha256` for the portable JAR. Save both files in the same directory under their original names. Run the command for your platform before renaming the JAR.

```bash
# Linux
sha256sum -c jadx-headless-mcp.sha256

# macOS
shasum -a 256 -c jadx-headless-mcp.sha256
```

```powershell
# Windows PowerShell
$hash, $file = (Get-Content -Raw .\jadx-headless-mcp.sha256).Trim() -split '\s+', 2
(Get-FileHash -Algorithm SHA256 -LiteralPath $file).Hash -eq $hash
```

A match prints `OK` or `True`. When releasing, keep the digest in [`.mcp.json`](../.mcp.json) in sync with the JAR for the pinned version.

## Dependency updates

Dependabot checks the `jadx`, `mcp-kotlin-sdk` and `kotlinx` dependency groups weekly and GitHub Actions monthly. When updating the MCP Kotlin SDK, match the Ktor BOM to the SDK's Ktor version.

Related projects include the [JADX AI MCP GUI plugin](https://github.com/zinja-coder/jadx-ai-mcp), its [Python adapter](https://github.com/zinja-coder/jadx-mcp-server) and [Mobile Hacking Lab's JADX plugin](https://github.com/mobilehackinglab/jadx-mcp-plugin). We track these projects manually. Open an issue to suggest a feature.
