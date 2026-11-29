# Wx-enh

当前版本：**1.2.0-wx8078-api102（Code 4）**，基于 Hchat 复用并增量定制，面向微信 **8.0.78（3180）ARM64** 与 **libxposed API102**。

- 保留聊天防撤回、朋友圈/评论防撤回和用户接口 QQ 点歌，沿用 1.0.1 的撤回提示修复。
- 保留完整聊天定时任务、快捷终止、本地插件；排除朋友圈定时任务、插件 Agent 与在线市场。
- 新增滑动手势、去除朋友圈广告、输入框提示、模拟相机扫码；按目标 APK 核对实际接口，保留各功能默认关闭和原配置。
- 真正使用 AndroidLiquidGlass / Backdrop 2.0.1；界面改为浅灰白／石墨纯色背景、薄荷强调色和轻玻璃表面，移除上版彩色光团；首页共十项功能，继续移除模块版本、点歌用法与致谢区块。
- 入口、产品装配、功能目录和导航拆入 `dev.wxenh`；保留脚本／配置／JNI 必需的旧名称兼容层。无关旧界面的导航根移除后由 R8 裁剪；核心脚本与音频库保留。
- 配置入口：微信 → 我 → 设置 → **Wx-enh**；快捷终止位于主页右上角“＋”菜单（由其功能开关控制）。
- 包名仍为 `h.Hchat.wx8078`，沿用原证书、`Hchat8078/` 配置和本地插件目录，可覆盖更新。
- 聊天定时、插件执行与发送均由用户启用和配置；开发验证不操作用户真实任务或脚本。

本轮交付与验证：[Wx-enh 1.2.0](docs/WXENH_120_RELEASE.md) · [1.1.0 历史](docs/WXENH_RELEASE.md) · [聊天定时](docs/WXENH_SCHEDULED_TASKS.md) · [本地插件](docs/WXENH_LOCAL_PLUGINS.md) · [液态玻璃](docs/WXENH_LIQUID_GLASS.md)。

## 1.0.x 历史定制记录

本地定制版本基于 Hchat-alt-entry 提交 `596d8fe`，严格限定微信 `com.tencent.mm` / `8.0.78` / `versionCode 3180` / ARM64 主进程，使用真实 `libxposed API 102`，应用包名为 `h.Hchat.wx8078`。

- 保留：聊天消息防撤回（含自己的撤回与提示模板设置）、朋友圈/评论防撤回、QQ 点歌。
- 点歌保留卡片/语音、拦截自己的指令、自定义触发词与 AppID、头像/昵称替换，以及好友/群聊多选开关。
- 音乐请求按用户提供的 `music.java` / `http.java` 移植；实际卡片与语音发送复用 Hchat 公共 API。
- 唯一配置入口：微信 → 我 → 设置 → **Hchat 8.0.78 专版**。其它原版功能与脚本/Agent 入口不注册。
- 配置隔离存储在微信数据目录下的 `Hchat8078/`，不沿用原模块的 `Hchat/` 配置。

构建与验证说明见 [专版交付说明](docs/WX8078_BUILD.md)，静态逆向证据见 [8.0.78 证据](docs/WECHAT_8078_EVIDENCE.md)，现代接口说明见 [API102 迁移](docs/LIBXPOSED_API102.md)。下文保留上游参考说明；它描述的其它功能不属于本专版的启用范围。

## 1.0.1 更新

修复“显示撤回提示”开启后仅保留原消息的问题：按 8.0.78 原生服务与存储插入系统消息，正确设置 talker/content/status/flag 和原消息排序时间；移除旧 `x` 定位与时间 Hook 的前置依赖；插入失败保留重试资格，不影响原消息保护。版本 Code 提升为 `2`，包名、签名、配置目录保持一致。详细证据见 [撤回提示修复](docs/WECHAT_8078_NOTICE_FIX.md)。

## 上游项目说明

Hchat 是面向已解锁 Android 设备、LSPosed 和微信的功能扩展模块。本仓库是只保留 `alt-entry` 频道的公开源码快照，适合社区继续修复功能、开发新功能和维护脚本插件运行时。

## 给新贡献者

不熟悉 Android、Hook 或 GitHub 也可以从这份教程开始：

**[AI Coding 完整教程：Termux + Codex + DexClub MCP + Hchat](docs/AI_CODING_TUTORIAL.md)**

贡献流程、PR 规范和安全要求已合并到 **[AI Coding 完整教程](docs/AI_CODING_TUTORIAL.md)**。

## 目录速览

```text
app/src/main/java/h/Hchat/
├── hooks/api/       可复用的微信 API
├── hooks/items/     各个独立功能
├── hooks/core/      功能注册、Hook 注册和调度
├── dexkit/          DexKit 定位与缓存
├── event/           模块内部事件
├── ui/              设置页面和 Miuix UI
└── utils/           反射、日志和通用工具

app/src/main/java/bsh/       BeanShell 脚本引擎
app/src/main/jniLibs/        ARM 32/64 位 native 库
app/libs/                    项目需要的本地 AAR
docs/                        功能、API、Agent 和开发文档
skills/                      Codex skill 源码
.github/workflows/           GitHub Actions 构建流程
server/plugin-market/        在线插件市场后端
```

## 快速开始

```sh
git clone --branch alt-entry --single-branch \
  https://github.com/ljh520134/Hchat-alt-entry.git
cd Hchat-alt-entry
git status --short --branch
```

开始改代码前先阅读：

1. `AGENTS.md`
2. `docs/AI_CODING_TUTORIAL.md`
3. `docs/FEATURE_FRAMEWORK.md`
4. `docs/WECHAT_APIS.md` 或 `docs/SCRIPT_PLUGIN_API.md`

## 构建

仓库当前使用 Gradle Wrapper 9.5.1、Android Gradle Plugin 9.1.0、JDK 17 编译源码，GitHub Actions 使用 JDK 21；当前 `compileSdk` 和 `targetSdk` 是 37，`minSdk` 是 27。

正式 Release 默认开启 R8 和资源压缩。新贡献者没有项目签名证书时，应先做编译检查或使用自己的测试签名；更换证书生成的 APK 不能保证覆盖安装维护者发布的版本。

构建命令、无 R8 测试、签名和 GitHub Actions 说明全部写在 [AI Coding 完整教程](docs/AI_CODING_TUTORIAL.md) 中。

## 脚本插件

脚本插件运行在微信的 `Hchat/脚本插件/` 目录中。完整公开接口见：

- `docs/SCRIPT_PLUGIN_API.md`
- `app/src/main/assets/script_plugin_agent_guide.md`

脚本插件默认不要自动启用；需要 Hook 微信混淆类时，必须先获得当前版本的逆向证据。

## 许可证和第三方代码

当前公开快照没有根目录 `LICENSE` 文件。准备再分发源码、发布二次修改版或合并大规模第三方代码前，请先确认项目作者和各第三方依赖的授权要求。仓库中的部分代码和资源保留各自的版权声明，不能因为仓库公开就默认获得任意再分发权。

## 安全提醒

本项目会加载 Xposed Hook、脚本和部分 native 代码。只安装可信 APK、脚本和 `.so`；不要把微信聊天数据库、账号凭据、服务器密码、签名证书或 API key 发给 AI、贴到 Issue 或提交到 Git。
