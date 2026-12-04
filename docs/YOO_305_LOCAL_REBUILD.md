# Wx-enh 3.0.5 本地有效基线记录

## 已确认可用的 Code37

用户实机确认 Code37 普通 `/ai xxx` 与引用 `/ai xxx` 均可返回卡片。该 APK SHA-256：`e62313387e9525bf8ef6e950922d0eb5e76ae4a89739e2473f7d02474cd0c261`；其 Rust 原生库 SHA-256：`7331c85ea82e6f5526ea7df092c3d24776f7c656dae8c0df6b8791956ede345f`。

Code37 保留直接选择 10/12 参数 AppMsg wrapper、已确认的 `k0` 回退与 locator cache v2，以及 `String.getBytes` JVM 真 byte[] 委派。修复前 AI 插件在写入 JSON 请求体时会将 Object[] 传给 `OutputStream.write(byte[])` 并抛出 IllegalArgumentException；原插件脱敏、无网络回放曾复现该问题，修复后的普通和引用路径均完成本地模拟发送。

## Code38 与 Code39

Code38 从原始 3.0.4 做 getBytes 单行修复后重发，用户反馈不可用。因此 Code39 不使用 Code38 内容，回到已验证 Code37 的完整源码和原生库基线，只去除测试临时加入的消息/回调/发送阶段日志。

手机外部 AI 插件中此前追加的诊断语句也已撤回到排障前备份；配置与凭据不变，用户插件、日志或密钥不进入本仓库/发布附件。原有正常错误日志保留。

当前发布说明与新包验证边界见 [Code39 发行说明](YOO_305_RELEASE.md)。Code37 的成功结果是用户报告，不扩展为 Code39 重建包已实机验收或其它未测微信版本兼容保证。
