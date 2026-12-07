# Hchat 社区开发规则

## Wx-enh 项目长期约定（优先于下方上游分支规则）

- 正式项目仓库为 `https://github.com/YooShare/Wx-enh`，唯一正式本地目录为 `/root/workspace/Hchat-alt-entry`；源码与共用 Git 数据统一留在该目录，不再按测试版本复制完整工作树和编译缓存。后续完成的源码更新须同步到该仓库，不改变现有可见性；不要再把更新仅作为压缩包存入其它文件仓库。
- 普通维护同步源码提交及相关文档/CHANGELOG；正式发版时，版本标签必须指向对应源码提交，Release 写清实际新增、修复、保留项和验证边界，并上传 APK、源码 ZIP、验证记录与 SHA-256。上传后回读核验，不以本地提交代替远端同步成功。
- 后续更新日志和 GitHub Release 更新内容统一使用简洁中文条目：`- [修复] …`、`- [优化] …`、`- [新增] …`，每条描述一个具体变化；必要的验证边界用简短说明条目保留。详细技术依据、测试过程和完整校验值放独立文档及验证/校验附件，不在更新条目中展开长篇技术章节。
- 未经明确要求不改仓库可见性、不强推或重写既有标签，不推送未审查的无关工作树，不触发构建/Actions。GitHub 登录不可用时请用户通过官方网页授权，认证信息不得进入消息或仓库，也不得声称已同步。
- 本地清理先核对无运行构建和每个绝对目标路径；优先删除可重建 target/build/转换缓存和已校验的重复产物，保留源码/Git/未提交成果、签名、本机配置、离线依赖与必要验证基线。禁止用 `git clean -fdx` 或 `git reset --hard` 作为清理手段。
- 避免每个版本复制整套 Rust/Android 编译缓存；复用固定构建目录，按版本保留小体积报告，正式大文件以校验后的 GitHub Releases 为准。

这份文件会被 Codex 自动读取。开始任何任务前，先读本文件，再按需要读取：

- `docs/AI_CODING_TUTORIAL.md`：Termux、Codex、DexClub MCP、构建、提 PR 的完整教程
- `docs/FEATURE_FRAMEWORK.md`：模块功能架构、生命周期和构建约定
- `docs/WECHAT_APIS.md`：模块公共微信 API
- `docs/SCRIPT_PLUGIN_API.md`：脚本插件完整接口
- `app/src/main/assets/script_plugin_agent_guide.md`：脚本插件 Agent 的运行时能力清单
- `skills/hchat-project/SKILL.md`：长期协作规则

## 开发底线

- 当前公开仓库的上游地址是 `https://github.com/ljh520134/Hchat-alt-entry`，默认基准分支是 `alt-entry`。
- 先读取 `git status` 和相关源码，再修改；不要覆盖别人未提交的工作。
- 不确定微信内部类、方法、字段、数据库或 Intent 时必须先用 DexClub 逆向确认，不能凭记忆猜混淆名称。
- 需要多版本兼容时，尽量横向检查 8.0.49、8.0.58、8.0.66、8.0.68、8.0.72、8.0.74、8.0.76、8.0.77、8.0.78；没有对应 APK 时要明确说明没有验证。
- 修改 DexKit 定位时必须考虑缓存、微信版本、热更新和 ClassLoader；不要每次启动无条件重跑定位。
- 新增反射代码走 `h.Hchat.utils.KavaReflector`；模块错误日志走 `HLog.e(...)`。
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
