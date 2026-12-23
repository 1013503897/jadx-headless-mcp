# jadx-headless-mcp

[![主分支构建状态](https://github.com/1013503897/jadx-headless-mcp/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/1013503897/jadx-headless-mcp/actions/workflows/build.yml) · [版本发布](https://github.com/1013503897/jadx-headless-mcp/releases) · [Apache 2.0](LICENSE) · [English](README.md)

**基于 [JADX](https://github.com/skylot/jadx) 的 Android 静态分析 MCP 服务器。**

在 Claude Code、Codex 等支持模型上下文协议（MCP）的客户端中，直接查看应用清单、追踪跨类引用、读取指定方法的实现。服务在单个 JVM 进程中调用 `jadx-core` 解析 APK、DEX 和 JAR 文件，无需运行应用或启动 JADX 图形界面。

[快速上手](#快速上手) · [同类项目对比](#同类项目对比) · [调用示例](#调用示例) · [工具列表](#工具列表) · [配置参考](docs/reference.zh-CN.md) · [版本迁移](docs/reference.zh-CN.md#从-v082-迁移)

## 快速上手

请使用 **JDK 17 或更高版本**。[v0.9.0](https://github.com/1013503897/jadx-headless-mcp/releases/tag/v0.9.0) 提供 19 个工具。从 v0.8.2 升级时，请先按[迁移对照表](docs/reference.zh-CN.md#从-v082-迁移)更新对 9 个已移除工具的调用。

### 1. 安装服务

| 安装方式 | 操作 |
|---|---|
| [ZIP 压缩包](https://github.com/1013503897/jadx-headless-mcp/releases/download/v0.9.0/jadx-headless-mcp-0.9.0.zip) | 解压后保留 `bin/` 和 `lib/` 的相对位置，按第 2 步配置启动脚本。 |
| [单文件 JAR](https://github.com/1013503897/jadx-headless-mcp/releases/download/v0.9.0/jadx-headless-mcp-0.9.0-all.jar) | [校验 SHA-256](docs/reference.zh-CN.md#发布包校验) 后，按 [JAR 示例](docs/reference.zh-CN.md#使用-mcpservers-的客户端)配置客户端。 |
| [Claude Code 插件](docs/reference.zh-CN.md#claude-code-插件) | 插件自动下载并校验 JAR，安装后直接执行第 3 步。 |

如需从源码构建，在仓库根目录运行 `./gradlew installDist`。Windows 下使用 `.\gradlew.bat installDist`。Gradle 会将启动脚本和依赖库写入 `build/install/jadx-headless-mcp/`。

### 2. 连接客户端

如果客户端使用 `mcpServers` 配置，将 `command` 改为启动脚本的绝对路径。Windows 下请选择 `bin/jadx-headless-mcp.bat`。

```json
{
  "mcpServers": {
    "jadx-headless": {
      "command": "/absolute/path/to/jadx-headless-mcp/bin/jadx-headless-mcp"
    }
  }
}
```

其他配置格式见 [Claude Code](docs/reference.zh-CN.md#claude-code)、[Codex](docs/reference.zh-CN.md#codex) 和 [VS Code](docs/reference.zh-CN.md#vs-code)。

### 3. 加载 APK

重新连接客户端并调用 `status`。未加载文件时，服务返回 `{"state":"EMPTY"}`。将下面的路径替换为 APK 的绝对路径，即可在客户端提问。

> 打开 `/work/demo.apk`，列出应用的包名和版本，找到从桌面图标启动的 Activity，并列出该类的方法签名。

客户端依次调用 `load_apk` 和 `get_app_info`，再将 `main_activity.class` 传给 `get_class_summary`。如果 `main_activity` 为 `null`，可通过 `list_classes` 选择其他类。

## 同类项目对比

| 项目 | 运行组件 | MCP 连接方式 | 典型用法 |
|---|---|---|---|
| **jadx-headless-mcp**（本项目） | 单个 JAR，无需图形界面 | stdio 或 [Streamable HTTP](docs/reference.zh-CN.md#streamable-http) | 在同一会话中用 `load_apk` 切换 APK、DEX 和 JAR 文件。 |
| [Samael-Z/jadx-headless-mcp](https://github.com/Samael-Z/jadx-headless-mcp#readme) | 无界面 Java 服务 | Streamable HTTP | 通过索引搜索代码，重启后复用已缓存的源码。 |
| [JADX-AI-MCP](https://github.com/zinja-coder/jadx-ai-mcp#readme) + [jadx-mcp-server](https://github.com/zinja-coder/jadx-mcp-server#readme) | JADX 图形界面插件和 Python 服务 | stdio 或 HTTP | 针对 JADX 编辑器中选中的类或文本提问。 |
| [Mobile Hacking Lab 的 JADX 插件](https://github.com/mobilehackinglab/jadx-mcp-plugin#readme) | JADX 图形界面插件和 Python FastMCP 适配器 | stdio | 在 JADX 打开 APK 后，列出类并查看方法实现。 |

## 调用示例

仓库中的测试类 [`demo.Outer`](src/test/resources/fixtures/nested-src/demo/Outer.java) 定义了两个重载方法。[构建并加载示例 JAR](docs/reference.zh-CN.md#示例-jar) 后，调用 `list_members` 并指定 `kind="method"` 和 `filter="overloaded"`，可以得到两个签名，分别为 `overloaded(int): int` 和 `overloaded(String): String`。

重载序号从 0 开始。要单独读取第二个方法的实现，可向 `tools/call` 传入以下参数。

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

设置 `output="text"` 后，服务直接返回方法源码。

```java
public String overloaded(String str) {
    return str;
}
```

## 工具列表

服务通过 stdio 和 Streamable HTTP 提供相同的 19 个工具。类摘要和成员列表直接读取元数据，可先查看类的结构，再按需反编译。

| 工具 | 用途 |
|---|---|
| `status` | 查看当前文件、加载状态、类数量和资源数量 |
| `load_apk` | 按绝对路径加载 APK、DEX 或 JAR 并建立索引 |
| `unload_apk` | 释放当前文件及其索引 |
| `get_app_info` | 读取包名、版本、SDK 级别、声明的权限和入口 Activity |
| `get_android_manifest` | 读取解码后的应用清单，或用 `section` 指定清单片段 |
| `list_classes` | 按包名分页列出类，或用 `app_only=true` 限定应用包范围 |
| `resolve_class` | 将简写或内部类名解析为完整类名，有歧义时列出候选项 |
| `search_classes_by_keyword` | 搜索类名、方法名、字段名或源码，可按包名限定范围 |
| `search_method_by_name` | 跨类查找指定名称的方法，包括内部类中的方法 |
| `get_class_summary` | 查看方法签名、字段和内部类 |
| `list_members` | 筛选方法、字段或内部类并分页返回 |
| `get_class_source` | 读取 Java 源码，反编译失败时自动回退到 smali |
| `get_method_body` | 读取指定重载的实现，支持结构化 JSON 和纯文本 |
| `get_smali_of_class` | 分页读取类的 smali 反汇编 |
| `get_method_smali` | 读取指定方法所有重载的 smali 代码 |
| `get_xrefs` | 查询类、方法或字段的引用位置，可选返回行号 |
| `get_strings` | 按名称或内容筛选字符串资源 |
| `list_resource_files` | 列出当前资源模式下可见的文件 |
| `get_resource_file` | 读取资源文件，返回解码后的文本或 Base64 数据 |

## 部署方式

默认由客户端启动本地服务进程，通过 stdio 通信。每个进程同时只保留一个文件，再次调用 `load_apk` 可切换文件。

[Streamable HTTP](docs/reference.zh-CN.md#streamable-http) 允许多个客户端连接同一进程。所有会话共享当前文件，文件路径由服务端解析。**HTTP 接口没有内置身份验证。** 建议仅监听本机回环地址，或通过带身份验证的代理或 VPN 限制访问。

[启动选项](docs/reference.zh-CN.md#启动选项) · [内存调优](docs/reference.zh-CN.md#内存调优) · [发布包校验](docs/reference.zh-CN.md#发布包校验) · [迁移指南](docs/reference.zh-CN.md#从-v082-迁移)

## 项目集成

[REA](https://github.com/morluto/rea) 使用 `jadx-headless-mcp` 进行 [Android 应用静态分析](https://github.com/morluto/rea/blob/main/third_party/README.md)。

## 许可证

本项目采用 [Apache 2.0](LICENSE) 许可证，基于 [JADX](https://github.com/skylot/jadx) 和 [MCP Kotlin SDK](https://github.com/modelcontextprotocol/kotlin-sdk) 构建。

---

如果这个工具对你有帮助，欢迎在 [GitHub 项目页](https://github.com/1013503897/jadx-headless-mcp) 点击 **Star** 收藏。
