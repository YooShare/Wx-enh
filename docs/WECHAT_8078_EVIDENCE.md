# 微信 8.0.78（3180 / arm64）APK 静态定位证据

## 1. 范围、样本与判据

本记录基于 **2026-11-27** 对指定 APK 的只读 DEX 分析。仅检查 APK 及项目相关源码；本证据子任务只新增本文和独立逆向辅助脚本，未修改 app 源码、构建脚本或构建产物，未读取实际聊天数据库。主侧同期的功能修改、编译和设备操作应另行记录。

### 1.1 样本身份

| 项目 | 实际值 |
| --- | --- |
| packageName | `com.tencent.mm` |
| versionName / versionCode | `8.0.78` / `3180` |
| APK 大小 | `280614450` bytes |
| APK SHA-256 | `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba` |
| native-code | `arm64-v8a` |
| minSdk / targetSdk | `24` / `34` |
| DEX 范围 | `classes.dex`、`classes2.dex` … `classes17.dex`，共 17 个 |
| 输入文件 | 由主侧在本机指定的微信 8.0.78 APK；路径见下方复现命令 |

版本、包名、ABI 来自该文件的 `aapt dump badging`，与主侧先前 androguard 检查一致。所有 17 个 DEX 的头部 SHA-1 与 Adler-32 校验均通过。APK 哈希限定了本文的适用样本；未对其它发行渠道、Tinker 热更新后代码或其它微信版本作同一性承诺。

### 1.2 证据层级

- **定义存在**：读取 `class_def_item`、`class_data_item`、`method_id_item`、`proto_id_item`，给出实际 DEX 描述符与声明访问标志。
- **方法内字符串证据**：按 Dalvik 指令边界读取 `const-string` / `const-string/jumbo`，并定位到实际 `code_item`；字符串池存在本身不作为方法命中的充分条件。
- **静态调用证据**：读取 `invoke-*` 的 `method_idx`、参数描述符和调用位置；重点方法补充寄存器传值及原始指令字节。
- **设备行为验证**：本记录没有执行微信收发、撤回、设置页点击、SNS 刷新或语音上传；静态存在、签名匹配、Hook 安装成功、用户实际可用属于不同结论。

本文十六进制地址均为**解压后单个 DEX 内的绝对字节偏移**；`pc` 为 `code_item.insns` 起点后的 16 位 code-unit 数，满足 `dex_offset = code_off + 16 + 2 × pc`。`code_off` 指 `code_item` 头部，不是 APK ZIP 偏移。

### 1.3 已检查的项目依据

- [项目规则](<../AGENTS.md>)。
- [公共微信 API 文档](<WECHAT_APIS.md>)：设置页、消息事件与 DB 补偿、AppMsg/音乐卡片、语音发送章节。
- [聊天防撤回](<../app/src/main/java/h/Hchat/hooks/items/antirecall/AntiRecallFeature.kt>)。
- [朋友圈防撤回](<../app/src/main/java/h/Hchat/hooks/items/moments/SnsAntiRecallFeature.kt>)。
- [设置页定位器](<../app/src/main/java/h/Hchat/dexkit/SettingsDexFinder.java>)。
- [公共 API 初始化](<../app/src/main/java/h/Hchat/hooks/api/core/WechatApiFeature.java>)：实际文件扩展名为 `.java`。
- [共享 Dex 定位器](<../app/src/main/java/h/Hchat/dexkit/DexFinder.java>)。
- [消息事件 Hook](<../app/src/main/java/h/Hchat/hooks/api/message/WeChatMessageEventApi.java>)、[DB 监听](<../app/src/main/java/h/Hchat/hooks/api/runtime/WeChatDatabaseListenerApi.java>)、[媒体卡片发送](<../app/src/main/java/h/Hchat/hooks/api/media/WeChatFileApi.java>)、[语音发送](<../app/src/main/java/h/Hchat/hooks/api/media/WeChatVoiceApi.java>)。

## 2. 结论速览

| 目标 | 此 APK 的静态结论 | 需区分的事项 |
| --- | --- | --- |
| 聊天防撤回第一字符串组合 | `b41.t.c(String,long,p0,String,String,String):void`，六参签名吻合 | Hook/撤回保留效果待设备验证 |
| 第二、第三字符串组合 | 命中上游解析方法 `b41.t.i7(...)` 与 `modelgetchatroommsg.h.a()` | 它们本身均不满足现有六参入口过滤；可通过调用边关联到 `t.c` |
| 自撤回存储和媒体清理 | `storage.f9.Qc(long,e9,boolean):int`、`rn3.p1.d/e`、`b41.aa.f(e9,boolean)` 定义及调用边均存在 | 缓存恢复、运行时类加载、媒体类型分支待验证 |
| SNS 表和数据库方法 | `SnsInfo`、`attrBuf/content/sourceType/type/snsId`、两套 WCDB 英文方法均存在 | wrapper 方法混淆；物理 delete 路径与 ContentValues 更新路径应分开测试 |
| SNS Flutter 页开关 | 路由本体 `hi4.b.c():boolean`；另两处零参 boolean 方法内联同组字符串 | 原通用取首项存在消歧风险；主侧现已限定本样本 `hi4.b.c` |
| 设置页 | 新框架类齐全，provider=`q34.f`，location=`r94.u`，账号项 `M7/X7` 确认 | 旧 `setting.SettingsUI` 在 17 个 DEX 中没有定义；使用现代分支 |
| AddMsg/DB 消息监听 | `messenger.foundation.a2`、PB `pc5.k4`、DB wrapper `kh5.b0` 与 WCDB 定义存在 | 接收去重、出站补偿、脚本回调次数待验证 |
| 音乐高层卡片 | `WXMusicObject` / `WXMusicVideoObject`、`k0.D(WXMediaMessage,...):int` 存在 | 入队返回值不代表服务端发送成功或接收端展示正确 |
| raw XML/AppMsg | 锚点在 **13 参数** `k0.M(...)`；12 参数 `k0.L(...)` 为委托入口 | 旧 10/12 参数锚点过滤会失配；尾参原生默认值为 `null` |
| 语音发送 | 开始记录、路径、结束记录、voiceinfo 查询、上传构造均可定位 | 真正音频格式、时长、上传完成与播放效果待验证 |

## 3. 聊天防撤回：三组字符串的确切命中

### 3.1 第一组合：实际六参撤回入口

字符串组合：

