# Wx-enh 3.0.6-test / Code40：生图与 Bot 宿主兼容验收包

日期：2026-12-05。基线：已发布 Code39，提交 `ebd0903f3414c404ee51f9b1fedef166c999cbf3`。这是用户明确批准的本地测试包，不是覆盖 v3.0.5 的正式重发；构建使用 `HCAT_VERSION_NAME=3.0.6-test`、`HCAT_VERSION_CODE=40`，源码默认版本未修改。

## 修复及根因证据

1. **预设读写**：Rust 将 `java.lang.String` 注册为内建 `string`，但带 JVM 的构造分流未包含该类型。`new String(byte[], "UTF-8")` 因而落入首参数显示转换：脚本数组变成十进制列表、Java 数组变成对象标识，而不是 UTF-8 文本。预设读回后不再是期望的对象数组，脚本捕获异常后显示为空。仅在 JVM 存在时让 String 构造复用真实 Java 构造与既有数组写回路径；无 JVM fallback 保持原边界。
2. **@用户头像与 Bot @触发**：普通脚本消费消息数据库变更；回读消息和历史列表未把 `lvbuffer` 中的 MsgInfo 来源传入消息模型，导致 `getAtUserList()` 为空、`isAtMe()` 为 false。公共 `MessageSourceReader` 从已证前缀只读恢复来源，并在回读来源为空时补充事件中的来源，不覆盖其它已存字段。显式来源优先，不改数据库、不增加不存在的 `msgSource` SQL 列。UI 复用同一解析。
3. **引用图片**：补齐 WA 四参 `queryHistoryMsg(talker, startTime, isAsc, count)`，脚本不再因缺失重载而中止。新重载支持最多 10000 条、稳定时间/msgId 同向排序；正起始时间是严格下界，方向仅改变排序。旧三参接口的上限及方向语义保留。
4. **引用 XML**：标题、引用类型和内容按实际容器的直接子节点读取；CDATA、多段文本、实体与原消息内嵌 XML 不再串字段。保留裸 AppMsg 和无 AppMsg 包裹的旧引用片段。禁止 DTD/外部实体，设置长度、深度和节点数量上限。
5. **无错误日志**：真实 JNI 合成回放证实，原过滤器把回调内部缺 API 的错误误判为“缺少回调”。已加载插件只按解释器实际方法库存订阅；已订阅回调异常均走原模块日志和插件日志，不按错误正文过滤。注释、字符串或示例里的回调名不会建立订阅；loadJava、AST、别名与后续刷新仍覆盖。
6. **关联回归**：通知标题不再对 XML 解析器已解码的文本重复解码；原始非 XML fallback 保留。

`@me` 在生图脚本中独立从文字和发送者取头像，因此此前可用并不能说明 @名单正常。头像查询仍依赖微信本地 `img_flag` 已有记录；本次未新增未经证实的头像内部接口。

## 两版 APK 静态证据

