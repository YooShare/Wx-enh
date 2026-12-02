# Wx-enh

微信功能增强模块。当前源码版本：**2.0.7（Code 25）**。

[下载最新版](https://github.com/YooShare/Wx-enh/releases/latest) · [全部版本](https://github.com/YooShare/Wx-enh/releases) · [更新日志](CHANGELOG.md)

## 兼容范围

| 微信版本 | versionCode |
| --- | ---: |
| 8.0.78 | 3180 |
| 8.0.80 | 3220 |

仅支持表中精确版本配对、ARM64 微信进程及 libxposed API 102；其它版本不加载。

## 功能概览

包含聊天与朋友圈功能、定时任务、本地脚本插件及增强工具。2.0.7 将全部 14 项功能归入聊天、朋友圈、工具与扩展、增强四组，并将拦截正在输入上报、保存表情、移除通话媒体限制和资料页显示 ID 改为主页直接开关；输入框提示会在空输入时优先于微信原生语音占位提示显示。2.0.6 新增功能均默认关闭。具体变更与验证范围见[发行记录](docs/RELEASES.md)。

## 安装提示

包名为 `dev.yoo.wxenh`。2.0.0 起的安装身份与旧版 `dev.yoo.wx8078` 不同，不能覆盖安装；请先备份并停用旧模块，再安装并启用本模块。2.0.0 之后的版本沿用同一包名与签名，可覆盖升级。

## 构建与验证

项目使用 Gradle、ARM64 native 依赖及 libxposed API 102。Release 签名材料从本地受限配置读取，不纳入源码。2.0.7 输入框提示与主页改造记录见 `docs/YOO_207_RELEASE.md`；历史版本构建与验证记录见 `docs/YOO_200_RELEASE.md` 至 `docs/YOO_206_RELEASE.md`；目标版本静态证据见 `docs/WECHAT_8078_EVIDENCE.md` 和 `docs/WECHAT_8080_EVIDENCE.md`。

离线测试和静态检查不等同于在真实微信设备上的验收。各版本的实际验证范围与限制见[发行记录](docs/RELEASES.md)及对应技术记录。

## 文档

- [历史更新日志](CHANGELOG.md)
- [2.0.0–2.0.7 发行记录](docs/RELEASES.md)
- [2.0.7 输入框提示修复与主页改造](docs/YOO_207_RELEASE.md)
- [2.0.6 功能与构建记录](docs/YOO_206_RELEASE.md)
- [新增功能与静态证据](docs/YOO_ADDED_FEATURES.md)
- [公开脚本接口](docs/SCRIPT_PLUGIN_API.md)
- [微信 API](docs/WECHAT_APIS.md)
- [开发规则](AGENTS.md)
