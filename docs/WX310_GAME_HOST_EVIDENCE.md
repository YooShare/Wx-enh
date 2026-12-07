# 指定骰子猜拳：微信78/80原生资源与size生命周期

本轮针对3.0.9 / Code48中固定及发送时选择均只能发出部分结果的问题，静态核对微信8.0.78与8.0.80的表情初始化、原生按MD5读取、资源测量、上传构造及80任务路径。原始JSON/指令输出、独立审查及最终R8分支差异已交叉核对，本报告仅记录可复核的静态事实和验证边界。

## 样本与方法

| 样本 | SHA-256 |
| --- | --- |
| 微信8.0.78 / 3180 | `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba` |
| 微信8.0.80 / 3220 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` |

使用项目[只读DEX解析器](../scripts/apk_evidence/dex.py)按指令边界取证，研究输出在仓库外`.dev-tools/research/game-fix-host/`。没有执行APK类、微信进程、发送消息或读取用户数据库；没有写入输入APK或Own项目。其它版本没有本轮对应样本，不宣称新增设备适配。

以下PC均为十六进制code-unit偏移，方法哈希为insns指令区SHA-256；所列方法位于`classes12.dex`，混淆名只用于这些具体样本复核，未新增到生产白名单。

## 合法内置记录可先保留size=0

两版`EmojiInfo.reset()`都在PC`000d`加载0，在`000e`写`field_size`，并在`001c/001e`将`reserved3/reserved4`设为0。

| 方法 | code_off | 指令区SHA-256 |
| --- | --- | --- |
| 78 `EmojiInfo.reset()` | `0x417770` | `fb0c05c6cd39351a97d78f3e5ef72dfc3ae3ad5f4d14311a3ae9972dccc040a1` |
| 80 `EmojiInfo.reset()` | `0x45b840` | `f46d6dbc6199dfa89f1705ebcf9d314e4af744df766a3475e5feafd191ebeccf` |
| 78 `gh5.l.V3(InputStream[])`清单导入 | `0x5ea16c` | `152cb8b77510779677d35d44b9204fb25ad8e5746db663e0a0f71f15e6aab420` |
| 80 `wh5.l.s4(InputStream[])`清单导入 | `0x7db1cc` | `7c63ce4ef639ef7f559604550b7c9dc06fa96a06a40e47f0f8d2afe079dc9ba6` |

两版导入器依清单构造EmojiInfo，仅写以下字段，完整指令没有size写入：

| PC | 写入字段 | 来源 |
| --- | --- | --- |
| `006a` | md5 | emoji属性 |
| `0072` | catalog | catalog的id |
| `0083` | groupId | catalog十进制字符串 |
| `008b` | name | emoji文件名 |
| `009c` | type | emoji的type属性，游戏结果为1 |
| `00bd` | content | gameext文本 |

因此猜拳catalog49、骰子catalog50的九项结果均可以具有完整身份、文件名和游戏协议，同时size仍为0。导入后插入存储并不先测量资源。当前按MD5读取链78 `G2(String)`、80 `i3(String)`只查询并convertFrom，不负责补size。

## 原生发送准备才测量资源

| 方法 | code_off | 指令区SHA-256 |
| --- | --- | --- |
| 78 `gh5.l.w4(Context,EmojiInfo)` | `0x5ea5a4` | `f489318034ec1bf01dc28fc4052cc3570870363165a3981c50dcd39505083377` |
| 80 `wh5.l.k5(Context,EmojiInfo)` | `0x7db688` | `d81fc38306ec18449612676b93ceb187b639264c33d03595c05a171672d57ed7` |
| 78 `c72.y(String,String,EmojiInfo,long,int,int)`上传构造 | `0x211868` | `f3b4ea7b29953951273ddb50c0a6d26f2f9c2f6184b195a75cd9fb1ad6e843f8` |
| 80 `j82.y(String,String,EmojiInfo,long,int,int,String)`上传构造 | `0x5f1cc8` | `cee745a33e5898da063d674dff23367096b82a4728e867d9dc825d5109334edf` |

`w4/k5`为catalog17/49/50走内置资源路径：PC`0021`取`getName()`，`0025`通过资源helper获取InputStream，`002b`调用`available()`，`0070`写入真实size，`0072`保存。78上传构造在`0064`调用w4后于`007c`读取size；80长构造在`0078`调用k5后于`0090`读取size。

80并行任务同样使用该准备流程：`k60.p0(kb)`在PC`000c`取`kb.b`、`0013`保留同一个EmojiInfo（该构造指令哈希`01fc770219d14510fa4fda398082571243cb92ef4532ef1205f2a1f918e2efbb`）；任务`p0.l`在`00b1`调用上述`j82.y`长构造。所选私有副本在异步派发前已进入原生任务，不依赖ThreadLocal跨线程保留。

本轮允许0后无需提前调用会写存储的w4/k5，也无需自行下载、伪造size或修改目标资源。既有原生发送链会完成这一步。

## 九结果资源不存在“只有四项有资源”的差异

两样本均有全部九项资源，均为ZIP stored方式0、RIFF/WebP格式，逐项字节相同。测得实际资源长度：

| 结果 | 资源 | 实际字节数 |
| --- | --- | ---: |
| 剪刀 | `r/h/jsb_j.webp` | 2782 |
| 石头 | `r/h/jsb_s.webp` | 2278 |
| 布 | `r/h/jsb_b.webp` | 3612 |
| 骰子1 | `r/h/dice_1.webp` | 2342 |
| 骰子2 | `r/h/dice_2.webp` | 2272 |
| 骰子3 | `r/h/dice_3.webp` | 2376 |
| 骰子4 | `r/h/dice_4.webp` | 2394 |
| 骰子5 | `r/h/dice_5.webp` | 2510 |
| 骰子6 | `r/h/dice_6.webp` | 2494 |

这些长度不能全部照抄Hchat6.2.2的旧常量。MD5是清单中的结果标识，不能改为现代WebP文件的内容MD5。结果表与正常参考实现的对照见[6.2.2取证](WX310_GAME_REFERENCE_EVIDENCE.md)。

## 最小修复与确认边界

[GameEmojiContract](../app/src/main/java/dev/yoo/compat/GameEmojiContract.java)只将`size <= 0`拒绝改为`size < 0`拒绝，允许合法未测量记录进入原生发送准备。类型、MD5、文件名、catalog、gameext和完整私有副本校验保持；定位器和方法描述符合同没有变化，也没有元数据缓存，因此不额外修改schema或强制重扫。

用户可发四项与其它五项的差异，符合部分记录此前已由原生流程补过size、部分尚为0的生命周期。我们没有读取用户现场数据库，不能把具体四项的实际size值写成已证事实。已直接证明的是：所有九项都存在合法初始0状态，旧guard会阻断，而原生发送准备有明确的后续补齐路径。

新增回归用合法未测量记录复现旧guard失败；修复后九项0值及负值边界、54条混合记录发送路径通过。最终R8产物的映射方法`Lat0;->a(II)Object`在PC`00f1`仅由`if-gtz`（原字`0a3c 0004`）变为`if-gez`（`0a3b 0004`），其余指令逐项一致。旧/新指令区哈希分别为`6890a95cdc56ada6932e15a430461b2b56f30abd717342c93de83ab92fb1f569`与`1a9906e655e2c3e8a4ee54ac969dc13a099592f65a746d25c5b9b76d909e8e92`。

上述为实际APK静态证据、合成宿主JVM回归及最终DEX检查，不能代替目标设备ART/Xposed、资源读取成功、网络/服务端接收和实际发送效果验收。修复包仍需用户覆盖安装、重启微信后复测。
