# Wx-enh 3.0.5

版本：**3.0.5 / Code 34**，基于 3.0.4 / Code 33。保持 `dev.yoo.wxenh`、8.0.78/3180 与 8.0.80/3220 精确宿主范围、用户配置及 WA 风格脚本 API。本地 Release/R8 后按用户要求同步至 `YooShare/Wx-enh`；签名材料、`local.properties` 和构建缓存不入源码归档。

## 本版修复

- 将 XML/AppMsg sender 从 3.0.4 误选的 13 参数 raw 方法改为 Hchat 6.6.8 已运行代码所用的静态 `Pair` 10/12 参数兼容包装器。匹配逻辑按首参 AppMessage、接续 8 个参数类型及尾部 `(long)` 或 `(reference, boolean, String)` 结构选择；不依赖硬编码混淆方法名。
- `sendXml(talker, xml)` 先用微信 AppMessage parser 解析原始 XML，按 Hchat `qa6.c` 构造 `[parsed, appId, sourcedisplayname, talker, "", thumbBytes, Hchat_xml_timestamp, "", msgsource, ...]`。10 参数 wrapper 末参传 `0L`；12 参数 wrapper 构造 `(0L,talker)` 的 MsgIdTalker，传 `false`、空 source override。由 wrapper 自己委托到微信 13 参数实现。
- Hchat reference ZIP/APK 中的 `d8.B0(Method)` 对应 10/12 参数 exact matcher；`DexFinder.resolveSendXmlApi` 在 raw 锚点 query 后，以相同 owner 的首个 wrapper 结构匹配；若锚点查询未命中，再按 APK 中确认的 AppMsgLogic owner `com.tencent.mm.pluginsdk.model.app.k0` 做同签名回退。对应脚本 `ScriptWaBridge.sendXmlMsg(String,String)` 原样保持 `qa6.A(talker,content)` 的桥接语义，定时任务也继续复用同一 `WeChatMessageApi.sendXml`。
- 为 3.0.4 缓存增加独立 XML/AppMsg locator 版本。旧 `sendXmlAppMsgMethod` raw descriptor 不满足新 wrapper 形状时仅清除/重解析 XML sender 与 parser，不清除其它 API cache。

## Hchat 6.6.8 证据

- 输入 APK 为用户提供的 `/root/workspace/hchat_re/Hchat_6.6.8.apk`（version 6.6.8 / 1031；SHA-256 `0d3cc82cfb9aa26b81d3a0e6f243d2d2add3969046d7cf0135b652560912dbd2`）。本机 JADX Java 输出 `hchat_re/jadx_out/sources/defpackage/d8.java:287-295` 的 `B0(Method)` 正是静态 Pair + 参数 10/12 形状过滤。
- `hchat_re/jadx_out/sources/h/Hchat/dexkit/DexFinder.java:5941-5975` 以 `summerbig sendAppMsg attachFilePath` 查询，并在不命中时遍历 `com.tencent.mm.pluginsdk.model.app.k0` 方法选取首个 `d8.B0` 候选。
- `hchat_re/jadx_out/sources/defpackage/qa6.java:357-520` 是共享 XML sender `A(talker,xml)`：包装裸 `<appmsg>`、要求 AppMsg XML、解析对象、构造参数并按 Pair code 返回。`qa6.java:525-598` 构造 10/12 参数；`ScriptWaBridge.java:3545-3551` 将脚本 `sendXmlMsg` 直接转交给 `qa6.A`。
- 此证据说明 Wx-enh 的代码结构与本地 Hchat 6.6.8 相同。Hchat 逆向实现是兼容参照，不替代目标微信 APK 本身的逐版本静态定义或真实设备验收。

## 验证与边界

- `verify_wxenh_source.py`：PASS；`run_wxenh_scheduled_tests.py`：27/27；`run_wx8080_binding_tests.py`：228 assertions；`WeChatMessageApiHchatWrapperTest`：3/3。
- Hchat wrapper 针对 8.0.78 与 8.0.80 目标 APK 的静态验证：每版 31 项。8.0.80 总目标 DEX verifier：168 项。均只证明精确 descriptor 和静态委托边存在。
- 完整 `testDebugUnitTest`：310 项，7 项在 `DefaultNativeRuntimeLoader` 初始化 native 时失败（LinkParse/MessageClaims 测试），19 项 skipped；不能报告为全绿。
- Release/R8：构建成功，`dev.yoo.wxenh` 3.0.5/Code34，使用 ARM64 AAPT2；R8 和资源压缩开启。APK 结构/DEX/API102/微信 scope/ARM64-only 与 V2 签名检查通过；V2 证书与 3.0.4 相同，5 个 native library 与 3.0.4 一致。
- 本地 APK SHA-256：`dbf027099b7dd08621cfe9e1ed0198a1f10b7eb6935c479f1746f77f90f776de`（4,390,558 bytes）。详细验证记录、源码 ZIP、R8 mapping 和 SHA-256 清单随包提供。
- 没有本版真实微信运行、AI助手插件执行、定时发送、消息入库、服务端送达或接收端展示证据；仍需用户在支持的 8.0.78/80 实机验收。静态/Dex、合同测试、构建通过不等于真实发送成功。
- 用户明确要求上传 GitHub；提交、tag、Release 和资产上传完成后必须回读验证远端 commit/ref/asset 哈希，未完成前不得宣称已发布。
