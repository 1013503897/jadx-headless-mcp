# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

This Kotlin server uses `jadx-core` for Android APK static analysis. It exposes 19 MCP tools. It runs in one JVM with stdio by default or Streamable HTTP on request. Clients can switch files with `load_apk` and `unload_apk`.

Requires JDK 17+. Single Gradle module, no submodules.

MCP name `jadx-headless`. The installed Windows launcher is `build/install/jadx-headless-mcp/bin/jadx-headless-mcp.bat`.

## Build & run

```bash
./gradlew installDist
# launcher: build/install/jadx-headless-mcp/bin/jadx-headless-mcp[.bat]

./gradlew shadowJar
# fat jar: build/libs/jadx-headless-mcp-<version>-all.jar

./gradlew run          # runs main with stdin wired through (standardInput = System.in)
./gradlew compileKotlin # quickest type-check

# After installDist, smoke-test the launcher:
./build/install/jadx-headless-mcp/bin/jadx-headless-mcp --help
```

Run `./gradlew test installDist shadowJar` to test and package both distributions. The tests in `src/test/kotlin` include a Java fixture compiled at test time. Use a full JDK.

## Architecture

```
stdin/stdout (MCP JSON-RPC)   ── OR ──   Ktor CIO HTTP (Streamable HTTP, --transport http)
        │
   Main.kt ── registers 19 tools on a Server, then StdioServerTransport | mcpStreamableHttp
        │
   SessionHolder ── Mutex-serialized load() / unload(); holds 0..1 JadxSession
        │
   JadxSession ── thin wrapper over jadx.api.JadxDecompiler
                   • lazy `classes`, `resources`, FQN→class map, name→methods map
                   • UTF-8 source windows and truncation via TextUtil.kt
                   • lazy code generation for source, smali, code search and line resolution
```

Keep changes scoped to the relevant layer.

- `Main.kt` handles CLI options, transports and tool registration. Define tool schemas and handlers in the relevant `*Tools.kt` file. `ToolSupport.kt` contains shared argument and result helpers. Manifest and string parsing live in `ManifestParsing.kt` and `StringResources.kt`.
- `SessionHolder.kt` — thread-safe single-slot lifecycle (`load`, `unload`, `snapshot`, `current`). Always go through this rather than holding a `JadxSession` reference elsewhere.
- `JadxSession.kt` owns the decompiler and indexes. `jadx/api/JhmcpJadxAccess.kt` provides access to metadata without code generation.

### Class resolution, inner classes & smali fallback (v0.3.0)

- `decompiler.classes` lists top-level classes. `JadxSession.allClasses` uses `classesWithInners` to index nested classes without triggering decompilation. Resolve names through `resolveClass` or `resolveClassDetailed`.
- **`resolveClass(query)`** accepts dotted (`Outer.Inner`), raw (`Outer$Inner`, `…$Companion`), canonical (`$`/`.` unified), and unique fuzzy suffix / simple-name forms. `resolveClassDetailed` returns candidates when ambiguous. All class-taking tools go through `JadxSession.resolveClassArg in ToolSupport.kt` (rich not-found error with candidates).
- **Seamless smali fallback:** `decompileClassSmartFull` / `getMethodBodySmart` detect jadx decompile-failure banners (`detectDecompileFailure`: strong markers like *"Code decompiled incorrectly"*, *"Method not decompiled"*, *"Can't load method instructions"*; soft: *"unreachable blocks"*). On a STRONG marker they return smali with a `// [jadx java-decompile failed → smali]` header (opt out via `smali_fallback=false`). jadx has **no per-method smali API** — `getMethodSmali` slices `.method`…`.end method` blocks out of the class disassembly (`JavaClass.getSmali()` / `ClassNode.getDisassembledCode()`).
- `list_members` groups method, field and inner-class lists. `get_xrefs` handles class, method and field references. `get_method_body(output="text")` returns plain text. Use `list_classes(app_only=true)` for the manifest package and `get_app_info().main_activity` for the launcher.

> **Resource export moved out (v0.5.0):** `export_apk_resources` / `export_arsc_resources` were removed from here and live in the sibling **`dex-forge`** MCP, so this server stays read-only analysis and the whole APK-repack pipeline (dex + resources) sits in one place. See `../dex-forge`.

> **Remote transport (v0.7.0):** `--transport http` serves the MCP **Streamable HTTP** transport (SDK `mcpStreamableHttp` on a Ktor CIO engine) so a client on another machine can drive the server; stdio stays the default. Flags: `--host` (default `127.0.0.1`), `--port` (8080), `--path` (`/mcp`), `--allowed-host <h>` (repeatable), `--no-dns-rebinding-protection`. `main()` builds the `Server` via a `buildServer()` factory shared by both transports over one `SessionHolder`, so the loaded APK persists across HTTP sessions (still one APK per process). **DNS-rebinding protection is ON by default** (only loopback `Host` allowed) — remote clients need `--allowed-host <their-host>` or they get `403`; no auth, so tunnel/reverse-proxy it. `load_apk` paths always resolve on the server host. Keep the Ktor BOM aligned with the version in the SDK’s `kotlin-sdk-server-jvm` module metadata.

On Windows a running MCP client can lock the installed JARs. Stop that client or use an independent build directory before rebuilding the distribution.

### Critical conventions

- **stdout is reserved for MCP JSON-RPC frames.** `Main.kt` reroutes `System.out` to `System.err` early in `main()` because some logging libraries print banners to stdout that would corrupt the protocol. Never `println` from anywhere; use `System.err` or SLF4J (configured to log to stderr via `slf4jSimpleLogger.logFile=System.err` in `applicationDefaultJvmArgs`).
- `TextUtil.kt` implements `byteWindow` and `truncateToBytes`. Source windows use UTF-8 offsets. Truncation runs after class materialization.
- `--decompile-timeout-ms` sets the per-class execution budget (default 90 s). The code search budget is capped at 20 s per class. Metadata-only class summaries avoid decompilation.

- **Tool result shape:** use `okJson(buildJsonObject { … })`, `textResult(text)`, or `errorResult(msg)`. For "no APK loaded" the helper is `noApkLoaded()`. Tool error returns set `isError = true` rather than throwing.
- **One APK per process.** `SessionHolder.load` closes the previous session before opening a new one; concurrency around this is enforced by a `Mutex`. Callers must not retain references to a previous `JadxSession` across a `load_apk` call.

## Versioning & upstream

- `build.gradle.kts` pins `jadxVersion`, `mcpKotlinSdkVersion`, `slf4jVersion` as `val`s at the top — bump there.
- Dependabot (`.github/dependabot.yml`) groups updates as `jadx`, `mcp-kotlin-sdk`, `kotlinx`; CI must pass on the resulting PR.
- Set the server version in `build.gradle.kts`. The `generateBuildInfo` task supplies `BuildInfo.VERSION` to the MCP handshake. See `PLUGIN.md` for release artifact hashes and plugin versioning.