| 样本 | APK SHA-256 | MsgInfo 父类 | LvBuffer helper |
| --- | --- | --- | --- |
| 8.0.78 / 3180 | `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba` | `Lim/c8;`，classes11.dex | `com.tencent.mm.sdk.platformtools.h2`，classes11.dex |
| 8.0.80 / 3220 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` | `Llm/d8;`，classes11.dex | `com.tencent.mm.sdk.platformtools.e2`，classes12.dex |

两版 schema 均有 `lvbuffer BLOB`、无 `msgSource` 列。`convertTo()` 依次写 `E:String / F:int / G:String`；`parseBuff()` 以相同顺序读回，G 为来源字段。helper 的读写使用默认大端 ByteBuffer、signed short 字节长度与 UTF-8，首尾为 `{`、`}`。公共实现拒绝负长度、越界和非法 UTF-8，不扫描第一串中的伪 XML，不更改输入。单串合法上界为 32767；4096 是初始分配容量，不是来源长度上限。此处是 APK 静态核验，不是两版真机验收。

## 最终离线验证

| 验证 | 结果 |
| --- | --- |
| String 构造及预设完整字段、CRUD、关闭重开 | raw/plugin 共 30/30；460 断言；无跳过 |
| 消息来源、SQL 主/分表历史边界 | 74 个严格历史用例；合成 10050 条目标记录及 12 条干扰记录；167698 检查 |
| 引用与 @名单 XML | 94/94；既有消息解析 153 检查和观察层 5 项同时通过 |
| 附件选定逻辑的完整输入路由 | 生图 11 项 + Bot 5 项；160 检查；验证 generations/edits 分支及有序图片字节 |
| 回调实际方法库存及错误报告 | 16 JNI 场景、56 库存场景、60 个生产 filter/catch 检查 |
| 通知 XML 单次解码 | 12/12 |
| 既有宿主兼容 | 36/36 JUnit；0 ignored / 0 assumptions；282 个完整全局声明与 12 个回调 wrapper |
| 既有可变数组 | raw/plugin 各 11 项、34 JNI 断言；独立无 JVM 断言通过 |
| Rust runtime 单测 | 11/11；0 跳过 |
| 原 XML wrapper 定向测试 | 2/2；0 失败/错误/跳过 |
| 构建 | 离线 Release、R8、资源压缩成功；未运行 Actions |
| 包结构与签名 | API102、单微信 scope、仅 ARM64、ZIP/DEX 结构、原证书 V2 均通过 |

最初 String 基线 30 次执行中有 28 次失败；其中 2 次还包含测试夹具使用混合 script-array/Java-array `Arrays.equals` 的独立不适用 oracle。最终文件字节验证改为脚本逐索引与 Java `byte[]` 逐字节双重检查；未通过放宽 JSON 字段/类型断言获得通过，也未修改该独立 Arrays 兼容边界。

## 产物身份

- APK：`Wx-enh-3.0.6-test-Code40.apk`，4,390,182 字节。
- APK SHA-256：`3eaaabfc03ee5a9c6e57c93808e3ef057146d87ef4277fc3a132b9b70f16854f`。
- Android Rust native SHA-256：`8b8e95721b06f4eefe796ca04b9545a8b93f68542b48970aa5c3d6461e6cd000`。
- 测试用 Linux host native SHA-256：`2d818cd839cf139492dc28aecddf53ea910a176bf85d569ef7cd333c96e8d711`；不能当成 Android 库安装。
- V2 证书 SHA-256：`88ea4817e18f2af6d7a2eec70b1614c1939b627dd3cc1a8b2013242dc71bad81`。
- 其它四个 native 与 Code39 APK 字节一致。未改 XML sender/DexFinder、定时任务和正常生图接口配置。

## 使用及验证边界

覆盖安装新测试包，确认模块作用域及开关保持启用，彻底停止并重新启动微信后复测。无需替换生图或 Bot 脚本，不清空配置/预设。先备份预设文件；如果旧版已将对象数组改写为数字数组，新宿主不会猜测还原或自动替换备份，需保留原文件后按实际格式处理。

验收顺序：

1. 预设列表正常；新增、编辑、删除后重开设置仍正确。
2. 普通 `/gpt 描述` 保持生图；`/gpt 描述 @用户` 基于头像。
3. `/gpt 描述 @用户甲 @用户乙` 保持头像顺序并进行多图生图。
4. 引用图片发送 `/gpt 描述`；引用图加一个或多个 @头像均进入图生图。
5. Bot 群聊由别人真实 @本账号可触发，原 `#` 触发正常；只手打名字不会伪造微信 @元数据。

测试使用只读附件中选取的无凭据函数；未读取配置、真实聊天数据库或发起线上 API 请求。头像 HTTP、CDN、发送、生成和数据库边界均为合成替身，不代表线上图像服务兼容所有多图请求，也不证明真实头像缓存/CDN、ART UI、消息送达或两版设备交互均已通过。用户此前确认的是 Code37 的普通/引用 `/ai`；不能将该结论写成本 Code40 生图真机通过。