```text
"doRevokeMsg xmlSrvMsgId"
"summerbadcr get a revoke"
```

唯一同方法组合命中位于 `classes11.dex`：

```text
Lb41/t;->c(
  Ljava/lang/String;
  J
  Lcom/tencent/mm/modelbase/p0;
  Ljava/lang/String;
  Ljava/lang/String;
  Ljava/lang/String;
)V
```

- `method_idx=3646`，access=`0x1`（public、实例方法）。
- `code_off=0x1fa238`，registers=`26`，ins=`8`，insns_size=`933` code-units。
- 指令区 SHA-256：`b2b4649982d8e9cdc07e59f7bec6000a788e3299cb72d1366ba2f64152b68339`。
- `0x1fa278 / pc24`：`const-string`，string_idx=`54881`，完整文本 `doRevokeMsg xmlSrvMsgId=%d talker=%s isGet=%s`。
- `0x1fa31c / pc106`：`const-string/jumbo`，string_idx=`75524`，完整文本 `summerbadcr get a revoke but msg id is 0 originSvrId[%d]`。
- 同方法在 `0x1fa3c0`、`0x1fa430`、`0x1fa4e8`、`0x1fa5c2` 还有同系列 revoke 字符串。

现有六参过滤要求 `void`、参数 0=`String`、1=`long`、3/4/5=`String`，该方法满足。第三参数是包装对象而非裸 PB：

```text
classes11.dex:
Lcom/tencent/mm/modelbase/p0;->a:Lpc5/k4;
Lcom/tencent/mm/modelbase/p0;->b:Z
Lcom/tencent/mm/modelbase/p0;->c:Z
Lcom/tencent/mm/modelbase/p0;->d:Z
Lcom/tencent/mm/modelbase/p0;->e:Z
Lcom/tencent/mm/modelbase/p0;->f:J
Lcom/tencent/mm/modelbase/p0;->g:Ljava/lang/Object;
Lcom/tencent/mm/modelbase/p0;->h:I
```

[聊天防撤回](<../app/src/main/java/h/Hchat/hooks/items/antirecall/AntiRecallFeature.kt>) 中 `resolveRecallEventTime` 与 `parseRevokePayload` 已先读取 `payload.a`；这一点与本样本的包装层结构相符。真实 AddMsg 字段见第 6 节，不能把包装层的 boolean `e` 或 int `h` 当作发送者、正文。

### 3.2 第二组合与第三组合：命中上游解析器，形状不同

第二组合：

```text
"MM_DATA_SYSCMD_NEWXML_SUBTYPE_REVOKE"
".sysmsg.revokemsg.newmsgid"
```

第三组合：

```text
"ashutest::[oneliang][xml parse]"
".sysmsg.revokemsg.replacemsg"
```

两组各自都命中以下 **两个方法**，均在 `classes11.dex`：

```text
Lb41/t;->i7(
  Ljava/lang/String;
  Ljava/util/Map;
  Lcom/tencent/mm/modelbase/p0;
)Lcom/tencent/mm/modelbase/q0;

Lcom/tencent/mm/modelgetchatroommsg/h;->a()V
```

`b41.t.i7`：

- access=`0x1`，method_idx=`3648`，code_off=`0x1f7c30`，insns_size=`4141`。
- 指令区 SHA-256：`73f44045907c5c2a0d66e4218b8989e60a214a15b2bacf0899fca0f0f1257bdb`。
- `0x1f81ba / pc701`：`mm hit MM_DATA_SYSCMD_NEWXML_SUBTYPE_REVOKE`。
- `0x1f81d4 / pc714`：`.sysmsg.revokemsg.newmsgid`。
- `0x1f81e4 / pc722`：`.sysmsg.revokemsg.replacemsg`。
- `0x1f8208 / pc740`：`ashutest::[oneliang][xml parse] ,msgId:%s, replaceMsg:%s, announcementId`。
- **`0x1f8236`：invoke 到第 3.1 节的六参 `Lb41/t;->c(...)V`。**

`modelgetchatroommsg.h.a()` 的 code_off=`0x2dfccc`，同样含两组锚点，但无参数，属于另一个宿主方法。

因此“第二、第三组字符串在 APK 中存在”与“能直接当六参入口 Hook”不同。按当前 `findRevokeEntriesByStrings` → `isRevokeEntry` 的精确形状检查，它们会被过滤。第一组命中正常时不影响第一组安装；若要让后两组真正成为入口回退，需要沿已验证的调用边找六参被调方法，并再次验证其签名，不能直接改变对 parser 的 Hook 参数解释。

### 3.3 存储更新与媒体清理调用边

| 用途 | 定义/调用证据 |
| --- | --- |
| 更新原生消息 | `classes11.dex`：`Lcom/tencent/mm/storage/f9;->Qc(JLcom/tencent/mm/storage/e9;Z)I`；`t.c` 在 `0x1fa782` 调用 |
| 消息对象 | `Lcom/tencent/mm/storage/e9;`，`getType()` 定义与调用存在；`getMsgId()/setType(I)` 在继承链 `Lim/c8;` 中存在 |
| 媒体处理管理器锚点 | `classes8.dex`：`Lrn3/p1;->b(Ljava/lang/String;J)Lcom/tencent/mm/storage/h9;`，code_off=`0x749ea4`；同方法引用 `MicroMsg.MsgProcessingManager` 与 `chris: can not parse from mmkv data!` |
| 按消息清理 | 同 owner：`Lrn3/p1;->d(Lcom/tencent/mm/storage/e9;)V`，access=`0x11`，code_off=`0x749fc8`；`t.c` 在 `0x1fa67c` 调用 |
| 按 key 清理 | 同 owner：`Lrn3/p1;->e(Ljava/lang/String;J)V`，access=`0x11`，code_off=`0x74a004` |
| 自撤回回调 | `classes11.dex`：`Lcom/tencent/mm/modelsimple/d1;->onGYNetEnd(IIILjava/lang/String;Lcom/tencent/mm/network/y0;[B)V`，code_off=`0x2e2228` |
| 回调的三锚点 | `0x2e22de`=`MicroMsg.NetSceneRevokeMsg`；`0x2e237a`=`[oneliang][doSceneEnd.revokeMsg]...`；`0x2e25c8`=`cannot find the msg:%d after revoke.` |
| 旧版媒体清理形状 | 该回调在 `0x2e231a` 调用 `Lb41/aa;->f(Lcom/tencent/mm/storage/e9;Z)V`；定义为 public static，code_off=`0x1ef63c`，符合现有 `(MsgInfo,boolean):void` 过滤 |
| 自撤回回调更新存储 | 同回调在 `0x2e2418`、`0x2e260a` 调用 `f9.Qc(J,e9,Z):I` |

