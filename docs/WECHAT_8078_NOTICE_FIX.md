# 微信 8.0.78 撤回提示缺失：本地系统消息链证据

## 1. 样本、问题与结论

分析时间：2026-11-27。样本为 `com.tencent.mm` / `8.0.78` / `versionCode=3180` / `arm64-v8a`，APK SHA-256：

```text
41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba
```

与 [8.0.78 总体静态证据](<WECHAT_8078_EVIDENCE.md>) 使用同一只读 APK。本轮仅新增本证据文档与项目外分析脚本；本子任务未修改 app 源码/build，未读取实际聊天数据库。

用户症状：开启“显示撤回提示”后原消息得到保留，但下方提示文案缺失。结合修复前源码与此 APK，可证明以下具体失配：

1. **插入方法硬查 `x` 失配**：全 17 DEX 的实际静态 `(storage对象):long` 定义只有 3 个候选，均不叫 `x`。真正的 `MsgInfoStorageLogic` 静态插入 helper 是 **`b41.aa.y(e9):long`**。
2. **时间 Hook 被错误插入定位连带阻断**：原生系统消息使用 **`b41.aa.n(String,long):long`**；旧代码只有找到 static 插入 helper 后才从该 owner 找时间方法。旧 `x` 查询落空时，At 路径的 `installCreateTimeHook()` 会先失败返回，尚未调用已经定位到的系统消息包装器。
3. **fallback setter 存在确定的错误语义**：用于 talker 的 `i1(String)` 实际写 `field_historyId`；用于 content 的 `Y0(String)` 实际写 `field_bizClientMsgId`。反射调用成功即短路，使后续正确字段兜底也被跳过。真实 content setter 是 **`b1(String)`**。
4. **全局快照状态掩盖局部缺项**：修复前 `resolveLocalMessageApi()` 先按 `ensureSnapshotLoaded()` 返回；`resolvedAll=true` 或成功加载的快照，并不代表本地插入和时间方法已经解析。
5. **提示定位原消息时混用 ID**：原生撤回入口 `b41.t.c` 的 long 来自 XML **`newmsgid`**，用于按 talker / server ID 查原消息；不是本地 `msgId`。外层 AddMsg 的 `r` 是撤回命令自己的 server ID，另属一个命名空间。

上述是可复现的静态契约失配，并非对反馈设备已执行分支的运行断言。主侧负责实际代码修复、编译和设备回归；本文给出精确绑定与验证依据。

## 2. 检查的项目实现

- [本地消息 API](<../app/src/main/java/h/Hchat/hooks/api/message/WeChatLocalMessageApi.kt>)：`ensureReady`、`insertSystemMessageAt`、`installCreateTimeHook`、系统包装器调用与 setter fallback。
- [共享定位器](<../app/src/main/java/h/Hchat/dexkit/DexFinder.java>)：`resolveLocalMessageApiBySignature`、`resolveLocalSystemMessageMethod`、时间方法解析及缓存快照。
- [防撤回](<../app/src/main/java/h/Hchat/hooks/items/antirecall/AntiRecallFeature.kt>)：提示插入、原消息与时间解析。
- [反射封装](<../app/src/main/java/h/Hchat/utils/KavaReflector.kt>)：`invoke`、`invokeOrThrow`、`invokeSuccessfully` 的不同成功语义。

本节描述的是本轮开始时读到的修复前行为；主侧同期修改不属于本证据子任务的写入范围。

## 3. 四个系统消息字符串：唯一实际方法

### 3.1 确切描述符与属性

四字符串在同一方法内全部命中，唯一结果：

```text
DEX: classes3.dex
Lxw3/l;->a(
  Ljava/lang/String;
  Ljava/lang/String;
  Ljava/lang/String;
)V

class access = 0x11, implements Ltn3/w4;
method access = 0x11 = public final，实例方法，非 static / native
code_off = 0x871660
registers = 10, ins = 4
参数寄存器：v6=this, v7=talker, v8=content, v9=另一个名字替换参数
```

| 方法内锚点 | 指令地址 | pc |
| --- | --- | --- |
| `will insert sysmsg from:` | `0x871674` | 2 |
| `content null, cannot to insert sysmsg!` | `0x8716d6` | 51 |
| `failed to insert sysmsg` | `0x87177e` | 135 |
| `sysmsg inserted: ` | `0x87178e` | 143 |
| `MicroMsg.PocketMoneyNewXMLListener` | `0x87168c` | 14 |

