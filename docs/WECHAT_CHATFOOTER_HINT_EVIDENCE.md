# ChatFooter 输入提示静态证据

本页记录两个本地 SHA 固定目标 APK 的 DEX 静态定义与调用关系；未执行 APK、未运行微信或 Hook。证据用于选择窄范围的 ChatFooter 实例 setter，不代表设备已验收。

| 微信版本 | APK SHA-256 | `getToSendEt()` | `setHint(CharSequence)` | 输入接口 |
| --- | --- | --- | --- | --- |
| 8.0.78 / 3180 | `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba` | `ChatFooter.getToSendEt(): st5.i`，classes3.dex，public concrete | `ChatFooter.setHint(CharSequence): void`，classes3.dex，public concrete | `getText(): Editable`、`getHint(): CharSequence`、`setHint(CharSequence): void`、`addTextChangedListener/removeTextChangedListener(TextWatcher)` |
| 8.0.80 / 3220 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` | `ChatFooter.getToSendEt(): nu5.i`，classes4.dex，public concrete | `ChatFooter.setHint(CharSequence): void`，classes4.dex，public concrete | `getText(): Editable`、`getHint(): CharSequence`、`setHint(CharSequence): void`、`addTextChangedListener/removeTextChangedListener(TextWatcher)` |

## 静态调用者

两个样本均静态发现 `DraftComponent.t0()` 在清理草稿输入时调用 `ChatFooter.setHint(CharSequence)`。语音转文字 `updateInputBarHint` 调用链从 `ChatFooter.getToSendEt()` 获取输入接口并更新 hint：8.0.78 为 `la.K1(...)`，8.0.80 为 `ya.Z1(...)`；相关方法含 `v2t_placeholder_exposure_count_v2` 与 `updateInputBarHint`。

`ChatFooter.setHint` 在两版中都是将字符串转发到本实例当前输入对象的窄入口，因此 2.0.7 只拦截这个具体 footer 类方法，不 Hook 全局 `TextView.setHint`。before 阶段对空输入替换宿主参数，after 阶段在宿主完成转发后按当前文本状态再协调一次；有文本或无法读取文本时不替换。输入接口还公开 `TextWatcher` 注册/移除，模块仅在实际 ChatFooter 输入对象上注册弱引用 watcher，清空文本后再调和提示；功能销毁时移除 watcher。策略仅是静态源码实现，必须再进行设备验证。

这些调用证明微信可在初次挂载后重写输入提示，但不能证明截图文字对应的具体资源串，也不能证明 ART Hook 安装、输入法状态或实际绘制一定成功。需要在两版微信分别验证 idle、输入、清空、发送、语音转文字切换与 ChatFooter 重建。