这些是实际调用链证据，不依赖旧版本的 `storage.m9/k9` 猜测。是否拦截所有媒体清理分支、是否保留缩略图/文件、是否正确区分自己撤回，仍需设备用例。

## 4. SNS：表、存储、数据库框架与路由

### 4.1 表结构和存储类

`classes6.dex`：

```text
Lcom/tencent/mm/plugin/sns/storage/SnsInfo;
  extends Lim/ua;

Lim/ua; extends Lqf5/f0;
  field_snsId:J
  field_sourceType:I
  field_type:I
  field_attrBuf:[B
  field_content:[B
```

以上字段均为实际字段定义。表名与索引直接来自存储类初始化：

```text
Lcom/tencent/mm/plugin/sns/storage/f2;-><clinit>()V
code_off = 0x3f6c64
0x3f6c78: "SnsInfo"
0x3f6cb8: "sourceType"
0x3f6d00: "CREATE INDEX IF NOT EXISTS snsMultiIndex1 ON SnsInfo ( createTime,snsId,sourceType,type)"
0x3f6d04: "CREATE INDEX IF NOT EXISTS snsMultiIndex2 ON SnsInfo ( sourceType,type,userName)"
0x3f6d08: "CREATE INDEX IF NOT EXISTS snsMultiIndex3 ON SnsInfo ( userName,sourceType)"
```

存储类本体为 `Lcom/tencent/mm/plugin/sns/storage/f2;`，继承 `Lqf5/n0;`，持有 `d:Lcom/tencent/mm/plugin/sns/storage/p2;`。精确原生方法包括：

```text
f2.<init>(Lcom/tencent/mm/plugin/sns/storage/p2;)V   code 0x3f737c
f2.Q1(Ljava/lang/String;II)Landroid/database/Cursor;  code 0x3f51a4
f2.x3(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Landroid/database/Cursor;  code 0x3f55e8
f2.g5(Ljava/lang/String;)V  code 0x3f7644
f2.delete(J)Z  code 0x3f57f0
```

查询与改写锚点：

- 时间线位掩码：`Q1` 的 `0x3f51fe` 是 ` (sourceType & 2 != 0 ) `。
- 个人主页位掩码：`x3` 的 `0x3f5626` / `0x3f5652` 含 `sourceType & 128 != 0`、`SnsInfo.userName`。
- 原生 SQL 更新：`g5` 的 `0x3f7668` 是 `UPDATE SnsInfo SET sourceType = sourceType & `。

因此表名和 `2/128` 位掩码过滤有本版本依据。它们只证明目标 SQL/字段存在，不证明修改某个字段或 SQL 后 Flutter/原生每个页面都会显示同样结果。

评论序列化框架也已核到定义，而不仅是方法引用：`classes6.dex` 的 `Lcom/tencent/mm/protocal/protobuf/SnsObject;` 继承 `Lcom/tencent/mm/protobuf/f;`，实际 public 字段包括 `CommentCount:I`、`CommentUserList:LinkedList`、`CommentUserListCount:I`。其 `op(I[Ljava/lang/Object;)I` code=`0x5b680c`，在 `0x5b68cc/0x5b68d6/0x5b68e0` 读取三个字段，在 `0x5b7728/0x5b7738` 写回计数字段。基类位于 `classes11.dex`，有 `parseFrom([B)Lcom/tencent/mm/protobuf/f;`（code=`0x3de7cc`）与 `toByteArray()[B`（code=`0x3de6e4`）。这与现有 SNS 评论合并代码的对象/方法/计数字段目标相符；单条评论内容字段的选择及真实合并结果仍待设备样本。

### 4.2 数据库 wrapper 与 WCDB 英文 API

共享定位器的类级锚点 `MicroMsg.SqliteDB` 与 `sql is null ` 位于 `classes11.dex` 的 **`Lkh5/b0;`**，实现 `Lqf5/k0;`。tag 与 SQL 空值文本分布在同一类的不同方法，符合 ClassMatcher 类级合取规则。

wrapper 的实际方法名已混淆，均有真实 code_item：

```text
Lkh5/b0;->l(Ljava/lang/String;Ljava/lang/String;Landroid/content/ContentValues;)J   code 0x617288
Lkh5/b0;->m(Ljava/lang/String;Ljava/lang/String;Landroid/content/ContentValues;)J   code 0x6172a4
Lkh5/b0;->w(Ljava/lang/String;Ljava/lang/String;Landroid/content/ContentValues;)J   code 0x617360
Lkh5/b0;->q(Ljava/lang/String;Landroid/content/ContentValues;Ljava/lang/String;[Ljava/lang/String;)I   code 0x616e00
Lkh5/b0;->u(Ljava/lang/String;[Ljava/lang/String;)Landroid/database/Cursor;   code 0x615e60
```

SNS 的专用代理 `Lcom/tencent/mm/plugin/sns/storage/p2;` 持有 `a:Lqf5/k0;`，也定义 `l/m/w(...ContentValues):long`、`q(...ContentValues,String,String[]):int`、`u(String,String[]):Cursor`。这是与通用 wrapper 相同的接口形状，而非假定所有方法都叫英文 `insert/update/rawQuery`。

定向调用边进一步确认：`p2.q` 在 `0x4011b8` 调接口 `qf5.k0.q(...)`，`p2.u` 在 `0x400f80` 调 `qf5.k0.u(...)`；另一实现 `Lkh5/z;` 持有 `a:Lcom/tencent/wcdb/compat/SQLiteDatabase;`，其 `q(...)` 在 **`0x61d3dc`** 直接调用 compat `SQLiteDatabase.update(...)`。`kh5.b0.q` 则通过 `kh5.b0$$d.a()` 执行写入；`b0.u` 在 `0x615ecc` 调 `kh5.f.z(...)`。这些调用边说明存在多层委托，不能把某一 wrapper 直接等同所有数据库实现，也不能仅靠静态接口声明确定运行时的具体后端。

APK 内两套 WCDB 类都在 `classes11.dex`，以下方法均为 access=`0x1`（public 实例、非 native、非 abstract），`code_off` 非零：