四字符串与现有 `void(String,String,String)`、非 static 过滤吻合，**此包装器定位本身没有失配**。class_data 实际只声明 `a/b/j0` 三个方法，未声明 `<init>` 或字段，因而不能假定普通无参构造器存在。为插入提示而绕行任意服务查找/Unsafe 实例化也不是该 APK 中原生存储链所要求的步骤。

### 3.2 包装器的原生消息构造与插入顺序

关键调用及参数均来自寄存器/常量指令：

```text
0x8716f6: gp0.j1.v(tn3.c4.class)
0x871702: check-cast com.tencent.mm.plugin.messenger.foundation.h2
0x871706: h2.lj() -> com.tencent.mm.storage.f9
0x87170e: new-instance com.tencent.mm.storage.e9
0x871712: e9.<init>()
0x871718: im.c8.k1(0)                 // isSend=0
0x87171e: im.c8.u1(talker)            // talker
0x871724: const/4 v2,6
0x871726: e9.t1(6)                    // status=6
0x87172c: e9.b1(content)              // content
0x871732: System.currentTimeMillis()
0x87173a: const-wide/16 1000
0x87173e: div-long/2addr              // 毫秒转秒
0x871740: b41.aa.n(talker,seconds) -> long
0x871748: im.c8.e1(result)            // createTime，存储毫秒值
0x87174e: const/16 10000
0x871752: im.c8.setType(10000)
0x871758: im.c8.r0() -> int           // 当前 flag
0x871760: de 07 07 08                // or-int/lit8 v7,v7,8
0x871764: im.c8.f1(flag | 8)
0x87176a: f9.yb(msg) -> long
```

**原生状态是 `6`，flag 增量是 `8`（`0x8`），不是 status=3 或 flag=0x800。** `f9.yb` 返回值 `<=0` 才记录失败日志，正值写进 `sysmsg inserted` 日志。

包装器在构造前依次调用 `xw3.l.b(content,talker)` 和 `b(result,第三个String)`。`b` 只在第二参数非空时将 `$用户名$` 替换为 `wallet_core.ui.r1.z(username)` 的显示名；普通防撤回文案无需因此伪造业务 XML。

### 3.3 直接调用此 void 包装器的反馈边界

修复前 API 使用 `KavaReflector.invoke(method,owner,...)` 后无条件返回 `1L`。但此 `invoke` 捕获反射异常并返回 null，而正常调用 void 方法也返回 null，因此两者无法区分。原生包装器内部插入失败本身也只是记录日志后 return-void。

故 `1L` 只是封装层哨兵值，既不是原生消息 ID，也不证明插入成功。选用返回真实 long 的原生 helper/storage 方法，可消除此观测盲区。

## 4. 精确插入入口、时间方法与通知

### 4.1 全 APK static(storage):long 候选

这是按实际声明的 static 访问标志、精确单参数及返回类型枚举，不是按字符串池中方法名计数：

| 实际描述符 | DEX / code_off | 语义 |
| --- | --- | --- |
| `Lb41/aa;->y(Lcom/tencent/mm/storage/e9;)J` | `classes11.dex` / `0x1eed30` | MsgInfoStorageLogic 插入 helper，末尾调用 `f9.yb` |
| `Lnh5/f0;->a(Lcom/tencent/mm/storage/e9;)J` | `classes11.dex` / `0x687f24` | 解析消息 XML、读取内部 long 字段；不是消息插入 |
| `Lcom/tencent/mm/ui/chatting/component/z4;->h(Lcom/tencent/mm/storage/e9;)J` | `classes12.dex` / `0x448c24` | 创建 `z4$$c` 并委托 `z4.i(Object,Function):long`；不能仅凭签名当作根插入 |

**3 个候选的 `name_x` 全为 false。** 原定位器 `name("x") + long + 1param` 再按 `com.tencent.mm.storage.*` 参数过滤，在这个样本中没有目标。

### 4.2 `b41.aa.y` 的完整副作用边界

```text
Lb41/aa;->y(Lcom/tencent/mm/storage/e9;)J
access=0x9 = public static
code_off=0x1eed30, registers=5, ins=1
```

- `0x1eed54` 通过 `h2.cj()` 获取联系人存储；`0x1eed66` 按 `msg.N0()` 与 true 调 `storage.j4.n(String,boolean)`。
- 联系人缺失/特定无记录分支会构造 `storage.y3(talker)`、`setType(2)`，派发 `MsgInsertWithNewContactEvent`，并在 `0x1eedc6` 调 `storage.j4.h0(y3)` 保存。
- `0x1eeddc` 调 `h2.lj()` 得到 `f9`。
- **`0x1eede4`：`f9.yb(msg)`**；`0x1eedec` 返回其 long 结果。

