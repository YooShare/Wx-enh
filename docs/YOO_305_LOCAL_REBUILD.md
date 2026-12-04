# Wx-enh 3.0.5 本地修复续记（Code 37）

## 已确认根因与修复

- Code 36 插件日志：普通和引用 `/ai` 都到达 onHandleMsg，随后记录 `WORKER_EXCEPTION=IllegalArgumentException`，没有 HTTP_STATUS；设备栈帧为 `java.lang.reflect.Method.invoke`。
- 用附件 AI 助手 `main.java` 做脱敏、无网络 host replay 后，精确复现于 `os.write(jsonBody.toString().getBytes("UTF-8"))`。
- 根因：Rust BeanShell 内建 `String.getBytes` 创建无 component 类型的脚本数组，JNI 转 Java 时导出为 `Object[]`；Java `OutputStream.write` 的真实重载需要 `byte[]`，反射收到 Object[] 就抛 IllegalArgumentException。
- 修复：JVM 模式下 `String.getBytes(...)` 委托真实 Java String 实现，返回 JVM 原生 `byte[]` 并按指定 charset 编码；无 JVM 的 Rust 内建路径也为数组标注 primitive `byte` component，不再导出 `Object[]`。
- 回归：原附件 AI 插件以 synthetic Authorization、全本地 HTTP connection 与 fixture sender 回放，普通/引用两种路径均完成请求体写入、JSON 解析、XML 构造并提交一次 sender；不触网、不执行真实 API key。Rust runtime 单元测试 11/11、插件 Rust/JNI 兼容套件 36/36 通过。
- Android ARM64 native 使用项目 `scripts/build_rust_bsh.py`、离线 locked dependencies、NDK r27 sysroot、ARM64 clang/LLD 构建；构建器验证 AArch64、JNI 导出与 16 KB LOAD 对齐。
- 本地修复版本为 **3.0.5 / Code 37**。Code34 GitHub Release/tag/资产未覆盖、未删除、未上传。用户已在真实设备确认普通 `/ai xxx` 与引用 `/ai xxx` 均成功返回卡片；结论只适用于用户报告的测试环境，不外推至未测宿主版本。
- Code37 定向 Robolectric wrapper 测试 2/2 通过；Rust `bsh-runtime --lib` 11/11；真实 Rust JNI host 插件兼容套件 36/36；原 AI 助手脚本在 synthetic 本地 HTTP/发送器下 direct 与 quote 均各提交 1 张 XML；源码合同检查通过。host/fixture 不代表 ART/微信实测。
- Android Rust 库已按项目脚本离线重建，ELF AArch64、JNI 导出和 LOAD 16KB 对齐检查通过；源码 `.so` SHA-256 `7331c85ea82e6f5526ea7df092c3d24776f7c656dae8c0df6b8791956ede345f`。
- Code37 Release/R8 构建成功。APK `dist/Wx-enh-3.0.5.apk`：4,391,250 字节，SHA-256 `e62313387e9525bf8ef6e950922d0eb5e76ae4a89739e2473f7d02474cd0c261`；versionName 3.0.5/versionCode 37，API102、微信 scope、ARM64、V2 签名检查通过。证书指纹与旧 Code34 相同（SHA-256 `88ea4817e18f2af6d7a2eec70b1614c1939b627dd3cc1a8b2013242dc71bad81`），APK 内 `libbsh_rs.so` 与本地重建库字节一致。
- 原本地 `source.zip` 和 validation TXT/JSON 仍是历史 Code34，未重新打包；当前 SHA256SUMS 仅 APK 条目更新，其它条目仅校验旧文件自身，不代表 Code37 源码归档。

## 先前 Code35/36 诊断记录

Code 35 本地包以 3.0.4 / Code 33 发送逻辑为基线，直接移植用户指定的 `lucky-cry/Hchat-alt-entry` `feat/libxposed-102` 分支；用户实测普通发送与引用 `/ai` 均未回卡片。Code 36 保持发送行为不变，仅为定位失败阶段加安全日志。版本名仍为 **3.0.5**，本地版本号 **Code 36**。

## 诊断范围