| 类 | 方法 | code_off |
| --- | --- | --- |
| `com.tencent.wcdb.database.SQLiteDatabase` | `insert(String,String,ContentValues):long` | `0x52f370` |
| 同上 | `insertWithOnConflict(String,String,ContentValues,int):long` | `0x52f3dc` |
| 同上 | `replace(String,String,ContentValues):long` | `0x52f574` |
| 同上 | `replaceOrThrow(String,String,ContentValues):long` | `0x52f5dc` |
| 同上 | `update(String,ContentValues,String,String[]):int` | `0x52ee38` |
| 同上 | `updateWithOnConflict(String,ContentValues,String,String[],int):int` | `0x52ee60` |
| 同上 | `rawQuery(String,Object[]):com.tencent.wcdb.Cursor` | `0x52e5f8` |
| 同上 | `rawQueryWithFactory(CursorFactory,String,Object[],String):com.tencent.wcdb.Cursor` | `0x52e648` |
| `com.tencent.wcdb.compat.SQLiteDatabase` | `insert(String,String,ContentValues):long` | `0x51aaac` |
| 同上 | `insertWithOnConflict(String,String,ContentValues,int):long` | `0x51aafc` |
| 同上 | `replace(String,String,ContentValues):long` | `0x51aca0` |
| 同上 | `replaceOrThrow(String,String,ContentValues):long` | `0x51acd4` |
| 同上 | `update(String,ContentValues,String,String[]):int` | `0x51a818` |
| 同上 | `updateWithOnConflict(String,ContentValues,String,String[],int):int` | `0x51a840` |
| 同上 | `rawQuery(String,Object[]):android.database.Cursor` | `0x51a344` |

这些英文方法满足 [SNS Hook 的现有名称及返回类型过滤](<../app/src/main/java/h/Hchat/hooks/items/moments/SnsAntiRecallFeature.kt>)；系统 `android.database.sqlite.SQLiteDatabase` 则属于系统框架，不应把 APK 没有其 class_def 当成系统类缺失。

覆盖边界：SNS 功能当前只按英文名识别 wrapper 的写入/查询方法，因而无法仅靠 `kh5.b0` 的 `q/l/u` 混淆方法完成拦截，底层 WCDB 兜底路径必须在设备上确认。公共 [DB 监听器](<../app/src/main/java/h/Hchat/hooks/api/runtime/WeChatDatabaseListenerApi.java>) 另有按 wrapper 签名识别的逻辑，两者不能混写成同一安装结果。

此外，`f2.delete(J)` 在 **`0x3f585e`** 直接调用：

```text
Lcom/tencent/mm/plugin/sns/storage/p2;->delete(
  Ljava/lang/String;Ljava/lang/String;[Ljava/lang/String;
)I
```

同段的常量为 `SnsInfo` / `snsId=?`。这是实际物理删除路径；当前 SNS 功能不拦截名为 `delete` 的方法。

为区分用户自删、缓存清理与服务器变化，随后对 **17 个 DEX 的精确 `f2.delete(J)Z` 方法引用** 做显式 invoke 交叉引用，得到 6 个直接调用方法：

| caller（均为实际 DEX 描述符） | DEX / 调用指令 | 同方法中可见的业务语境 |
| --- | --- | --- |
| `Lcom/tencent/mm/plugin/sns/ui/wsfold/l0;->call(Ljava/lang/Object;)Ljava/lang/Object;` | `classes3.dex` / `0x3002c2` | `SnsWsFoldListDataSource$runGetDataCgi$2$1`、`object_list`、`delete snsinfo:`；比较列表与服务响应对象 ID |
| `Lcom/tencent/mm/plugin/sns/model/r2;->onGYNetEnd(IIILjava/lang/String;Lcom/tencent/mm/network/y0;[B)V` | `classes6.dex` / `0x397cc8` | `NetSceneSnsObjectOp`，含可见性变更、评论/点赞操作与删除分支 |
| `Lcom/tencent/mm/plugin/sns/model/s2;->onGYNetEnd(IIILjava/lang/String;Lcom/tencent/mm/network/y0;[B)V` | `classes6.dex` / `0x39c626` | `NetSceneSnsPost` 发布场景，含 `the item has delete` |
| `Lcom/tencent/mm/plugin/sns/ui/SnsCommentDetailUI$61$1;->onClick(Landroid/content/DialogInterface;I)V` | `classes6.dex` / `0x43f576` | 删除确认点击回调、`clickDelete`、按 localid 查找 snsinfo |
| `Lcom/tencent/mm/plugin/sns/ui/listener/w;->a(ZLjava/lang/String;)V` | `classes6.dex` / `0x510a90` | `TimelineClickListener$20$2`、`delete by server`、`delete video is fake video` |
| `Lcom/tencent/mm/plugin/sns/ui/SnsCommentDetailUI;->onSceneEnd(IILjava/lang/String;Lcom/tencent/mm/modelbase/m1;)V` | `classes6.dex` / `0x45146e` | `onSceneEnd from NetSceneSnsObjectDetial, respObject empty, snsId=`、`deleteSnsInfoCache`、`deleteFeedResource` |

这些上下文证明该 API 同时服务于交互删除、发布场景、列表/详情缓存整理等用途。详情接口返回空对象后的清理有静态依据，但这仍不等于已确认“他人实时撤回通知必经该分支”，也没有排除权限变化、内容不可见或其它空响应原因。本次证据不足以支持全局阻止 `delete`；保持现有功能范围，把真正的服务器撤回分支作为单独设备验证项。动态接口/回调分发、反射调用不在精确方法名显式 xref 的完备性范围内。

### 4.3 Flutter SNS 页面开关：三个零参 boolean 命中须消歧

精确相等字符串：`enableFlutterSNSPage` + `com.tencent.mm.plugin.sns.router.SnsRouter`。

同方法同时引用这两个字符串、且满足 `():boolean` 的方法有 **3 个**，全部位于 `classes6.dex`：

| 方法 | code_off | 两个字符串指令地址 | 判读 |
| --- | --- | --- | --- |
| `Lhi4/b;->c()Z` | `0x6d5dcc` | `0x6d5ddc / pc0`、`0x6d5de0 / pc2` | SnsRouter 本体方法：开头直接以该方法名/路由类标签计时 |
| `Lbk4/d;->f()Z` | `0x224254` | `0x224284 / pc16`、`0x224288 / pc18` | 开头是 `enableLikeCommentCount` / `ImproveSnsConfig`，含内联的 Flutter 判断 |
| `Lbk4/d;->i()Z` | `0x224438` | `0x224464 / pc14`、`0x224468 / pc16` | 开头是 `enableNewAlbumAndNewPreview` / `ImproveSnsConfig`，含内联的 Flutter 判断 |