此方法没有调用 `e1`、`n`、`setType` 或 `f1` 去重写传入消息的 createTime/type/flag；不能把联系人对象的 `setType(2)` 误读为消息对象的 setType。

需要与 PocketMoney 的已证实源链保持完全一致时，直接通过原生 service 获取 `h2.lj()` 后调用 `f9.yb` 可避免 helper 的额外联系人初始化。采用 `aa.y` 时也应记录其联系人副作用，而不是声称只是纯函数转发。

### 4.3 真正存储插入与通知链

```text
Lcom/tencent/mm/storage/f9;->yb(Lcom/tencent/mm/storage/e9;)J
  access=0x1，public 实例方法
  classes11.dex，code_off=0x40d7b0
  0x40d7c2: f9.Bb(msg,false)

Lcom/tencent/mm/storage/f9;->Bb(Lcom/tencent/mm/storage/e9;Z)J
  access=0x1，code_off=0x40c210
```

`Bb` 有实际消息转换、入库、分表/ORM 分支与回调，不是直接 SQL 的薄壳：

- `0x40c4cc` / `0x40c548` / `0x40c58e` 调 `e9.convertTo()`。
- 数据库分支包括 `0x40c55e` 调 `qf5.k0.w(String,String,ContentValues):long`，`0x40c5a4` 调 `qf5.k0.l(...)`；另有 `0x40c584` 调 `dx0.b3.p1(db,table,msg)` 的 ORM 分支。
- 正常即时通知分支在 `0x40c858` 创建 `vn3.l0`，`0x40c864` 传入事件名 **`insert`**，构造参数携带 talker 与消息对象。
- **`0x40c898` 调 `Lqf5/s0;->doNotify()V`**，**`0x40c89e` 调 `f9.Z0(Lvn3/l0;)V`**。
- 存在批量分支，将同会话消息先合入 `f9.v:Map`，再由原生事务/刷新逻辑处理。不能把当前分支中没有即时 doNotify 误判成所有路径都漏通知。
- `0x40c8a8` 读取消息实际本地 msgId 作为成功结果；失败分支记录 `insert failed svrid:%d ret:%d` 等日志。

这条链已经保留微信自己的消息存储通知；不需要为了提示展示另造无锚点的全局 doNotify 调用。本文的“原生”表示微信自身实现，`yb/Bb/doNotify` 都有 Java/Dalvik code_item，不是 `native` 修饰方法。

### 4.4 默认时间生成器

```text
Lb41/aa;->n(Ljava/lang/String;J)J
classes11.dex，access=0x9，code_off=0x1eeabc
registers=10，ins=3
```

原生系统包装器已明确传 `currentTimeMillis()/1000`，该方法返回用于 `field_createTime` 的毫秒排序时间。主体逻辑的指令依据：

1. `0x1eeaf8` 调 `f9.G7(talker)` 获取会话末条消息；`0x1eeb04` 调 `e9.L1()` 取原始存储 createTime，`0x1eeb0c` 加 1。
2. `0x1eeb28` 常量 1000，`0x1eeb2c` 将输入 seconds 乘 1000；在 last+1 与输入毫秒值之间选择较大者。
3. 若 `aa.b:Map` 中该 talker 的上次接收时间与本次选择值相同，在 `0x1eeb72` 加 1 避免碰撞。
4. `0x1eeba4` 保存该 talker 的新时间，`0x1eebaa` 返回 long。

因此默认时间路径应继续调用 `n(talker,seconds)`；明确“插在已匹配原消息后 1ms”的 At 路径可直接将目标**毫秒**值交给 `e1(long)`，不需要再把它交给默认时间助手，也不必通过 ThreadLocal 临时 Hook 修改微信的全局时间方法。

## 5. MsgInfo 字段、setter、getter 与 dirty 标记

### 5.1 真实继承链

```text
com.tencent.mm.storage.e9
  -> dx0.p3
  -> im.c8
  -> qf5.f0
  -> java.lang.Object
```

`e9` 的无参构造定义在 `classes11.dex`，code=`0x401c6c`；另有 `(String)` 构造 code=`0x401cac`。字段由 `im.c8` 声明，实际参数 setter 显式置 dirty 标记，供 `convertTo()` 决定是否输出列。

