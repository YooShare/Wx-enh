# Wx-enh 3.0.1

版本：**3.0.1 / Code 30**，基于 GitHub 正式版 3.0.0 / Code 27。versionCode 采用 30，以高于已废弃本地构建曾用的 Code 28/29，避免安装这些旧构建的设备升级时被 Android 判为降级。包名、libxposed API 102、宿主支持范围、Release 签名证书及既有设置键保持。

## 本版更新

- 明确将 `onSurfaceVariantSummary` 映射到 Wx-enh 原有中性色：浅色 `SettingsPalette.LightAccent`，深色 `SettingsPalette.DarkAccent`。所有依赖该主题 token 的功能说明及其它辅助文字统一使用正确的浅/深色灰，不再依赖 Miuix 默认色值。
- 朋友圈防撤回页的功能行继续复用统一开关行标题/说明组件。
- 普通朋友圈撤回提示和评论撤回提示两个输入框统一使用 `secondaryVariant` 灰色圆角表面、相同 `48dp` 最小高度及统一标题/说明文字样式。高度是最小值，现有多行文本仍可按内容扩展；原有输入、持久化和开关行为不变。

## 验证

- 更新后运行的静态门、主页索引 17/17、UI 策略 32/32 均应通过；最终离线验证结果、APK 哈希和签名请以随包 `dist/Wx-enh-3.0.1-validation.txt`、`.json` 与 `dist/Wx-enh-3.0.1-SHA256SUMS.txt` 为准。
- 不将源码/合同测试替代实机视觉验收；需在微信 8.0.78（3180）及 8.0.80（3220）观察浅/深色说明灰、朋友圈两输入框背景/高度、字体缩放和键盘避让。

## 发布边界

本版由用户要求进行 Release/R8 构建并同步 GitHub。仓库当前为公开状态；本次不会更改可见性、不强推、不改写既有 tag，也不触发 Actions。只有在构建和各资产回读 SHA 均通过后才视为完成发布。