此外还有列表处理、getView、Flutter 插件回调等不满足 `():boolean` 的宿主包含同一内联代码，均已按签名排除。原先仅按上述字符串和 `():boolean` 后取首个，无法证明拿到路由本体；方法顺序与字符串命中顺序不应成为语义判据。主侧同期已将当前 [SNS 定位](<../app/src/main/java/h/Hchat/hooks/items/moments/SnsAntiRecallFeature.kt>) 限定到已核实的 `hi4.b.c`，并验证缓存方法的 owner/name；这是本样本专用收敛，未在本文中扩展为跨版本混淆名结论。

`hi4.b.c` 的 access=`0x11`，即 public final **实例方法、非 static**；类持有 singleton 字段 `a:Lhi4/b;`（access=`0x19`）。即使准确 Hook 此路由方法，已内联到其它方法中的逻辑也不会自动被该 Hook 覆盖，强制旧版主页仍需页面跳转实测。

## 5. 设置页定位

### 5.1 明文框架类

| 完整类名 | class_def 所在 DEX | 直接父类 |
| --- | --- | --- |
| `com.tencent.mm.plugin.setting.ui.setting_new.MainSettingsUI` | `classes.dex` | `BaseSettingPrefUI` |
| `com.tencent.mm.plugin.setting.ui.setting_new.base.BaseSettingPrefUI` | `classes.dex` | `BaseSettingUI` |
| `com.tencent.mm.plugin.setting.ui.setting_new.base.BaseSettingUI` | `classes.dex` | `com.tencent.mm.plugin.mvvmbase.BaseMvvmActivity` |
| `com.tencent.mm.plugin.setting.ui.setting_new.settings.SettingGroupMain` | `classes.dex` | `ja4.e` |
| `com.tencent.mm.plugin.setting.ui.setting_new.settings.SettingGroupPersonalInfo` | `classes.dex` | `ja4.e` |
| `com.tencent.mm.plugin.setting.ui.setting_new.settings.SettingAdditionHeaderSearch` | `classes.dex` | `ja4.b` |
| `com.tencent.mm.plugin.setting.ui.setting_new.settings.SettingGroupAccountInfo` | `classes9.dex` | `ja4.e` |
| `com.tencent.mm.ui.base.preference.Preference` | `classes8.dex` | `java.lang.Object` |
| `com.tencent.mm.ui.base.preference.IconPreference` | `classes8.dex` | `Preference` |

旧名 `Lcom/tencent/mm/plugin/setting/ui/setting/SettingsUI;`：17 个 DEX 的 class_def 全量检查没有定义；现代框架已实际存在，应按现代分支理解这个样本。

### 5.2 混淆目标与方法

- **SettingItemClassesProvider**：`Lq34/f;`，`classes.dex`。构造 code=`0x508c58` 含精确 `Repairer_Setting`（指令 `0x509392`）；另有 `c()Ljava/util/Map;`，code=`0x508c40`，access=`0x1`，以及字段 `a:Map`。`Lla4/g;->b(AppCompatActivity):HashMap` 也用同字符串，但没有零参 Map 返回方法，不能因字符串相同误选。
- **SettingLocation**：`Lr94/u;`，`classes.dex`。`toString():String` code=`0x528024`，`0x528038`=`SettingLocation(parentGroup=`，`0x52804c`=`, frontItem=`；构造 `(<Class>,<Class>)V` code=`0x528074`，字段 `a/b:Class`。
- **基类链**：`SettingGroupAccountInfo → ja4.e → ja4.f → r94.i → ys3.a`；`ja4.e/f/r94.i` 均有 `(AppCompatActivity)` 构造。`ja4.f` 实现 `com.tencent.mm.plugin.newtips.model.a`；`r94.i` 定义 `M7():String`、`Q7():Class`、`X7():int`、`N7():r94.u` 等契约。按当前从已知账号项向上找、且允许继承契约的规则，首先满足条件的是 **`ja4.e`**；不要把“最基础契约类 r94.i”与定位器实际选择的组父类混为一谈。
- **账号项 key**：`SettingGroupAccountInfo.M7()Ljava/lang/String;`，code=`0x3d94f4`；`0x3d9504: const-string v0,"SettingGroup_Main_AccountInfo"`，`0x3d9508: return-object v0`。
- **账号项类型 1**：`SettingGroupAccountInfo.X7()I`，code=`0x3d9464`；`0x3d9474: 12 10`（`const/4 v0,1`），`0x3d9476: 0f 00`（`return v0`）。`P7()` 返回资源整数，不是这个返回 1 的方法。
- **排序位置**：`SettingGroupAccountInfo.N7()Lr94/u;` code=`0x3d9524`；以 `SettingGroupMain.class` 与 `SettingGroupPersonalInfo.class` 调 `r94.u.<init>(Class,Class)`（`0x3d9540`）。

### 5.3 加号菜单

真实 helper 为 **`Lcom/tencent/mm/ui/wg;`**，`classes11.dex`，继承 `com.tencent.mm.ui.tools.hd`。tag 在 `g/onItemClick/onSceneEnd` 中引用。字段与方法同时满足现有结构检查：

```text
s:Landroid/util/SparseArray;
t:Landroid/content/Context;
b()Landroid/widget/BaseAdapter;             code 0x4d04a0
onItemClick(Landroid/widget/AdapterView;Landroid/view/View;IJ)V
                                           code 0x4d0c18
```

该版本的 `com.tencent.mm.ui.rg` 只是 helper 内某字段的类型，不应沿用旧版本“rg 就是 helper”的硬编码结论。设置页入口展示、排序、点击代理与加号菜单点击均待设备确认。

## 6. 消息监听 API：AddMsg 与数据库路径

### 6.1 AddMsg 处理 owner

`classes11.dex` 的 `dkAddMsg` 方法内字符串定位到：

```text
Lcom/tencent/mm/plugin/messenger/foundation/a2;->b(
  Lcom/tencent/mm/modelbase/p0;Lpc5/p35;Ltn3/e5;
)Lcom/tencent/mm/modelbase/q0;
code_off 0x37fd74
```