- `ScriptMessageHook` 记录消息监听是否安装，以及直接/引用 `/ai` 候选是否到达；仅记消息类型、方向和回调标记，不记正文、会话 ID。
- `ScriptPluginRuntime` 将 onHandleMsg 的进入、返回或抛错阶段写入模块与对应插件日志；只记阶段和错误类名。
- `ScriptWaBridge.sendXmlMsg` 记录 sender 不可用、调用结果或异常类名；不记录 talker、XML 内容或 API key。
- 发送方法仍按 `feat/libxposed-102` 直接从 DexKit 查询结果选取首个 10/12 参数 wrapper，查无候选时回退到 `k0`；不依赖 13 参数 raw anchor，也不改定时任务代码。
- AI 助手自身通过 `HttpURLConnection` 请求 API，脚本的非 200 分支与空 `catch(Exception)` 原本不记录状态。若 Code36 日志显示 onHandleMsg 返回但没有 sendXmlMsg 记录，下一步须在插件本地只记录 HTTP 状态码/异常类名。

## 本地打包与边界

- Code 36 已覆盖本地 `dist/Wx-enh-3.0.5.apk`，versionName=`3.0.5`、versionCode=`36`，复用原本地签名；未上传 GitHub。
- 远端已发布的 v3.0.5 / Code 34 tag、Release 与资产不改；Code 35 是直发及引用 `/ai` 实测失败的本地 wrapper 重包。
- 诊断日志仅对 `/ai` 候选触发：消息监听安装、事件到达、回调标志、入队/去重、onHandleMsg 进入/返回/异常，以及 sendXmlMsg 调用/结果/异常；不记录正文、talker、会话 ID 或密钥。插件目录 `log.txt` 与模块日志都会写带 `AI诊断` 的阶段行。
- 用户提供的 2026-12-04 22:06 LSPosed 日志证实：消息监听已安装；普通和引用 `/ai` 均到达且 `handleMsgRegistered=true`；AI 助手 `onHandleMsg enter` 后 `returned`。同一日志中未见 `sendXmlMsg called`，故本次故障落在 AI 助手回调内部、调用发送器之前；它不能证明 HTTP 返回值或错误细节。
- AI 助手源脚本只在 `getResponseCode()==200` 且解析成功后调用 `sendXmlMsg`，非 200 与异常原本静默。`dist/apply_ai_diagnostic.py` 无需 Git：放在插件 `main.java` 同目录运行 `python3 apply_ai_diagnostic.py`，会先备份原文件，再加入 HTTP 状态码、解析/卡片阶段和异常类别日志；不包含或输出密钥，也不改 `config.prop`。用户已把该补丁应用到设备插件。另用 `dist/apply_ai_exception_location.py` 给空 catch 记录首个异常栈帧的类/方法/行号，不记录异常消息；应用前再备份一次。
- `WeChatMessageApiHchatWrapperTest` 2/2 通过，源码合同脚本通过，Release/R8 构建成功。另以真实 Rust JNI host library 跑插件兼容套件 35/35；新增线程 lambda 捕获 talker/prompt 并在回调返回后执行的夹具通过（不能替代 Android ART/网络服务实测）。
- Code36 APK：versionName=`3.0.5`、versionCode=`36`，4,390,974 字节，SHA-256=`52d93675050081c8d989b550642b020d862acc7498060ad3232575d5b47c340b`。结构/API102/scope/ARM64 检查通过；V2 签名有效且证书与原包一致，SHA-256=`88ea4817e18f2af6d7a2eec70b1614c1939b627dd3cc1a8b2013242dc71bad81`。
- 本地 source ZIP 与 validation TXT/JSON 仍是历史 Code 34 文件；哈希清单中的条目只校验各自文件，不代表其源码对应 Code36。
- 2026-12-04 Code36 实机日志证实普通及引用 `/ai` 都进入并正常返回 onHandleMsg、但未到 sendXmlMsg；打上 HTTP 诊断后新日志显示两者均 `WORKER_EXCEPTION=IllegalArgumentException`，且没有 `HTTP_STATUS` 行，因此异常发生在取得 HTTP 状态码之前。后来直接用 Rust JNI host 套件验证 Java Thread lambda 与捕获字符串在回调 eval 返回后可以执行（35/35），但这不等于微信设备线程/HTTP 环境完全等价。
- 已在用户设备现有插件 `main.java` 中追加只记录异常栈首帧类名/方法名/行号的诊断（不记录异常消息或密钥），并备份原文件为 `main.java.before-code36-location.bak`。请重新加载插件，再各测一次直发与引用 `/ai`；只回传 `WORKER_EXCEPTION ... AT=...` 阶段行。要到源码行号后，才能针对 network/JSON/串行化调用确定最小修复；消息入库、服务端送达和卡片显示仍未验收。
