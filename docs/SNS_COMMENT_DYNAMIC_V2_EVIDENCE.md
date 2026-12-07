# 朋友圈评论防撤回：共同 wire 合同与动态字段布局

本次只修改 `dev.yoo` 项目的朋友圈评论防撤回及其独立新类、离线测试；朋友圈正文数据库保护和旧主页路由仍分别按原开关工作。评论开关不再要求 `hostProfile != null`，也不通过增加 8.0.81 白名单放开猜测的 `h/i/m/r` 字段。

## 静态证据来源

只读用户提供的两份 APK。使用仓库的[只读 DEX 解析器](../scripts/apk_evidence/dex.py)读取 DEX 指令边界、目标字段和调用，没有运行宿主 DTO 或加载 APK 代码；临时提取文件位于仓库外层 `.dev-tools/research/unknown-v2/sns-*`。

| 用户 APK | SHA-256 | 实际评论 DTO | 所在 DEX |
| --- | --- | --- | --- |
| 微信 8.0.80 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` | `Lgd5/mg6;` | `classes6.dex` |
| 微信 8.0.81 | `4b79d12f6ef12b396d3ba766553563f5010d8886057f37de01abc615f6a36b7a` | `Lci5/dk6;` | `classes5.dex` |

两包的版本 Code 都是用户已说明的 3220；本实现不以 Code 或文件名作为评论布局身份。8.0.78 是既有验证基线，本轮没有重读 78 APK；49/58/66/68/72/74/76/77 及其他 APK 没有在本轮验证。

## DTO 与 SnsObject.CommentUserList 的实际关系

两版 `Lcom/tencent/mm/protocal/protobuf/SnsObject;->CommentUserList:Ljava/util/LinkedList;` 都保留 `Ldalvik/annotation/Signature;`：

- 80：`["Ljava/util/LinkedList<", "Lgd5/mg6;", ">;"]`。
- 81：`["Ljava/util/LinkedList<", "Lci5/dk6;", ">;"]`。

关系又由两版 `SnsObject.op(I,Object[])` 解析分支直接确认，以下均为十六进制 code-unit PC：

| PC | 80 | 81 |
| --- | --- | --- |
| `076a` | `new-instance Lgd5/mg6;` | `new-instance Lci5/dk6;` |
| `076c` | DTO `<init>()V` | DTO `<init>()V` |
| `0774` | 在该新 DTO 上调用 `com.tencent.mm.protobuf.f.parseFrom(byte[])` | 同一调用 |
| `0777` | 读取 `SnsObject.CommentUserList` | 同一字段 |
| `0779` | `LinkedList.add(新DTO)` | 同一调用 |

两 DTO 都直接继承 `com.tencent.mm.protobuf.f`；自身只有无参构造、`final op(int,Object[])` 和 `compareContent(f)`。构造只有父构造及两个 `LinkedList` 初始化：80 对应 `u`、`A`，81 同样如此。另核对 80 `classes15.dex`、81 `classes13.dex` 的 protobuf 基类：均直接继承 Object，自己声明 `toByteArray()[B`，依次调用 `validate`、`computeSize`、writer 构造和 `writeFields`，符合运行时仅接受基类继承 serializer 的限制。运行时代码优先从保留泛型取具体 DTO，不需要 DexKit 搜索、类名白名单或猜测 DTO。

## wire 字段映射及业务语义

两版目标 `DTO.op(I,Object[])` 的生成结构相同，序列化和解析两侧都核对。序列化的字段号来自实际寄存器常量和 writer 调用参数；解析来自 `packed-switch` 的真实 field-number 分支。两版 switch PC 都是 `01c5`，不是按字段字母排序推断。

| wire 字段号 | 语义及声明类型 | 两版实际字段 | writer 取值 / 调用 PC | parser 分支 / 写字段 PC |
| --- | --- | --- | --- | --- |
| 1 | 评论作者 `String` | `d` | `001f` / `0023`，`j(int,String)` | `02d3` / `02d7` |
| 4 | 互动类型 `int` | `g` | `0032` / `0034`，`e(int,int)` | `02be` / `02c2` |
| 5 | 评论正文 `String` | `h` | `0037` / `003b`，`j(int,String)` | `02b7` / `02bb` |
| 6 | 创建时间 `int` | `i` | `003e` / `0040`，`e(int,int)` | `02b0` / `02b4` |
| 7 | `CommentId` / 整型评论 ID `int` | `m` | `0043` / `0045`，`e(int,int)` | `02a9` / `02ad` |
| 11 | 另一个 long 字段，不能当评论 ID | `q` | `0059` / `005b`，`h(int,long)` | `028d` / `0291` |
| 12 | `CommentId2` / 64 位评论 ID `long` | `r` | `005e` / `0060`，`h(int,long)` | `0286` / `028a` |

80 writer 是 `Lme6/f;`，parser 是 `Lie6/a;`；81 writer 是 `Lbk6/f;`，parser 是 `Lxj6/a;`。parser 的字符串读取是 `k(int):String`，整型是 `g(int):int`，64 位整数是 `i(int):long`。共同 wire 合同不依赖这些混淆类名。

业务语义另有以下直接证据，避免只用字段类型或排列顺序认定语义：

- **正文**：80 `Loi4/d;->r(Loi4/f;Z)...`、81 `Lvm4/d;->s(Lvm4/f;Z)...`，均属于日志命名的 `SnsAskXiaoWeiBrowseDispatcher`。两版 PC `0148` 读取对应 DTO 的 `h:String`，`014d` 取键 `comment_content`，`014f` 调用 `JSONObject.put(key,value)`。同一分支先写 `comment_id`。
- **时间**：80 `com.tencent.mm.plugin.sns.model.x.q(Lgd5/j5;I)V`、81 同 owner/method 的 `q(Lci5/j5;I)V`，方法日志是 `AdSnsInfoStorageLogic.replaceAtObj`。`getAdCreateTimeByComments` 分支遍历评论，PC `007a` 读取 DTO 的 `i:int`，参与选取时间；之后同值写入 `", createTime="` 日志与广告条目时间逻辑。不是看到一个 int 就猜创建时间。
- **ID**：两版 `Lcom/tencent/mm/plugin/sns/model/r2;->J()J` 保留 `getCommentId` 和 `NetSceneSnsObjectOp` 业务字符串。PC `0016` 直接读 DTO 的 `r:long`；另一分支在 `001c` 读 `m:int`，`001e` 转 long。原逻辑依据操作类型选择这两类 ID。`q:long` 不在此评论 ID accessor 中。其他评论媒体日志还分别把 `m`、`r` 标为 `commentId`、`commentId2`。

## 运行时实现和缓存

新增 [SnsCommentLayout.java](../app/src/main/java/dev/yoo/compat/SnsCommentLayout.java) 保存不可变字段描述，新增 [SnsCommentLayoutResolver.kt](../app/src/main/java/dev/yoo/dexkit/SnsCommentLayoutResolver.kt) 管理独立解析和缓存，[SnsAntiRecallFeature.kt](../app/src/main/java/dev/yoo/hooks/items/moments/SnsAntiRecallFeature.kt) 只使用 ready layout。

1. 功能安装时只向已有 `DexInstallScheduler` 后台通道登记预热。正常两包从 `SnsObject.CommentUserList` 的精确保留泛型取得 DTO。
2. 严格限制直接 protobuf 子类、生成方法形状、无参构造、公共可写字段，限制总字段数 48、候选标量字段数 32。对**一个全新空实例**写唯一的 String/int/long 哨兵，调用继承自 protobuf 基类的真实 `toByteArray()` **一次**，最大接受 16 KiB。六个目标 wire 字段必须各自唯一出现、精确类型对应、映射到六个不同字段，才发布 layout。
3. 探针有线程取消检查和 250ms 的执行前后预算检查。预算控制发布及后续操作；不会用强制终止线程去打断宿主同步方法，因此不能声称能硬中断一个不返回的宿主 serializer。生成 DTO/基类形状限制、单实例/单调用/字段/字节上限是主要边界。失败或取消不发布、不保存。明确语义不匹配（probe 返回 null）记录为本完整 runtime/type 的 terminal，后续有限空重试不重复哨兵；serializer 抛异常或首次预算被抢占等临时失败移除本次 attempted 标记，只使用现有调度器有限重试。安装任务仅在当前请求确已发布 ready 快照时返回 true，缺泛型/无候选/不匹配都返回 false，不冒充安装成功。取消继续向调度器传播。
4. 缓存仅保存 schema、具体 DTO、每个 wire 语义字段的声明类/字段名/类型描述符。每次读或写前实时取得完整 `DexMethodCache.runtimeKey(context,loader,schema)`，包含微信名称/Code/来源与更新身份/补丁/ABI/loader 等既有运行时身份；不在 hooker 构造时固定 key。使用本功能独立偏好名和 `DexCacheIdentity.entryKey`，未修改核心缓存。
5. 冷启动命中时用当前 loader 重新解析并核对每个声明类型、字段名、精确 primitive/String 类型、互异性、生成 DTO 形状；**不构造空 DTO，不重复哨兵序列化**。内存快照也必须完整 key 相同、loader 同实例。运行时变化、失效描述符或当前 DTO 不同只影响本评论能力。
6. 泛型被未来宿主剥离时，首次回调只在现有 `CommentUserList` 中观察到唯一具体 Class 后登记后台请求；闭包只保存 Class 和应用功能上下文，不保留 bytes、真实节点或集合。空列表/混合类型不提供候选。该次写入保持未保护，不回放、不报告已经恢复。后台通过后才保护后续写入。
7. hook/UI 回调不跑 DexKit、不运行空 DTO 探针，也不单独调用评论节点的 `toByteArray()`。伪评论识别通过已证 wire 4/7 的布局读取 type=2 和原负数命名空间；取消了原伪节点 helper 在回调里的节点序列化。实际评论合并成功后的最终 `SnsObject.toByteArray()` 是生成修改后 attrBuf 的原有必要步骤，仍保留。
8. 关停时清空 ready 快照及请求，旧排队任务无法发布布局。运行时在探针期间变化也无法保存或发布旧结果。

本轮没有新增 81 的版本档案、入口或路由分支。78/80 不通过另一路猜测字段放宽：它们继续使用共同协议语义证明。若未知版本更改 wire 合同、剥离形状且无可用节点、类型不符、多个字段/重复 wire 匹配或 serializer 失败，本评论能力保持不可用，其他朋友圈能力继续按原条件工作。

## 原语义保留与离线验证

评论 key 继续优先正 `CommentId2(long)`、其次正 `CommentId(int)`，最后作者/正创建时间/去标记正文。不会用 `q` 或任何其他正数作为假 ID。原文字标记“已经包含则保留”、空正文、Unicode、加前缀后身份稳定、内容字段之外不改写及伪评论排除语义保留。

执行：

```text
python scripts/run_sns_comment_dynamic_v2_tests.py
python scripts/run_wx8080_sns_comment_tests.py
```

旧 runner 现在进入同一真实生产合同测试，保留原异常装箱类型（Int/Long/Double/Short/String/null）、缺失字段、假 ID 和评论标记断言。测试直接编译生产 [SnsCommentLayout.java](../app/src/main/java/dev/yoo/compat/SnsCommentLayout.java)、[SnsCommentLayoutResolver.kt](../app/src/main/java/dev/yoo/dexkit/SnsCommentLayoutResolver.kt)、[DexCacheIdentity.kt](../app/src/main/java/dev/yoo/dexkit/DexCacheIdentity.kt)，并从[当前生产功能](../app/src/main/java/dev/yoo/hooks/items/moments/SnsAntiRecallFeature.kt)逐字抽取 `commentKey`、`markCommentDeleted`、`mergeDeletedComments`、`markText`；没有复制这些逻辑。

合成边界为 JVM DTO、protobuf serializer、KavaReflector、偏好存储、调度队列和容器输出。覆盖字段改名、精确类型/假 ID、零/多 wire 匹配、序列化失败/直接和反射包装取消、冷启缓存不重探、各完整 runtime 部件变更、运行时来回变化和探针期间变化、泛型剥离后的 Class 观察、首次未就绪、关闭与缓存隔离，以及原评论 key/标记/去重/伪节点逻辑。

当前两入口均通过 164 项断言，skipped=0。新增验证 serializer 首轮异常及 300ms 合成停顿触发真实预算检查后，既有调度任务第二次可恢复；零/多匹配有限空重试不重复探针，且任务结果始终为 false。没有运行 Gradle、生成/签名测试 APK、访问网络或真实微信账号、聊天/插件/数据库/凭据。离线测试不证明 ART/Xposed 生命周期、真实设备延迟或用户设备上防撤回成功；统一构建、集成测试及设备验证由主代理负责。