`0x37fece` 引用完整日志 `dkAddMsg from:%s to:%s id:[%d,%d,%d] status:%d type:%d ... content:%s flag:%s`。

同一 owner 定义直接接收 PB 的方法：

```text
Lcom/tencent/mm/plugin/messenger/foundation/a2;->c(
  Lpc5/k4;Ljava/lang/Object;ILpc5/p35;Ltn3/e5;
)V
code_off 0x380cd8
```

其 `0x380d5e` 引用 `processAddMsg insert db error`。共享定位器先找 `dkAddMsg` owner，消息事件 API 再枚举该 owner 的方法并按参数结构识别 AddMsg；因而 `b` 的第一个参数是包装层，并不妨碍同 owner 内的 `c` 提供裸 PB Hook 点。另一个 `storage.f9.yb(e9):long` 也含 processAddMsg 日志，应按所属类/签名区分。

### 6.2 PB 结构

真实 PB 定义在 `classes8.dex`：`Lpc5/k4; extends Lcom/tencent/mm/protobuf/f;`，有 `<init>()V` 及 `op(I[Ljava/lang/Object;)I`（code=`0x6db714`）。相关字段：

| 语义 | 字段描述符 |
| --- | --- |
| FromUserName | `e:Lpc5/q16;` |
| ToUserName | `f:Lpc5/q16;` |
| MsgType | `g:I` |
| Content | `h:Lpc5/q16;` |
| CreateTime | `o:I` |
| MsgSource | `p:Ljava/lang/String;` |
| MsgSvrId | `r:J` |

这些定义与 [公共 API 文档中的现代 AddMsg 布局](<WECHAT_APIS.md>) 相符。时间、服务器 ID 及类型的完整字段语义应结合 PB 序列化标签与调用方检查；设备事件是否派发一次、是否有历史补偿/重复进入仍不是字段定义能够证明的。

### 6.3 DB 补偿入口

共享 wrapper 为第 4.2 节的 `kh5.b0`，其 `l/m/w` 的 `(String,String,ContentValues):long` 与 `q` 的 `(String,ContentValues,String,String[]):int` 满足当前公共 DB 监听器的混淆方法识别规则。两套 WCDB 英文 API 也有真实实现。以上足以证明 Hook 候选存在；`isOperational()` 要求真实 wrapper 插入方法成功安装，仍需要运行日志或自检结果，不能仅靠底层 Hook 数目推断。

## 7. 音乐卡片及 raw AppMsg

### 7.1 原生 SDK 对象和高层发送

`classes12.dex` 实际定义：

```text
Lcom/tencent/mm/opensdk/modelmsg/WXMediaMessage;
Lcom/tencent/mm/opensdk/modelmsg/WXMusicObject;
Lcom/tencent/mm/opensdk/modelmsg/WXMusicVideoObject;
```

`WXMusicObject` 的 `musicUrl/musicDataUrl/musicLowBandUrl/musicLowBandDataUrl/songAlbumUrl/songLyric:String` 均为 public 字段；`WXMusicVideoObject` 的 `musicUrl/musicDataUrl/singerName/songLyric/albumName:String`、`duration:int` 等字段存在。`type()` 的字节码分别返回 `3` 与 `76`。两者都有无参构造、`checkArgs()`、`serialize(Bundle)` 和 `unserialize(Bundle)`；歌词/专辑字段不是从其它版本猜出的名称。

AppMsgLogic 的本版本 owner 为 `Lcom/tencent/mm/pluginsdk/model/app/k0;`。`H(...)`（code=`0x3dccd4`）在 `0x3dcd4a` 引用 `summerbig content url:`、在 `0x3dcdf4` 引用 `MicroMsg.AppMsgLogic`。同 owner 的实际高层六参入口为：

```text
Lcom/tencent/mm/pluginsdk/model/app/k0;->D(
  Lcom/tencent/mm/opensdk/modelmsg/WXMediaMessage;
  Ljava/lang/String;
  Ljava/lang/String;
  Ljava/lang/String;
  I
  Ljava/lang/String;
)I
```

access=`0x9`（public static），code=`0x3dcbcc`。因此 [媒体卡片 API](<../app/src/main/java/h/Hchat/hooks/api/media/WeChatFileApi.java>) 使用微信自己的 SDK 对象并复用六参发送入口有本版本定义依据；普通音乐卡片无须为了版本号而换成未验证的业务 NetScene。

### 7.2 type-76 音乐视频封面 URL 元数据

8.0.78 样本 `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba` 中，`WXMusicVideoObject` 含公开 `hdAlbumThumbFilePath` 与 `hdAlbumThumbFileHash` 字段；type-76 SDK 序列化会把路径及 hash 写入 Bundle，AppMsgLogic 构造 type-76 消息时从该路径读取文件作为 `WXMediaMessage.thumbData`。这是卡片缩略图/媒体封面准备路径，并不等于音乐播放页使用的专辑 URL。

同一 AppMsgLogic type-76 分支构造音乐元数据对象时，album URL 从额外 AppInfo 参数的 `c:String` 读取并赋给音乐元数据对象 `songAlbumUrl`；type-3 分支则直接从 `WXMusicObject.songAlbumUrl` 读取。该元数据对象的序列化会写出外层 `<songalbumurl>`，播放器音乐存储/图片加载使用 `songAlbumUrl`。因此发送 type-76 时仅提供 `thumbData` 不会补上 `songalbumurl`，可导致外层卡片封面存在而内页专辑图缺失。