### 5.2 逐字段绑定表

以下基类 setter 均在 `classes11.dex`，access=`0x1`：

| 语义 | 实际方法 | 写字段指令地址 | dirty 标记 |
| --- | --- | --- | --- |
| isSend | `Lim/c8;->k1(I)V` | `0x5daef8` → `field_isSend:I` | `h=true` |
| talker | `Lim/c8;->u1(Ljava/lang/String;)V` | `0x5db2b8` → `field_talker:String` | `n=true` |
| content | `Lim/c8;->b1(Ljava/lang/String;)V` | `0x5da3a8` → `field_content:String` | `o=true` |
| createTime | `Lim/c8;->e1(J)V` | `0x5dae88` → `field_createTime:J` | `m=true` |
| status | `Lim/c8;->t1(I)V` | `0x5db29c` → `field_status:I` | `g=true` |
| type | `Lim/c8;->setType(I)V` | `0x5db280` → `field_type:I` | `f=true` |
| flag | `Lim/c8;->f1(I)V` | `0x5daea4` → `field_flag:I` | `z=true` |
| msgId | `Lim/c8;->setMsgId(J)V` | `0x5db264` → `field_msgId:J` | `d=true` |
| msgSvrId | `Lim/c8;->q1(J)V` | `0x5db210` → `field_msgSvrId:J` | `e=true` |

原生调用的是 `e9.b1`（code=`0x401e1c`），其末尾 `0x402256` `invoke-super` 到 `im.c8.b1`；`e9.t1`（code=`0x402738`）从 `0x402748` 先 `invoke-super` 到 `im.c8.t1`。通过实际消息对象调用这两个已验证名字可保留派生层处理，不宜把所有 setter 都替换成裸字段写入。

### 5.3 修复前 fallback 中可复现的错配

```text
Lim/c8;->i1(Ljava/lang/String;)V
  0x5daec0: iput-object -> field_historyId:String
  不是 talker setter

Lim/c8;->Y0(Ljava/lang/String;)V
  0x5da370: iput-object -> field_bizClientMsgId:String
  不是 content setter
```

`e9.i1` 直接 invoke-super 到前者；`e9.Y0` 最终也走同语义。修复前 `callStringSetter(msg,talker,"i1",...)` 与 `callStringSetter(msg,content,"J0","Y0",...)` 会在错误方法成功返回后短路。特别是 content 候选中没有真正的 `b1`，不是单纯“换个顺序总会碰到正确方法”。

应使用本版本确证的 setter/严格字段契约，而不是把“同参数类型、名字在候选表里”当成语义验证。

### 5.4 `convertTo()` 证明 dirty 标记影响写入

`Lim/c8;->convertTo()Landroid/content/ContentValues;`，code=`0x5d912c`，其中：

| 条件字段 | 实际读取值 | 输出列常量地址 |
| --- | --- | --- |
| `f` | `field_type` | `0x5d92c6` → `type` |
| `g` | `field_status` | `0x5d92e6` → `status` |
| `h` | `field_isSend` | `0x5d9306` → `isSend` |
| `m` | `field_createTime` | `0x5d9342` → `createTime` |
| `n` | `field_talker` | `0x5d9354` → `talker` |
| `o` | `field_content` | `0x5d937c` → `content` |
| `z` | `field_flag` | `0x5d94ce` → `flag` |

`e9.convertTo()`（code=`0x3ffd2c`）在 `0x3ffd4a` 调基类实现。因而仅写 `field_content/field_talker` 而不处理相应 dirty 状态，不等价于调用原生 setter；本版本原生链已经给出正确设置方式。

### 5.5 getter 与显示时间、存储时间的区别

- `im.c8.getMsgId()` code=`0x5d9c98`，直接读 `field_msgId`。
- `im.c8.getCreateTime()` code=`0x5d9c80`，直接读 `field_createTime`。
- `im.c8.getType()` code=`0x5d98d4`，直接读 `field_type`；`e9.getType()` 是相应的 super 转发。
- **`e9.L1()`** code=`0x401b5c`，`0x401b6c` 直接调基类 `getCreateTime()`，提供原始存储排序时间。
- **`e9.getCreateTime()` 并非始终等于原始列**：code=`0x401b78`，会检查 `G` 中 `<share_msg>`，读取 `.msgsource.share_msg.createtime` 并乘 1000，存在时优先返回这个时间，最后才回退 super（`0x401c32`）。

