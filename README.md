# Wx-enh

微信功能增强模块。当前源码版本：**3.0.5（Code 34）**。

[下载最新版](https://github.com/YooShare/Wx-enh/releases/latest) · [全部版本](https://github.com/YooShare/Wx-enh/releases) · [更新日志](CHANGELOG.md)

## 兼容范围

| 微信版本 | versionCode |
| --- | ---: |
| 8.0.78 | 3180 |
| 8.0.80 | 3220 |

仅支持表中精确版本配对、ARM64 微信进程及 libxposed API 102；其它版本不加载。

## 功能概览

包含聊天与朋友圈功能、定时任务、本地脚本插件及增强工具。3.0.5 本地 Code37 修复 Rust BeanShell `String.getBytes()` 返回未类型化数组、导致 AI 助手写 HTTP 请求体时 `OutputStream.write(byte[])` 反射异常的问题；用户提供的 LSPosed 栈帧与无网络原插件回放吻合，host 夹具直发/引用路径均通过，Android Release 已按现有签名重建。用户已报告普通及引用 `/ai` 真机均成功返回卡片；该结果只对应其所测设备环境，不外推至未测微信版本。未上传 GitHub。3.0.4 统一任务/本地插件界面，缩小插件管理控件，并将“单击/路径”提示移到对应标题后。3.0.3 重排定时任务列表，统一新增/编辑表单与输入框默认高度，并让发送对象和收藏搜索复用首页样式。3.0.2 统一朋友圈与 QQ 点歌设置输入框、修复 AppID 默认提示回显，并让点歌聊天选择页复用首页搜索样式。3.0.1 修复全局次级说明色映射；统一朋友圈防撤回页功能行样式与两个提示输入框背景/高度。3.0.0 统一首页 14 项功能开关，新增兼容既有子开关的手势和朋友圈防撤回主页总开关，并调整相关页面和输入框提示样式。2.0.8 恢复固定上游 QQ 音乐请求流程；Android 16 Vulkan/HWUI 崩溃暂无模块因果证据。具体变更与验证范围见[发行记录](docs/RELEASES.md)。

## 安装提示

包名为 `dev.yoo.wxenh`。2.0.0 起的安装身份与旧版 `dev.yoo.wx8078` 不同，不能覆盖安装；请先备份并停用旧模块，再安装并启用本模块。2.0.0 之后的版本沿用同一包名与签名，可覆盖升级。

## 构建与验证

项目使用 Gradle、ARM64 native 依赖及 libxposed API 102。Release 签名材料从本地受限配置读取，不纳入源码。3.0.0 UI/总开关更新见 `docs/YOO_300_RELEASE.md`；2.0.8 QQ 点歌恢复和崩溃证据边界见 `docs/YOO_208_RELEASE.md`；2.0.7 输入框提示与主页改造记录见 `docs/YOO_207_RELEASE.md`；历史版本记录见 `docs/RELEASES.md`；目标版本静态证据见 `docs/WECHAT_8078_EVIDENCE.md` 和 `docs/WECHAT_8080_EVIDENCE.md`。

离线测试和静态检查不等同于在真实微信设备上的验收。各版本的实际验证范围与限制见[发行记录](docs/RELEASES.md)及对应技术记录。

## 文档

- [历史更新日志](CHANGELOG.md)
- [2.0.0–3.0.5 发行记录](docs/RELEASES.md)
- [3.0.5 本地修复说明（Code 37，待构建/实机验收）](docs/YOO_305_LOCAL_REBUILD.md)
- [3.0.5 / Code 34 历史远端 Release 记录](docs/YOO_305_RELEASE.md)
- [3.0.4 本地插件与提示标签样式统一](docs/YOO_304_RELEASE.md)
- [3.0.3 定时任务页面与选择器样式统一](docs/YOO_303_RELEASE.md)
- [3.0.2 朋友圈、QQ 点歌与搜索样式统一](docs/YOO_302_RELEASE.md)
- [3.0.1 主题灰与朋友圈输入框统一](docs/YOO_301_RELEASE.md)
- [3.0.0 首页/UI 统一](docs/YOO_300_RELEASE.md)
- [2.0.8 QQ 点歌恢复与崩溃证据边界](docs/YOO_208_RELEASE.md)
- [2.0.7 输入框提示修复与主页改造](docs/YOO_207_RELEASE.md)
- [2.0.6 功能与构建记录](docs/YOO_206_RELEASE.md)
- [新增功能与静态证据](docs/YOO_ADDED_FEATURES.md)
- [公开脚本接口](docs/SCRIPT_PLUGIN_API.md)
- [微信 API](docs/WECHAT_APIS.md)
- [开发规则](AGENTS.md)