项目在 type-76 入口用独立 `shareMusicVideoWithAlbumUrl(...)` 传递同一个歌曲封面或用户选择的头像 URL，并通过已验证的 AppMsgLogic 带 AppInfo 重载填入 `AppInfo.c`；动态匹配以真实方法参数描述符、顺序和返回类型为锚点，不硬编码混淆方法名。此静态证据只覆盖上述特定 APK 样本；8.0.80 的独立确认见 [WECHAT_8080_EVIDENCE.md](WECHAT_8080_EVIDENCE.md#7-type-76-音乐视频封面-url-元数据)。静态 DEX 路径不等同于所有主题、缓存状态下的设备视觉验收。

### 7.3 raw XML/AppMsg 锚点的 13 参数方法

完整实际描述符：

```text
Lcom/tencent/mm/pluginsdk/model/app/k0;->M(
  Ldx0/r;
  Ljava/lang/String;
  Ljava/lang/String;
  Ljava/lang/String;
  Ljava/lang/String;
  [B
  Ljava/lang/String;
  Ljava/lang/String;
  Ljava/lang/String;
  Lcom/tencent/mm/plugin/msg/MsgIdTalker;
  Z
  Ljava/lang/String;
  Ljava/lang/String;
)Landroid/util/Pair;
```

- `classes12.dex`，access=`0x9`，code_off=`0x3da384`，registers=`42`，ins=`13`，参数区寄存器为 `v29..v41`。
- `0x3da3bc / pc20`：`const-string/jumbo` 引用 `summerbig sendAppMsg attachFilePath[%s], content[%s]`。
- 第 0 参数 `Ldx0/r;` 同 APK 中有 public static final `v(Ljava/lang/String;)Ldx0/r;`（code=`0x5625c0`），满足原生 AppMessage parser 结构。
- 旧的 12 参数 `k0.L(...,MsgIdTalker,boolean,String):Pair` 仍有定义，code=`0x3da33c`，但日志锚点在 13 参数 `M` 内。仅保留 10/12 参数形状而继续用该日志锚点，将错过本样本实际命中方法。
- 主侧同期已将 [共享定位器](<../app/src/main/java/h/Hchat/dexkit/DexFinder.java>) 的该方法过滤按本样本改为 13 参数和精确 `MsgIdTalker` 类型；本文子任务仅提供证据，未执行该源码修改或构建验证。

**尾参的原生默认值是 `null`，有委托调用字节码，不是猜测空字符串：**

```text
classes12.dex, k0.L(...12 params...)
code_off=0x3da33c, registers=25, ins=12

0x3da34c: 12 0c                 const/4 v12, 0
... 原 12 参数依次复制到 v0..v11 ...
0x3da378: 77 0d fe 48 00 00     invoke-static/range {v0..v12}, k0.M(...13 params...)
0x3da37e: 0c 00                 move-result-object v0
0x3da380: 11 00                 return-object v0
```

第 13 个参数是引用类型 `String`，这里 `const/4 0` 在调用位置表示 `null`。另一个实际调用点 `Lqs5/v5;->dj(...)V` 在 `0x7ee0c4` 把自己的最后一个 String 参数 `v25` 移到 `v12`，`0x7ee0c8` 调用 `M`，说明它确实是可选附加字符串，而非无意义填充参数。

**尾参语义可进一步限定为消息 source 字符串覆盖值**，不是猜测“session”或歌词参数：

1. `M` 的 `v41` 是第 13 个参数，在 `0x3da426` 传给 `s0` 构造尾参。
2. `0x3da5ee` 调 `y8.J0(v41)`；该方法定义在 `classes11.dex`，code=`0x3f680c`，原始码先 `if-eqz`，再读 `String.length()`，为空或长度 0 返回 true。
3. 为空时 `0x3da60e` 调 `Lv51/j1;->bj(Lcom/tencent/mm/storage/e9;)Ljava/lang/String;` 获取默认值；其定义 code=`0x7ea0cc`，在 `0x7ea0e8` 继续委托 `Lvu1/u0;->a(e9):String`。
4. 非空时 `0x3da618` 直接取 `v41`；随后 `0x3da628` 调 `e9.r3(String)`。
5. `e9.r3` 定义在 `classes11.dex`，code=`0x4026f8`，`0x402708` 的 `iput-object` 直接写 **`Lim/c8;->G:Ljava/lang/String;`**。这与项目现有 MsgInfo `G` / `<msgsource>` 文档语义一致。

所以采用第 12 参数委托入口的原生行为时，末尾应传 `null`，让微信生成 source；无需把它填成歌词、收件人或自造标记。

### 7.4 MsgIdTalker 构造

`classes4.dex` 的真实定义：

```text
Lcom/tencent/mm/plugin/msg/MsgIdTalker;-><init>(JLjava/lang/String;)V
access=0x10001, code_off=0x3fd6e0
```

构造内把 long 写入 `d:J`，String 写入 `e:Ljava/lang/String;`；`a()Ljava/lang/String;` 是其字符串访问方法。对象应按此签名构造，不能用其它 msgId 包装类替代。

## 8. 语音发送 API 精确目标

以下均位于 `classes12.dex`：

| 用途 | 实际描述符 | code_off / 证据 |
| --- | --- | --- |
| 开始语音记录 | `Lv61/d1;->h(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;` | `0x8c2aa0`；public static；`startRecord insert voicestg success` 在 `0x8c2b2a / pc61` |
| 语音路径 | `Lpv/p0;->ej(Lou5/x;Ljava/lang/String;Z)Ljava/lang/String;` | `0x7b8c4c`；public final 实例方法；含 `getAmrFullPath cost:` |
| 原生消息路径 | `Lwb0/b;->Dj(Lcom/tencent/mm/storage/e9;Ljava/lang/String;Z)Ljava/lang/String;` | `0x8e62f8`；含 `[f11]getVoiceFullPath, businessType: ` |
| 结束语音记录 | `Lv61/d1;->u(Ljava/lang/String;IILcom/tencent/mm/storage/e9;Ljava/lang/String;)Z` | `0x8c241c`；public static，符合 5 参数结束记录形状 |
| voiceinfo 存储查询 | `Lv61/m1;->n1(Ljava/lang/String;)Lv61/c1;` | `0x8c5c7c`；非 static；含 `voiceinfo WHERE FileName= ?` |
| 同类另一存储查询 | `Lv61/m1;->t1(Ljava/lang/String;)Lv61/c1;` | `0x8c5cd0`；非 static；也含该 SQL 锚点 |
| 对外查询包装 | `Lv61/d1;->k(Ljava/lang/String;)Lv61/c1;` | `0x8c38ec`；public static；`0x8c3904` 调 `m1.n1`，满足唯一 static 同返回类 wrapper 判据 |
| 上传场景类 | `Lv61/o;` | `doScene` code=`0x8c66a4`；引用精确 `/cgi-bin/micromsg-bin/uploadvoice` |
| 普通上传构造 | `Lv61/o;-><init>(Ljava/lang/String;I)V` | `0x8c76dc`，public |
| CDN 上传构造 | `Lv61/o;-><init>(Ljava/lang/String;Z)V` | `0x8c76bc`，public |

注意同一 URI 子串还能命中 `uploadvoicefortrans`、`uploadvoicerecognize` 及非上传场景宿主。必须结合精确 URI/类构造签名做二次校验；上表的 `v61.o` 同时具有两个目标构造，不能把语音转写类当发送场景。

`pv.p0.ej` 是 **实例 3 参数** 形状，首参为 `ou5.x` 资源键，不是旧版静态 `(String,boolean)`；当前共享定位器和语音 API 已有这类分支，仍需确认运行时服务实例、资源键、文件写入与结束录制结果。

## 9. 设备验证清单与结论边界

本文已完成的是 APK 身份、17 DEX 定义、字符串指令、静态调用边和关键委托参数验证。以下均保留为设备验证项：

1. 聊天防撤回：私聊/群聊，自己/他人，文本/图片/语音/视频，开关前后，撤回提示与被撤内容一致；热启动与缓存命中后的 Hook 不重复安装。
2. SNS：他人删除动态、自己删除、评论删除与点赞变化；原生/Flutter 时间线、个人主页；`sourceType=0` 更新与物理 `delete` 分支分别验证；恢复评论后 `attrBuf` 可解析且计数一致。
3. 设置：现代设置页首次进入即可展示；账号信息前后顺序正常；加号菜单及长按入口点击正确；重进设置页无重复项。
4. 消息监听：新接收只触发一次；手动发送、模块发送、分表写入和半成品记录更新的补偿去重正常；启动期间历史记录不误当新消息。
5. 音乐：type=3 与 type=76 原生 SDK 对象、歌词、专辑图、缩略图、后台发送；观察真实消息状态及接收端展示，区分入队成功与最终发送成功。
6. raw XML：13 参反射安装、`MsgIdTalker` 构造、尾参 `null` 默认语义、原生解析及 AppMsg 入库/上传结果。
7. 语音：普通/CDN 上传构造选择、原生 fileName/path、文件格式、时长边界、群聊/私聊、上传完成及接收端播放。

未提供的其它版本 APK 没有在本次横向复核；本文不能替代 8.0.49/58/66/68/72/74/76/77 或 8.0.80 的独立证据。

## 10. 复现材料与精查补充

逆向辅助脚本与完整结果保存于项目工作树之外：

- [低内存逐 DEX 分析脚本](</root/workspace/reverse8078/analyze.py>)。
- [完整结构化证据](</root/workspace/reverse8078/evidence.json>)、[可读定位清单](</root/workspace/reverse8078/evidence.txt>)。
- [寄存器及调用点精查脚本](</root/workspace/reverse8078/refine.py>)、[精查结构化结果](</root/workspace/reverse8078/refine.json>)、[精查指令文本](</root/workspace/reverse8078/refine.txt>)。
- [框架与字段精查脚本](</root/workspace/reverse8078/trace.py>)、[精查结果](</root/workspace/reverse8078/trace.json>)、[可读委托与字段证据](</root/workspace/reverse8078/trace.txt>)：36 个定向方法。
- [SNS 物理删除交叉引用脚本](</root/workspace/reverse8078/xref_delete.py>)、[结构化调用记录](</root/workspace/reverse8078/xref_delete.json>)、[可读 caller 证据](</root/workspace/reverse8078/xref_delete.txt>)：6 个显式直接调用方法。
- [aapt 身份输出](</root/workspace/reverse8078/aapt_badging.txt>)。

扫描过程按单个 DEX 读取字符串池和表结构，再逐方法按真实指令宽度扫描 code_item，处理 packed/sparse switch 与 array-data payload，显式支持 jumbo 字符串。每次只驻留一个 DEX，未运行全 APK AnalyzeAPK。首轮为 17 DEX、186 个锚点方法记录、162 个相关类记录、解析错误 0；随后补充定向类和参数流。

主侧执行命令：

```sh
python3 /root/workspace/reverse8078/analyze.py
python3 /root/workspace/reverse8078/refine.py
python3 /root/workspace/reverse8078/trace.py
python3 /root/workspace/reverse8078/xref_delete.py

env ANDROID_DATA=/data ANDROID_ROOT=/system \
  /root/workspace/toolchain/arm64/build-tools/aapt dump badging \
  '/sdcard/Download/wx8.0.78/微信_8.0.78.apk'
```

### 附录：17 个 DEX 的 SHA-256

| DEX | SHA-256 |
| --- | --- |
| classes.dex | `f7794d11eddc225135544e0963e0ae385ba52d8e0e77bd9851ea9b142d50a269` |
| classes2.dex | `947089d2cf70ffabe9f94bab1c29dfe3806303c4ce867c96f745f81f879ed357` |
| classes3.dex | `92889d755d8ec75da27657ade50bf0a7bd9dc75e10e5786c6b9f799de7aeb7ea` |
| classes4.dex | `7f35fd044aacab6eddb7cab2a0fd04a98c8af4907ec827b324ca149a139ff70d` |
| classes5.dex | `6395a6719da10ed8145ce330a3cdd66b4842e9b3e15233cbe47d6f551e60cdb3` |
| classes6.dex | `e9a547606fdc471cb73dc2e33697e6be20488a677af99e8a3dfe7a3f1bb988bf` |
| classes7.dex | `760ccf4e551627250b048a87fb808f1be0c1af4dda92c2180177a08bf5802879` |
| classes8.dex | `3cac020aa6023c113acc6c0b8d6b916e1b2773534696228d7b9a9a9a657d74f4` |
| classes9.dex | `680b19e3ff868cd97db283a41b63538b0aa24173363bdd002eec6fa66ca27ffb` |
| classes10.dex | `81159c39bf58dec7af999e73765848b5f964148b0f5ab0b483566f4784e155b5` |
| classes11.dex | `25e427d13ba8917bf1a523f1289fbc9f6f0ecf77b470306eace2c36926ebd7e8` |
| classes12.dex | `718d9c9bba0ed0fad76ae8bcc35e4fd283c39a5dd7de4f3b5610e4306a8e3fcb` |
| classes13.dex | `7089c29233ade33ec65b82e3d9384ad2cb66920f30b497937896ad7c4296a963` |
| classes14.dex | `7493167456db8f4560724fe7f8d9050d019d53b6cb105cfb6839e8e27088e225` |
| classes15.dex | `bee141e07b9cc3ddd77c081d9ca7425156f7b5d66aa085d0d7f6eddde1ca5bd5` |
| classes16.dex | `464dd9fdaae5d3c1712566d0ccf7f052128a467a453db12cc020c27d2262c7c3` |
| classes17.dex | `7f2767e8b7b50eff1af7cff9a2d06f77be5f88b0f253e8d4a0f9351d64f839c3` |
