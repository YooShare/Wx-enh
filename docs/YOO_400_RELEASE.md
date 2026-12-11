# Wx-enh 4.0.0 / Code62

本版接续正式 v3.2.1 源码提交 `23f1dc253fa5bda56b2c0852613f056bd5f52675`，为用户提供的微信 **8.0.81 / 3240 / ARM64** APK 新增精确绑定。原包名 `dev.yoo.wxenh`、正式签名、libxposed API102、18 项可见功能、20 组件、配置键及脚本接口保持。既有标签、历史 Release 和附件不改写。

- [新增] 微信 8.0.81 / 3240 精确适配，覆盖本地消息、数据库包装、聊天行绑定、引用、扫码及朋友圈入口。
- [修复] 按版本选择消息 flag setter，8.0.81 使用 `d1`，旧 8.0.78 / 8.0.80 保持 `f1`，保留原生 dirty 标记与 status/content 覆盖。
- [优化] 新增目标 APK 静态验证、实际生产源码离线绑定回归及新样本 Finder 原生调用证书检查。
- [说明] QQ 点歌仍默认 type=3，可选 type=76 延续 v3.2.1 元数据路径；本地插件、歌曲请求、发送选项及其它业务逻辑保持。

## 目标样本

| 项目 | 值 |
| --- | --- |
| package / versionName / versionCode | `com.tencent.mm` / `8.0.81` / `3240` |
| 文件名 | `weixin8081android3240_0x28005130_arm64.apk` |
| 大小 | 296719379 bytes |
| SHA-256 | `60d653e1ab015a9f7a186771fcde6f9dfaccb20ef0de7f38bc7a917d157d83db` |
| ABI / SDK | `arm64-v8a`；minSdk 24 / targetSdk 34 |
| 签名 | APK v2 校验通过，Tencent 证书 SHA-256 `0fe4ff85c215918396dadc7cd8ce6963339af33d37751a56e54c7206b63a3c7c` |

先前未知版本研究中的 8.0.81 / 3220 样本（SHA-256 `4b79d12f6ef12b396d3ba766553563f5010d8886057f37de01abc615f6a36b7a`）不是本次 APK。新 profile 必须同时匹配 `8.0.81` 与 `3240`；旧样本或其它 name/code 组合仍走未知版本按能力定位。

## 实际差异

本地消息原生链改为 `jr0.i1.v(gt3.c4.class)` → `foundation.h2.hk()` → `storage.j9.Dc(storage.i9)`。消息继承 `storage.i9 → oz0.q3 → tm.d8`；setter 使用 `i1/r1/q1/Y0/a1/setType/d1`，flag getter 为 `w0()`。status 和 content 通过实际 `i9` 覆盖方法，不能直接写字段绕过原生逻辑。`d1` 必须写 `field_flag` 及对应 dirty 标记，不能继续套用旧版 `f1` 名字。

服务器 ID 查询使用 `j9.S3(String,long)`；同形 `R3` 为序号查询，不可替代。普通本地提示仍调用原生时钟 `o61.ba.p(String,long)`，输入秒、返回毫秒；新实现增加并发会话时间候选，不能将它描述为算法完全未变。精确排序提示继续直接使用 `field_createTime`，不误用会解析消息来源的 `i9.getCreateTime()`。

数据库 wrapper 为 `ym5.d0`。多个 mutation 方法必须按实际 Hook 语义使用，不能只凭同形签名推断用途；静态 wrapper 存在也不代表微信所有 WCDB 写入都经过该包装。MsgSource 的 lvbuffer 字段顺序与现有读法、客服会话标识和稳定字段保持。

聊天 adapter 使用 `E0/F0`、holder `p16.s0`、item getter `Y0`；引用为 `ChatFooter.v2(String,long,af5.i)`；朋友圈 router 为 `hn4.b`；扫码使用 `xc4.v / ic4.d / ci5.cd0`。扫码 wrapper 到 16 参主入口的调用关系和参数角色继续由既有动态合同验证，不新增未证实的 15 参路径。Finder 继续使用现代 CGI 原生调用证书与动态定位，新样本的构造 mask、接收者和 dispatch 已纳入生产读取器回归。

具体签名、调用、字段与逐 DEX 证据见[8.0.81 静态证据](WECHAT_8081_EVIDENCE.md)。加载资格不变：ARM64、原 package / 进程范围、API102；精确版本表不是全局加载白名单。缺失、变形或歧义仅使对应能力不可用，沿用实时 runtimeKey、补丁和 ClassLoader 分区，不每次启动无条件重扫。

审查发现通用 DexFinder 旧 snapshot 保存标记 `dynamic-local-v1`，读取端仍与 profile 的 `localMessageLocatorVersion` 比较。这是原有标记差异；旧七字段 snapshot 不发布完整 binding，实际就绪仍依赖专用 locator 缓存的完整合同恢复。本版不扩大修改此历史路径；204 项新测试使用计数版 DexFinder / 缓存边界，不能宣称覆盖该通用 snapshot 的完整集成行为。

## 验证与发布

- `scripts/verify_wx8081_target.py` 重读精确 APK，检查 DEX 完整性及目标方法、字段、调用关系；使用 `--apk <路径> --report <新路径>`，输出不会覆盖已有报告。
- `scripts/run_wx8081_binding_tests.py` 编译实际 Java profile / contract / locator 和实际 Kotlin 本地消息 API；204 项检查覆盖 flag|8、dirty 标记、覆盖方法、缓存修复、ClassLoader 隔离、时间单位和失败不重试。
- 原 78/80 绑定、数据库、跨版本启动、动态 UI、扫码、SNS 评论、Finder、缓存、消息来源、客服、消息布局、骰子状态及 QQ 点歌回归范围由随包验证 JSON/TXT 逐项记录。Finder 使用实际 8.0.80 与本次 8.0.81 / 3240 APK，并验证错误 mask / dispatch 被拒绝。
- 正式包保留 R8 与资源压缩、原证书和 ARM64 native 库；发布附 APK、对应源码 ZIP、验证 JSON/TXT、SHA256SUMS，回读远端 refs 及五个公开附件字节。最终构建、签名和校验值以附件为准。

上述静态证据与合成回归不执行真实微信 ART Hook、账号数据库或服务器发送，不代表完成手机 UI、消息持久化、扫码来源、Finder 下载、音乐封面或送达验收。其它历史微信版本没有本次 APK 复核时，不扩写为已验收。此前偶发点歌无响应没有故障时刻的完整链路证据，本版不将适配宣称为该问题的已证实修复。
