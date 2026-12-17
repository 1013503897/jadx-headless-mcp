# 配置与使用参考

[返回项目首页](../README.zh-CN.md) · [English](reference.md)

| 任务 | 相关文档 |
|---|---|
| 接入客户端 | [Claude Code](#claude-code) · [Claude Code 插件](#claude-code-插件) · [Codex](#codex) · [VS Code](#vs-code) · [其他客户端](#使用-mcpservers-的客户端) |
| 运行服务 | [构建](#构建) · [命令行](#命令行) · [启动选项](#启动选项) · [Streamable HTTP](#streamable-http) |
| 查看文件内容 | [工具列表](../README.zh-CN.md#工具列表) · [查询参数](#查询参数) · [示例 JAR](#示例-jar) |
| 调整性能 | [架构](#架构) · [内存调优](#内存调优) |
| 升级与校验 | [从 v0.8.2 迁移](#从-v082-迁移) · [SHA-256 校验](#发布包校验) · [依赖更新](#依赖更新) |

## MCP 客户端配置

每个客户端只需选择一种方式注册 `jadx-headless`。以下 Windows 示例假设安装目录为 `C:/tools/jadx-headless-mcp/`，或已将单文件 JAR 保存为 `C:/tools/jadx-headless-mcp.jar`。请替换为本机的绝对路径。

### Claude Code

手动配置时，根据安装方式选择一条命令。保留 `-s user` 可在所有项目中使用，省略后只对当前项目生效。

```powershell
# 启动脚本
claude mcp add jadx-headless -s user -- C:/tools/jadx-headless-mcp/bin/jadx-headless-mcp.bat

# 单文件 JAR
claude mcp add jadx-headless -s user -- java -jar C:/tools/jadx-headless-mcp.jar
```

### 使用 `mcpServers` 的客户端

**Claude Desktop、Cursor、Windsurf、Cline、Roo Code、LM Studio 和 Gemini CLI** 使用 `mcpServers`。可以沿用[快速上手](../README.zh-CN.md#快速上手)中的启动脚本配置，也可以直接运行 JAR。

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

不同客户端的配置文件位置有所不同。Claude Desktop 使用 `claude_desktop_config.json`，Cursor 使用 `.cursor/mcp.json`，Windsurf 使用 `~/.codeium/windsurf/mcp_config.json`。

### VS Code

VS Code / GitHub Copilot 从 `.vscode/mcp.json` 的 `servers` 字段读取配置。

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

Codex 使用 `~/.codex/config.toml` 中的 TOML 配置。

```toml
[mcp_servers.jadx-headless]
command = "java"
args = ["-jar", "C:/tools/jadx-headless-mcp.jar"]
```

### 预加载文件

如果要在启动时加载 APK，在 `args` 数组末尾追加 `"--apk", "C:/work/demo.apk"`。使用 `java` 时，请把 `"-jar"` 和 JAR 路径保留在最前面。会话中切换文件只需调用 `load_apk`。

## Claude Code 插件

如果要使用 [`.mcp.json`](../.mcp.json) 指定的发布版，请先将 JDK 17 或更高版本加入 `PATH`，然后在 Claude Code 中运行以下命令。

```text
/plugin marketplace add 1013503897/jadx-headless-mcp
/plugin install jadx-headless@jadx-headless-mcp
```

首次启动时，插件会下载 JAR，校验 SHA-256 并缓存到本地。插件还提供 `/jadx-headless:open-apk` 技能。本地开发和发布流程见 [PLUGIN.md](../PLUGIN.md)。

## 构建

在仓库根目录运行 `./gradlew installDist`，启动脚本会生成在 `build/install/jadx-headless-mcp/bin/` 下。移动安装目录时，请保留 `bin/` 和 `lib/` 的相对位置。如果想生成包含全部依赖的单个 JAR，可在仓库根目录运行测试并打包。

```bash
./gradlew test shadowJar
```

Windows 下使用 `.\gradlew.bat test shadowJar`。生成的文件位于 `build/libs/jadx-headless-mcp-<version>-all.jar`。如果需要包含启动脚本和依赖库的 ZIP 包，可使用 `distZip` 任务。

也可以直接从 [GitHub Releases](https://github.com/1013503897/jadx-headless-mcp/releases) 下载 JAR 或 ZIP 包。各版本的工具列表有所不同，请参阅对应版本的 README。

## 命令行

默认使用 stdio，通常由 MCP 客户端启动服务。也可以在终端直接运行启动脚本，查看帮助或预加载文件。

```bash
./build/install/jadx-headless-mcp/bin/jadx-headless-mcp --help
./build/install/jadx-headless-mcp/bin/jadx-headless-mcp --apk /work/demo.apk --max-source-bytes 200000
```

第二条命令会等待客户端通过标准输入发送 MCP 请求。服务将协议消息写入标准输出（stdout），将日志写入标准错误（stderr）。

### 启动选项

| 参数 | 默认值 | 说明 |
|---|---|---|
| `--apk <path>` | 不加载文件 | 启动时加载指定的 APK、DEX 或 JAR |
| `--max-source-bytes <n>` | `60000` | 限制单次返回的源码字节数。可在请求中用 `max_bytes` 覆盖。 |
| `--threads <n>` | `min(CPU, 4)` | 设置 JADX 预处理线程数，`0` 表示使用全部 CPU 核心。 |
| `--include-packages <list>` | 全部 | 只保留包名或类名以指定前缀开头的类，如 `com.example,org.demo`。 |
| `--exclude-packages <list>` | 无 | 排除指定前缀，如 `androidx,kotlin`。同时命中两项规则时，排除优先。 |
| `--code-cache-size <n>` | `64` | 限制内存中缓存的顶层类数量，优先淘汰最久未使用的类。`0` 表示不限。 |
| `--resources <full\|lite\|none>` | `full` | `full` 提供所有资源。`lite` 提供清单、字符串资源 XML 和 `resources.arsc`。`none` 只提供清单，无法调用 `get_strings` 读取字符串。 |
| `--max-scan <n>` | `0` | 限制搜索源码时扫描的类数。默认指定包名前缀时最多扫描 20,000 个类，未指定时最多扫描 5,000 个。 |
| `--decompile-timeout-ms <n>` | `90000` | 限制单个类的反编译时间，单位为毫秒。搜索源码时每个类最多用 20 秒。 |

两个包过滤参数都支持重复传入，也可以用逗号分隔多个前缀。要单独调整某个文件的加载方式，可在调用 `load_apk` 时指定 `threads`、`include_packages`、`exclude_packages`、`code_cache_size` 或 `resources`。

## Streamable HTTP

如果要单独运行服务，可在存放 APK 的机器上启动 Streamable HTTP 服务。

```bash
./build/install/jadx-headless-mcp/bin/jadx-headless-mcp --transport http
```

默认地址为 `http://127.0.0.1:8080/mcp`。以同一台机器上的 Claude Code 为例，在另一个终端中执行以下命令即可连接。

```bash
claude mcp add --transport http jadx-headless http://127.0.0.1:8080/mcp
```

> **服务没有内置身份验证。** 远程访问建议保留默认的本机回环地址，通过 SSH 隧道连接，也可以使用带身份验证的反向代理或 VPN。绑定 `0.0.0.0` 会监听所有 IPv4 网络接口，请勿将服务直接暴露在不可信网络中。

| 参数 | 默认值 | 说明 |
|---|---|---|
| `--transport <stdio\|http>` | `stdio` | 选择 MCP 传输方式 |
| `--host <addr>` | `127.0.0.1` | 设置 HTTP 监听地址 |
| `--port <n>` | `8080` | 设置监听端口 |
| `--path <p>` | `/mcp` | 设置接收 POST、GET 和 DELETE 请求的路径 |
| `--allowed-host <h>` | 仅本机回环地址 | 额外允许指定的 `Host` 值，例如 `--allowed-host a.example.com`。可重复传入。 |
| `--no-dns-rebinding-protection` | 未启用 | 停用 `Host` 和 `Origin` 校验。建议保持防护开启，除非可信代理已执行等效校验。 |

- **文件路径以服务端为准。** `load_apk` 只发送路径字符串。请先将文件放到服务所在的机器上。
- **同一进程的所有会话共享一个文件。** 切换文件会影响所有已连接的客户端。
- **空闲会话默认在 30 分钟后过期。** 本项目使用 MCP Kotlin SDK 0.16.0。如果会话过期后收到 HTTP 404，请重新初始化会话，再调用 `status` 确认当前文件。

## 查询参数

`load_apk` 会先校验新文件的路径。如果文件不存在或不可读，原文件仍可使用。路径校验通过后，服务会先释放原文件，再解析新文件。若解析失败，可以用 `status` 查看会话状态。

| 任务 | 参数与行为 |
|---|---|
| 读取应用清单 | `get_app_info` 和 `get_android_manifest` 需要文件中包含 `AndroidManifest.xml`。读取清单时可用 `section="permissions"` 或 `section="activities"` 选取指定片段。 |
| 限定类的范围 | `list_classes` 支持 `prefix` 和 `app_only=true` 两种互斥的筛选方式。前者指定包名前缀，后者限定在清单声明的包及其子包内。 |
| 搜索名称或源码 | `search_classes_by_keyword` 的 `search_in` 支持 `class`、`method`、`field` 和 `code`，多个值用逗号分隔。搜索源码时，可用 `package` 缩小范围，用 `max_scan` 限制扫描的类数。 |
| 按名称查找方法 | `search_method_by_name` 优先精确匹配，找不到时再按子串匹配。 |
| 分页读取成员 | `list_members` 的 `kind` 可选 `method`、`field` 或 `inner`。`filter` 按子串筛选名称，忽略大小写。`names_only=true` 只返回名称，`offset` 和 `limit` 控制分页。 |
| 读取反编译结果 | `get_class_source` 和 `get_method_body` 默认支持回退到 smali，设置 `smali_fallback=false` 可关闭回退。`get_method_body` 默认返回的 JSON 包含 `mode`、`fell_back`、`markers` 和 `body`。 |
| 定位引用 | 调用 `get_xrefs` 时，只有查询字段或方法才需要传入 `member_name`。设置 `resolve_line=true` 可请求行号，这可能触发引用方的反编译。 |

### 示例 JAR

要复现[首页的调用示例](../README.zh-CN.md#调用示例)，请使用 JDK 17 或更高版本，在仓库根目录运行以下命令。

```shell
javac --release 8 -d build/example-classes src/test/resources/fixtures/nested-src/demo/Outer.java
jar --create --file build/example.jar -C build/example-classes .
```

调用 `load_apk` 并传入 `build/example.jar` 的绝对路径。加载完成后，向 `tools/call` 传入以下参数即可列出 `demo.Outer` 中的两个同名方法。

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

## 架构

```text
MCP 客户端
  → stdio 或 Streamable HTTP (Ktor CIO)
  → MCP Kotlin SDK
  → SessionHolder → JadxSession → JadxDecompiler (jadx-core)
```

`SessionHolder` 按顺序处理文件的加载和卸载。列出类名和查看类摘要只需读取元数据。获取源码或 smali、搜索代码和解析引用行号时，JADX 可能需要逐个处理相关的类。

如果类的代码很长，建议先用 `get_class_summary` 查看结构，再用 `get_method_body` 读取感兴趣的方法。分页读取类源码或 smali 时，将上次返回的 `next_offset` 作为下次请求的 `offset`，单位为 UTF-8 字节。

JADX 完成反编译后，服务才按 `max_bytes` 截取返回内容。要限制反编译耗时，请用 `--decompile-timeout-ms`。排队时间单独计算，上限取 30 秒与该任务超时时间中的较小值。

## 内存调优

启动脚本默认设置 `-XX:MaxRAMPercentage=60.0`。如需指定堆内存上限，使用启动脚本时可设置 `JAVA_OPTS`，直接运行 JAR 时则在 `-jar` 前加上 `-Xmx` 参数。

```bash
JAVA_OPTS="-Xmx8g" ./build/install/jadx-headless-mcp/bin/jadx-headless-mcp
java -Xmx8g -jar /opt/tools/jadx-headless-mcp.jar
```

## 从 v0.8.2 迁移

v0.9.0 合并了以下 9 个工具入口，旧名称不再可用。请更新脚本和提示词中的调用，重启服务并刷新客户端工具列表。如果使用过双模式预览包，还需移除启动参数 `--tool-profile` 及其值。

| v0.8.2 工具 | v0.9.0 用法 |
|---|---|
| `get_main_activity_class` | 读取 `get_app_info` 的 `main_activity` 字段。它包含 `class`、`raw` 和 `package`，未找到入口时为 `null`。 |
| `get_main_application_classes_names` | 改用 `list_classes(app_only=true)`，省略 `prefix`。默认每页 200 条。 |
| `get_methods_of_class` | `list_members(kind="method", …)` |
| `get_fields_of_class` | `list_members(kind="field", …)` |
| `get_inner_classes` | `list_members(kind="inner", …)`，每项包含 `full_name` 和 `raw_name` |
| `get_method_by_name` | `get_method_body(output="text", …)`，`overload_index` 默认为 0 |
| `get_xrefs_to_class` | `get_xrefs(kind="class", …)`，省略 `member_name` |
| `get_xrefs_to_method` | `get_xrefs(kind="method", …)`，把 `method_name` 改为 `member_name` |
| `get_xrefs_to_field` | `get_xrefs(kind="field", …)`，把 `field_name` 改为 `member_name` |

查询成员和引用时，保留原来的 `class_name`。改用 `get_method_body` 时，保留 `class_name` 和 `method_name`。`list_members` 默认每页返回 100 条，可用 `offset` 和 `limit` 翻页。

## 发布包校验

从 v0.7.1 起，每个[发布版本](https://github.com/1013503897/jadx-headless-mcp/releases)都提供单文件 JAR 及对应的校验文件 `jadx-headless-mcp.sha256`。请把两个文件按原名保存到同一目录，在该目录中执行对应系统的校验命令，校验通过后再按需重命名 JAR。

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

输出 `OK` 或 `True` 表示校验通过。发布时，请确保 [`.mcp.json`](../.mcp.json) 中的摘要与指定版本的 JAR 一致。

## 依赖更新

Dependabot 每周检查 `jadx`、`mcp-kotlin-sdk` 和 `kotlinx` 三组依赖，每月检查 GitHub Actions。升级 MCP Kotlin SDK 时，请将 Ktor BOM 版本与 SDK 使用的 Ktor 版本保持一致。

我们也会关注 [JADX AI MCP 图形界面插件](https://github.com/zinja-coder/jadx-ai-mcp)、配套的 [Python 适配器](https://github.com/zinja-coder/jadx-mcp-server)和 [Mobile Hacking Lab 的 JADX 插件](https://github.com/mobilehackinglab/jadx-mcp-plugin)。如果希望引入其中某项功能，欢迎提交 Issue。