因此“原消息下方”的位置计算应使用**身份已匹配原消息的原始 createTime 列/字段或 `L1()`**，而不是不加区分地使用分享消息展示时间。

## 6. 撤回 ID 与原消息时间：完整局部寄存器证据

### 6.1 上游 `i7` 从 `newmsgid` 解析目标 server ID

`classes11.dex`：

```text
Lb41/t;->i7(Ljava/lang/String;Ljava/util/Map;Lcom/tencent/mm/modelbase/p0;)Lcom/tencent/mm/modelbase/q0;
code_off=0x1f7c30, registers=41, ins=4
```

撤回分支关键指令：

```text
0x1f81c4: const-string v0,".sysmsg.revokemsg.session"
0x1f81c8: Map.get(map,v0) -> session
...
0x1f81d4: const-string v1,".sysmsg.revokemsg.newmsgid"
0x1f81d8: Map.get(map,v1)
0x1f81de: move-result-object v1
0x1f81e0: check-cast v1,String
...
0x1f821a: const-wide/16 v2,0
0x1f821e: y8.U(v1,v2:v3)J
0x1f8224: move-result-wide v9
0x1f822a: move-object/from16 v1,v37     // this
0x1f822e: move-object v2,v0            // session
0x1f8230: move-wide v3,v9              // newmsgid的long
0x1f8232: move-object/from16 v5,v40     // p0包装器
0x1f8236: invoke-virtual/range {v1..v8},b41.t.c(String,J,p0,String,String,String)V
```

`y8.U(String,long):long` code=`0x3fa5f4`，非空时调 `Long.decode()`，解析失败/空值保留给定默认 long。此分支实际取的是 `.newmsgid`，不是 `.msgid`。

### 6.2 下游 `c` 将同一 long 用于原消息查找及 originSvrId

```text
Lb41/t;->c(Ljava/lang/String;JLcom/tencent/mm/modelbase/p0;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V
code_off=0x1fa238, registers=26, ins=8
入参：v18=this, v19=session, v20:v21=目标long, v22=p0

0x1fa248: move-object/from16 v0,v19
0x1fa24c: move-wide/from16 v2,v20
...
0x1fa29a: h2.lj() -> f9
0x1fa2a2: f9.O3(v0,v2:v3) -> e9
...
0x1fa2f4: iput-wide v2,revokedInfo,Lim/a6;->field_originSvrId:J
```

`c` 开头的日志也将该数值称为 `xmlSrvMsgId`。这是从 XML `newmsgid` → c 的第二逻辑参数 long → `O3(talker,long)` → `field_originSvrId` 的连续数据流，不是根据变量名猜测。

### 6.3 ID 命名空间的实际修复边界

- `c` 的第二参数 long 是**被撤原消息的 server ID**，应作为该入口的权威目标 ID。
- `p0.a:Lpc5/k4;` 中的 `r:J` 是本次 AddMsg 包的 server ID；撤回命令包与被撤消息是不同消息，不能无条件认为两者相同。
- XML `<msgid>`、XML `<newmsgid>`、本地 `msgId`、外层命令 PB `r` 必须分别命名和使用，不能把一组正 long 依次送给 `getMessageById` 试碰运气。
- 对原消息的任何缓存/数据库候选，都应验证 `talker` 及预期 `msgSvrId`；时间只能来自该已匹配原消息。
- 已持有原生原消息对象时可取它的原始存储时间；不能因某个 ID 数字碰巧对应其它会话本地行，就把该行时间用于本次提示。

这可以解释提示被插入错误历史位置的另一类失效，不应与“本地插入 API 未定位”混成同一原因。

## 7. 建议绑定与回归判据

### 7.1 本样本最小调用契约

```text
new com.tencent.mm.storage.e9()
set isSend via k1(0)
set talker via u1(talker)
set status via t1(6)
set content via b1(notice)
set createTime via e1(exactMillis)           // At路径
set type via setType(10000)
set flags via f1(r0() | 8)

原生service：gp0.j1.v(tn3.c4.class) -> h2.lj() -> f9
insert：f9.yb(msg) -> long
```

若复用 static helper，则是已验证的 `b41.aa.y(msg):long`，并接受第 4.2 节列明的联系人初始化副作用。两者都应返回真实插入结果，不能把调用 void 包装器后固定返回 1 当成 msgId。

默认时间插入与 At 精确时间插入应分开：默认走 `aa.n(talker,seconds)`；At 直接使用已验证原消息的存储时间 + 1ms。保留已有缓存/运行时身份框架，但为本定位器增加可验证的局部版本/完整性条件，避免全局 snapshot 命中阻止修复后的缺项补定位。

