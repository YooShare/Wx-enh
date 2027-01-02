# Windows DSH 维护口径

本项目当前维护环境是 **Windows DeepSeek Harness（DSH）**。维护模块时以当前 DSH 会话、当前工作区和 DSH 已挂载的工具为准；不要照搬已归档的手机开发教程或其它 AI 客户端的配置命令。

## 维护前

1. 在 DSH 中确认工作区是 `E:\deepseek\Wx-enh`，模块仓库是 `Hchat-alt-entry`。
2. 先读取 `AGENTS.md`、本文件、`docs/FEATURE_FRAMEWORK.md`、`docs/WECHAT_APIS.md` 和任务相关文档。
3. 先检查 `git status --short --branch`，不要覆盖已有未提交改动。
4. 不确定微信内部类、方法、字段、数据库结构或 Intent 时，优先使用 DSH 中的 `mcp__dexsql__*` 工具做只读证据核验。

## DexSQL 在 DSH 中的连接

当前 Windows DSH profile 使用通用 bundle `@local/dexsql-mcp`（显示名 `DexSQL MCP`），与 Wx-enh 项目解耦；本地 stdio server 注册为 `dexsql`，分析工具可按需指定任意有权限访问的 APK/DEX/JAR/ZIP 绝对路径，工具命名空间为：

```text
mcp__dexsql__open_dataset
mcp__dexsql__get_manifest
mcp__dexsql__list_tables
mcp__dexsql__describe_table
mcp__dexsql__query
mcp__dexsql__decode
mcp__dexsql__list_resource_files
mcp__dexsql__read_resource
mcp__dexsql__query_resources
```

使用顺序：确认 APK 绝对路径和 SHA-256 → `open_dataset` → Manifest/表结构 → 精确 SQL → 最小必要 Smali。不同 APK 不混用 dataset；查询失败不能当作空结果；不要导出整包或整类。DexSQL 只提供静态 APK/DEX/资源/结构证据，不替代真机 ABI、ART、Xposed、R8、网络或运行中微信数据库验证。

如果 DSH 工具列表没有 `mcp__dexsql__*`：检查 DSH Plugins 中的 `DexSQL MCP` 通用 bundle 是否启用，重载/重启 DSH 后再检查。bundle 使用 on-demand 工具加载；若服务器已连接但缺少具体操作，调用 `mcp__dexsql__load_tools` 按需加载相应工具。不要启动旧 DexClub 服务或额外的 HTTP MCP 服务。

## 构建、测试和发布

- 默认不在本地运行 Gradle；只有用户明确授权本地编译/构建时才执行。
- 本地构建、签名、APK、数据库、缓存和用户数据不得写入 Git；正式发布继续按 `AGENTS.md` 和发布文档执行。
- 完成修改后至少运行：

```text
git status --short
git diff --check
git diff --stat
```

## 证据记录

每条逆向结论记录：DSH/DexSQL 工具版本、APK SHA-256、目标微信版本/versionCode、查询或 Smali 范围、横向版本和未验证边界。历史文档中的 DexClub 只表示当时的证据来源，不等于当前 APK 已复核。
