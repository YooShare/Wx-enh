# Wx-enh

面向 **微信 8.0.78（3180）· ARM64 · libxposed API102** 的增强模块。

[下载最新版本](https://github.com/YooShare/Wx-enh/releases/latest) · [全部版本](https://github.com/YooShare/Wx-enh/releases) · [更新日志](CHANGELOG.md) · [构建说明](docs/BUILDING_CURRENT.md)

## 当前版本

**1.4.6** · `1.4.6-yoo-wx8078-api102` · 内部安装序号 **17**

应用 ID：`dev.yoo.wx8078`；应用名称：**Wx-enh**。

本版基于 1.4.5，QQ 音乐客户端采用指定点歌脚本的完整请求参数、字段类型、请求头、执行顺序和地址拼接方式。默认指令仍是 **点歌**；设置、卡片/语音发送、脚本回调、群列表、Adapter、原生顶栏和协议移除均保持。朋友圈生产实现继续沿用已确认正常的 1.4.1 基线。

完整变更见 [1.4.6 更新说明](release-notes/1.4.6.md)。离线请求一致性不等于已经验证真实 QQ 服务或双端共存效果。

## 功能

| 分类 | 功能 |
| --- | --- |
| 聊天与消息 | 消息防撤回、QQ 点歌、聊天定时任务、滑动手势、输入框提示 |
| 朋友圈 | 朋友圈及评论防撤回、去除朋友圈广告 |
| 工具与扩展 | 快捷终止、模拟相机扫码、本地脚本插件 |

当前产品不提供插件 Agent、在线市场、终端或朋友圈定时入口。部分上游历史资料仍保留在源码中，不代表这些入口已启用。

## 安装与使用

1. 从 [Releases](https://github.com/YooShare/Wx-enh/releases) 下载对应 APK。
2. 在支持 libxposed API102 的框架中启用模块，作用域选择微信。
3. 彻底停止并重新打开微信。
4. 打开 **微信 → 我 → 设置 → 右上角 Wx-enh**，按需启用功能。

默认点歌用法为 `点歌 歌名`。插件默认目录位于宿主媒体根目录的 `Yoo/脚本插件`。插件不保证兼容所有历史解释器内部类型、私有 JNI 或第三方服务。

本项目严格针对微信 **8.0.78（3180）** 的 **64 位进程**；不能将本仓库的历史多版本文档视为其它微信版本已经适配的证明。

## 版本发布

| 版本 | 安装序号 | 主要更新 | 下载 |
| --- | ---: | --- | --- |
| 1.4.6 | 17 | 基于 1.4.5 对齐完整 QQ 音乐请求 | [Release](https://github.com/YooShare/Wx-enh/releases/tag/v1.4.6) |
| 1.4.5 | 15 | 异步回调调度、UI 线程归属与群列表批查询 | [Release](https://github.com/YooShare/Wx-enh/releases/tag/v1.4.5) |
| 1.4.4 | 14 | Adapter 继承接口分发；移除首次协议流程 | [Release](https://github.com/YooShare/Wx-enh/releases/tag/v1.4.4) |
| 1.4.3 | 13 | Hchat/WA 旧插件路径、命名空间和 DEX 兼容 | [Release](https://github.com/YooShare/Wx-enh/releases/tag/v1.4.3) |
| 1.4.2 | 12 | 设置页原生顶栏入口与点歌事件幂等 | [Release](https://github.com/YooShare/Wx-enh/releases/tag/v1.4.2) |
| 1.4.1 | 9 | 自有包/类名迁移与现代设置入口适配 | [Release](https://github.com/YooShare/Wx-enh/releases/tag/v1.4.1) |
| 1.4.0 | 8 | 新应用身份、目录迁移及设置界面修正 | [Release](https://github.com/YooShare/Wx-enh/releases/tag/v1.4.0) |

每个 Release 提供 **APK、完整源码 ZIP、验证记录**。文件大小与 SHA-256 见发布页及 [SHA256SUMS.txt](SHA256SUMS.txt)。当前 1.4.6 为安装序号 17 的版本。

## 源码与文档

```text
app/src/main/java/dev/yoo/
├── runtime/       模块入口与宿主初始化
├── product/       产品身份及功能装配
├── feature/       当前产品的功能实现
├── hooks/api/     微信公共能力与脚本 API
├── preferences/   配置存储
├── migration/     旧身份及插件目录迁移
├── dexkit/        定位、缓存与调度
└── ui/            设置页面
third_party/beanshell-rust/  Rust 脚本解释器
scripts/                    离线回归及检查工具
```

- [完整更新日志](CHANGELOG.md)
- [当前构建与验证说明](docs/BUILDING_CURRENT.md)
- [模块入口与 API102](docs/LIBXPOSED_API102.md)
- [微信公共 API](docs/WECHAT_APIS.md)
- [脚本插件接口](docs/SCRIPT_PLUGIN_API.md)
- [旧插件兼容范围](docs/YOO_PLUGIN_COMPATIBILITY.md)
- [当前 QQ 请求实现记录](docs/YOO_146_RELEASE.md)

`v1.4.0`～`v1.4.6` 标签分别对应同版已发布源码快照，提交树已逐文件核对原源码包；这是按发行版整理的源码历史，不冒充原开发过程中的逐次提交。`main` 在最新发行源码上补充项目首页、更新日志和发布校验信息，不改变模块生产代码。

## 验证与反馈

当前版本已完成 **348 项离线 JUnit**（含 5 项原脚本派生请求对照）、运行时/群列表合同、Release/R8、签名及打包核验。具体结果见对应 Release 的验证记录。

离线验证不替代真实 ART、微信界面、账号环境、音乐服务或多模块共存验收。反馈问题请说明模块版本与安装序号、微信版本、操作步骤及经过脱敏的错误日志；不要上传签名密钥、Token、聊天数据库或插件私人配置。

## 来源与第三方

工程基于 Hchat-alt-entry 发展，保留上游来源、源码头部声明及第三方许可文件。有关资料见 [项目规则](AGENTS.md)、[功能框架](docs/FEATURE_FRAMEWORK.md)、`app/src/main/assets/third_party/` 和各依赖目录。

本次项目整理不新增或更改许可证授权，也不移除第三方声明。签名材料、本机配置、构建缓存和用户数据不纳入仓库。仓库内历史工作流当前未启用，后续构建发布需另行配置与确认。
