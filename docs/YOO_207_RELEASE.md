# Wx-enh 2.0.7

版本：**2.0.7 / Code 25**。基于 2.0.6 / Code 24，保留 `dev.yoo.wxenh`、原有功能 ID、偏好文件/键与默认值、签名证书和 2.0.6 已有行为；不迁移、不清空用户设置。

## 本版更新

- 主页按用户指定顺序分为四组：
  - **聊天**：防撤回、输入框提示、滑动手势、拦截正在输入上报。
  - **朋友圈**：朋友圈防撤回、去除朋友圈广告。
  - **工具与扩展**：QQ 点歌、定时任务、本地插件。
  - **增强**：保存表情、快捷终止、模拟相机扫码、移除通话媒体限制、资料页显示 ID。
- 拦截正在输入上报、保存表情、移除通话媒体限制、资料页显示 ID 与原有快捷终止一致：主页整行直接开关，不进入设置页，也不显示“单击”。其它有详情的功能仍保留原详情入口与主页开关。
- 输入框提示在主开关开启、输入框为空时优先显示用户模板；输入框有内容时让微信原生提示/状态更新照常运行。功能关闭时只在当前提示仍是模块写入值的情况下恢复已记录的原生 hint，不覆盖微信后续更新的 hint。
- 依据固定微信 8.0.78/3180 和 8.0.80/3220 APK 中的 `ChatFooter.setHint(CharSequence):void` 静态定义，在该 ChatFooter 实例方法 before/after 定点拦截，不对全局 `TextView.setHint` 或其它页面安装 Hook；输入接口另加实例级 `TextWatcher`，输入框清空后重新协调 hint，功能销毁时移除 watcher。此策略覆盖挂载后的微信语音转文字/草稿更新提示路径；未知输入文本状态失败关闭，不抢写。
- 用户提供的复现截图已随文档保存：`docs/WXENH_207_INPUT_HINT.jpg`（原始 SHA-256 `2281f89d15ce463d2ded374ba159e94b996a70f63c7a27cafb3983a168bf2e62`）。目标微信 DEX 静态证据见 `docs/WECHAT_CHATFOOTER_HINT_EVIDENCE.md`。

## 构建与验证

- APK：`dist/Wx-enh-2.0.7.apk`，包名 `dev.yoo.wxenh` / versionCode 25 / versionName 2.0.7；仅 `arm64-v8a`；libxposed API 102。
- 本地离线 Gradle Release/R8 构建成功，启用 R8 与资源压缩；使用本地 ARM64 AAPT2 覆盖缓存中不可在 aarch64 主机运行的 x86_64 AAPT2。签名配置从本机受限文件加载，不输出或归档凭据。
- APK：**4,379,110 字节**；SHA-256：`e55ce4dc018e166ca192f2c061709a6e1083b4d117a6987d5c2f9fad5229b8b0`。ZIP CRC、Manifest、单 classes.dex、ARM64、libxposed API102、V2 签名通过。签名证书 SHA-256 `88ea4817e18f2af6d7a2eec70b1614c1939b627dd3cc1a8b2013242dc71bad81`，与被替换的旧 2.0.7 下载 APK 相同。
- 下载目录的同名 `Wx-enh-2.0.7.apk` 已在新包校验后替换，回读哈希一致。发布资源：`dist/Wx-enh-2.0.7-source.zip`、`dist/Wx-enh-2.0.7-validation.txt`、`.json` 和 `dist/Wx-enh-2.0.7-SHA256SUMS.txt`；完整包清单列出 APK、源码 ZIP 和验证记录 SHA-256。
- 离线回归通过：主页索引 17/17、UI 路由策略 32/32、输入 hint ownership / host setter / 七变量合同 40/40、产品合同 13/13、定时任务 27/27、QQ 点歌 client/matcher 22/22、QQ runtime fixtures 11/11；产品源码、新增功能及 ChatFooter 窄范围 Hook 静态门通过，`git diff --check` 通过。

## 验收边界

未在真实微信进程安装验证前，不宣称截图所示行为已实机修复。目标版本为微信 8.0.78/3180 和 8.0.80/3220；应分别检查空输入 idle、开始输入、清空文本、发送后清空、关闭功能、语音转文字/输入模式切换及 ChatFooter 重建。离线策略测试与 DEX 静态证据不能代替设备 Hook/渲染验收。

本次不推送 GitHub、不创建 tag/Release、不触发 Actions。