### 7.2 主侧应验证的结果

1. 冷缓存与旧缓存升级后，绑定的 owner、完整签名、static/instance 均与本文一致，尤其不再依赖不存在的 `x`。
2. 构造后、插入前，`convertTo()` 实际包含目标 `talker/content/createTime/type/status/isSend`，值分别匹配预期，flag 包含 8。
3. 插入返回 long 为正，消息对象实际 `msgId` 与之吻合；失败保留错误日志，不固定报成功。
4. 保留原生 `yb/Bb` 插入通知行为，不因多层 Hook 额外重复通知。
5. 对方/自己撤回、私聊/群聊均将提示放在**身份匹配原消息**之后；多会话相同数值本地 ID、转发分享时间和旧消息长时间间隔均不串位。
6. 提示开关关/开切换可观察差异；保留消息与提示插入的成功结果分别记录，避免“保留成功”掩盖“提示失败”。

本轮分析未在用户微信进程内插入测试消息；构建和真机验证结果由主侧另行提供。

## 8. 已落实的 1.0.1 修复与验证

生产代码已按第 7.1 节实现原生存储直插路径，删除旧 `x` 定位、猜测 setter、Unsafe 包装器实例化和 void 固定成功值。`insertSystemMessageAt` 无需时间 Hook；默认插入仍可使用原生 `aa.n`。局部绑定有独立版本键，并能在全局快照已完成而本能力缺项时补齐，更新时不把全局快照强行标为完成。

原消息身份以撤回入口的服务器 ID 为权威；原生 `O3(session,serverId)` 结果再次检查 talker/server ID/有效本地 ID，再读原始 `field_createTime`。成功去重与阻断撤回分别处理，失败/异常释放在途状态并保留重试资格；既往缺失提示不自动补写。

单 DEX 补证（`notice_lookup.py`，8 个方法，解析成功）：

- `f9.O3(String,long)`：classes11.dex `code_off=0x40831c`，`0x40839e` 明确持有 `msgSvrId=?`；另一分支标签为 `getBySvrId`。会话先经 `Za(session)` 确定实际消息表，支持原生分表/ORM 路径。
- `f9.Z0(vn3.l0)`：`code_off=0x40e9e4`，事件经 `qf5.v0.d(event)` 入队，成功时 `v0.c()` 分发；与前述 `Bb` 的 `doNotify()` 共同组成原生通知路径。

主侧执行：真实 `WeChatLocalMessageApi` 的 14 项隔离 JVM 测试、真实 `RecallNoticeDelivery` 的 8 项并发/递归/失败重试测试，共 **22 项通过，跳过 0 项**；原 API102 桥接 **56 项断言通过**；原点歌客户端 **12 项测试通过**。APK Release/R8 编译与 v2 签名通过，安装包 Code 从 1 提升为 2，证书与 1.0.0 完全一致。

隔离测试的微信宿主、反射边界、日志和 DexFinder 字段绑定使用明确夹具；它们验证真实 API 和去重实现的契约，不证明 ART Hook、真实缓存运行、持久化数据库或聊天页面渲染。生产 locator/cache 的绑定依据是本报告的 DEX 证据与源码检查，真机效果由覆盖更新后的新消息撤回回归确认。

## 9. 复现材料

项目外的只读分析脚本与原始证据：

- [本轮分析脚本](</root/workspace/reverse8078/notice.py>)。
- [结构化结果](</root/workspace/reverse8078/notice.json>)、[完整指令及成员清单](</root/workspace/reverse8078/notice.txt>)、[执行日志](</root/workspace/reverse8078/notice_run.log>)。
- 复用的 [轻量 DEX parser](</root/workspace/reverse8078/analyze.py>)，未调用全 APK `AnalyzeAPK`。

```sh
python3 /root/workspace/reverse8078/notice.py \
  > /root/workspace/reverse8078/notice_run.log 2>&1
```

脚本单 DEX 驻留；字符串池先筛系统消息锚点，static 单参数 storage→long 候选按 class_data 实际定义/访问标志枚举；跟踪范围限定到原生根调用、时间/插入/通知边、MsgInfo setter/getter/convertTo，以及撤回 `c/i7` 的相关局部指令。输出中的地址均是**解压后 DEX 绝对字节偏移**，pc 单位为 16-bit code unit。字符串池命中与实际方法内 const-string 已分别验证。
