# Hchat 社区开发规则

## Wx-enh 项目长期约定（优先于下方上游分支规则）

- 正式项目仓库为 `https://github.com/YooShare/Wx-enh`；当前 Windows DSH 会话中的实际本地项目目录为 `E:\deepseek\Wx-enh\Hchat-alt-entry`（以 DSH 当前工作区为准，不要假定其它机器或旧环境的路径）。源码与共用 Git 数据统一留在该目录，不再按测试版本复制完整工作树和编译缓存。后续完成的源码更新须同步到该仓库，不改变现有可见性；不要再把更新仅作为压缩包存入其它文件仓库。
- 普通维护同步源码提交及相关文档/CHANGELOG；正式发版时，版本标签必须指向对应源码提交，Release 写清实际新增、修复、保留项和验证边界，并上传 APK、源码 ZIP、验证记录与 SHA-256。上传后回读核验，不以本地提交代替远端同步成功。
- 后续更新日志和 GitHub Release 更新内容统一使用简洁中文条目：`- [修复] …`、`- [优化] …`、`- [新增] …`，每条描述一个具体变化；必要的验证边界用简短说明条目保留。详细技术依据、测试过程和完整校验值放独立文档及验证/校验附件，不在更新条目中展开长篇技术章节。
- 未经明确要求不改仓库可见性、不强推或重写既有标签，不推送未审查的无关工作树，不触发构建/Actions。GitHub 登录不可用时请用户通过官方网页授权，认证信息不得进入消息或仓库，也不得声称已同步。
- 本地清理先核对无运行构建和每个绝对目标路径；优先删除可重建 target/build/转换缓存和已校验的重复产物，保留源码/Git/未提交成果、签名、本机配置、离线依赖与必要验证基线。禁止用 `git clean -fdx` 或 `git reset --hard` 作为清理手段。
- 避免每个版本复制整套 Rust/Android 编译缓存；复用固定构建目录，按版本保留小体积报告，正式大文件以校验后的 GitHub Releases 为准。

本文件是当前 Windows DSH 工作区的维护规则。开始任何任务前先读本文件，再按需要读取：

- `docs/AI_CODING_TUTORIAL.md`：Windows DSH 使用口径、历史教程边界、DexSQL MCP、构建和提 PR
- `docs/DSH_DEVELOPMENT.md`：当前 Windows DSH 维护流程与 DexSQL 工具入口
- `docs/FEATURE_FRAMEWORK.md`：模块功能架构、生命周期和构建约定
- `docs/WECHAT_APIS.md`：模块公共微信 API
- `docs/SCRIPT_PLUGIN_API.md`：脚本插件完整接口
- `docs/YOO_401_RELEASE.md`：当前产品源码精简与公开脚本接口保留边界（Agent 专用指南已移除）
- `skills/hchat-project/SKILL.md`：长期协作规则

## 开发底线

- 当前正式维护目标为 `https://github.com/YooShare/Wx-enh` 的 `main` 分支；上游 Hchat-alt-entry/`alt-entry` 仅为历史项目来源，不是当前 Wx-enh 的提交或发布目标。
- 先读取 `git status` 和相关源码，再修改；不要覆盖别人未提交的工作。
- 不确定微信内部类、方法、字段、数据库或 Intent 时，默认先用当前 Windows DSH 会话中的 `mcp__dexsql__*` 工具对目标 APK 做只读证据核验；不能凭记忆猜混淆名称。若 DSH 的 DexSQL 工具不可用，再使用项目离线 DEX 解析器、DexKit 或用户明确提供的其他可信 APK 证据，并记录工具和边界。
- 需要多版本兼容时，优先横向检查当前已有证据的 8.0.78、8.0.80、8.0.81，并按具体功能需要覆盖更早受支持版本；没有对应 APK 时要明确说明没有验证。
- 修改 DexKit 定位时必须考虑缓存、微信版本、热更新和 ClassLoader；不要每次启动无条件重跑定位。
- 新增反射代码走 `dev.yoo.utils.KavaReflector`；模块错误日志走 `dev.yoo.utils.HLog.e(...)`。
- 新增功能、公共 API、脚本 API、设置入口、构建流程或文件路径时，同步更新相关文档。
- 默认不在本地运行 Gradle；只有用户明确要求构建或验证时才构建。低内存机器优先使用 GitHub Actions。
- 本分支只支持 `arm64-v8a` 和 64 位微信进程；不再支持 ARM32 / 32 位微信。新增或替换 native 库只提供 `arm64-v8a`。
- 不要提交 keystore、APK、`local.properties`、构建缓存、服务器密码、API key、Token、聊天数据库或个人媒体。
- 提交信息和 PR 标题、说明使用中文。

## 修改完成前

至少执行并汇报：

```sh
git status --short
git diff --check
git diff --stat
```

能运行测试时再运行对应测试。不要把“编译失败”隐藏成“功能已完成”，也不要把未经设备验证的行为写成已验证。
