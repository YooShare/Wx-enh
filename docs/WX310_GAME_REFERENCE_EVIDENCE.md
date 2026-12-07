# 指定骰子猜拳：Hchat 6.2.2 参考 APK 只读取证

结论：Hchat 6.2.2 的九结果 MD5、编号、文件名和协议 content 与 Code48 完全一致，不能把故障归因于新旧结果表不同。6.2.2 在最终 sender 的 `beforeHookedMethod` 中直接改写传入的原 EmojiInfo 的 12 项字段；使用硬编码 size，并把骰子和猜拳的 catalog 都设为 50。它没有按结果 MD5 查询原生存储，没有创建目标 EmojiInfo，也没有在这条游戏链路调用原生工厂、读取资源或补齐元数据的兜底。

Code48 改用按 MD5 取得原生结果记录并复制整套元数据；其新增的 `field_size > 0` 前置条件会拒绝合法的初始 size=0 记录。宿主取证确认内置结果可先保留 size=0，再由原生发送准备阶段从内置资源补齐；详见配套[微信宿主取证](WX310_GAME_HOST_EVIDENCE.md)。因此本轮修复取舍为允许 size=0、仍拒绝负 size，保留当前原生记录、副本和最终入口设计；不照搬 6.2.2 的旧 size、猜拳 catalog=50 或共享原对象写入策略。生产实现与测试由主代理负责，本项仅取证。

## 样本、边界与证据标识

- 源码基线：`8db1f5ab7fb2597d79b8664e5ebbb04d1af62f82`，本项开始时 `git status --short` 无输出。
- 参考样本：`Hchat_6.2.2.apk`，SHA-256 `23945a1867efd473c58bd43961617d8767bc6bbecf4de563b08da83b8e05188e`，与指定值一致。
- 样本仅含一个 DEX：`classes.dex`，大小 10,941,972 字节，SHA-256 `189c720a85c24076f20a707cb1b8aea820afcd6f8da55fa29fb7000eb8fdc8d3`。
- 使用仓库[只读 DEX 解析器](../scripts/apk_evidence/dex.py)的指令边界与引用解析，并用本机已缓存的 JADX-core 1.5.5 交叉读取选定方法。只运行静态解析工具，未加载、初始化或执行 APK 类。
- `code_off` 为 DEX 内 code_item 的字节偏移；PC 为方法指令区起点算起的 16 位 code unit 偏移；下列方法哈希均为 `insns` 指令字节区 SHA-256，不包含 code_item 头、调试或异常表。
- 独占外层研究目录为 `.dev-tools/research/game-fix-reference/`；仅在该目录写工具和有限静态输出。没有修改输入 APK、既有固定 reference 工具、生产源码、测试或其它既有文档；没有请求 APK URL、联网下载、运行 Gradle、读取聊天/凭据/Own。微信宿主原生资源取证由另一代理完成，本项未重复开展。

## 九结果完整表

6.2.2 `Lsu1;-><clinit>()V` 同时构造猜拳和骰子结果表。`Lou1` 构造参数顺序是 `(value, size, label, md5, fileName)`；其构造器明确把这五项保存至对应字段。所有 MD5 均为 32 位。

| 结果 | value | game type | content | 原生文件名 | 完整 MD5 | 6.2.2 写入 size | 常量 MD5 PC / size PC |
| --- | ---: | ---: | ---: | --- | --- | ---: | --- |
| 剪刀 | 1 | 1 | 1 | `jsb_j.png` | `514914788fc461e7205bf0b6ba496c49` | 2782 | `0x002b` / `0x0024` |
| 石头 | 2 | 1 | 2 | `jsb_s.png` | `f790e342a02e0f99d34b316547f9aeab` | 2278 | `0x0039` / `0x0032` |
| 布 | 3 | 1 | 3 | `jsb_b.png` | `091577322c40c05aa3dd701da29d6423` | 3612 | `0x0047` / `0x0040` |
| 骰子 1 | 1 | 2 | 4 | `dice_1.png` | `da1c289d4e363f3ce1ff36538903b92f` | 2342 | `0x005f` / `0x0058` |
| 骰子 2 | 2 | 2 | 5 | `dice_2.png` | `9e3f303561566dc9342a3ea41e6552a6` | 2278 | `0x006d` / `0x0066` |
| 骰子 3 | 3 | 2 | 6 | `dice_3.png` | `dbcc51db2765c1d0106290bae6326fc4` | 2404 | `0x007b` / `0x0074` |
| 骰子 4 | 4 | 2 | 7 | `dice_4.png` | `9a21c57defc4974ab5b7c842e3232671` | 2422 | `0x0089` / `0x0082` |
| 骰子 5 | 5 | 2 | 8 | `dice_5.png` | `3a8e16d650f7e66ba5516b2780512830` | 2538 | `0x0097` / `0x0090` |
| 骰子 6 | 6 | 2 | 9 | `dice_6.png` | `5ba8e9694b853df10b9f2a77b312cc09` | 2536 | `0x00a5` / `0x009e` |

此表与 Code48 [GameEmojiContract](../app/src/main/java/dev/yoo/compat/GameEmojiContract.java) 的九结果表逐项一致。这里的 size 是参考模块主动写入的旧常量，不是本项测得的现代宿主文件长度，也不是所有宿主版本的可靠 size 来源。

枚举 `Lpu1;-><clinit>()V` 的 RPS 构造调用在 PC `0x0006`，game type=1；DICE 构造调用在 PC `0x0010`，game type=2。`Lsu1;->a` 的 PC `0x0031` 仅对骰子执行 `add-int/lit8 value, value, 3`。协议字符串精确形式为：

```xml
<gameext type="1" content="1" ></gameext>
<gameext type="2" content="4" ></gameext>
```

其余结果按上表替换 content；空格位于 `>` 前。当前严格协议正则允许此空格，不构成新旧差异。

## 实际改写的 12 项元数据

`Lsu1;->a(Ljava/lang/Object;Lpu1;I)Z` 先按 value 选取结果，再组装下表并迭代 `KavaReflector.writeField(field, obj, value)`。`obj` 来自当前 sender 的 `args[1]`，没有构造私有替代对象。

| 字段 | 6.2.2 写入值 | 可核验 PC |
| --- | --- | --- |
| `field_md5` | 上表结果 MD5 | 读取结果字段 `0x0033`，键 `0x0037` |
| `field_size` | 上表硬编码 size | 读取结果字段 `0x003c`，键 `0x0044` |
| `field_content` | game type 与上述 content 拼接的完整 gameext | `0x0049`–`0x0059` |
| `field_name` | 上表文件名 | `0x005c`–`0x0062` |
| `field_svrid` | 空字符串 | 键 `0x0067`，空字符串 `0x0069` |
| `field_catalog` | int 50，骰子、猜拳共用 | `0x006e` 原始字 `0013 0032` |
| `field_reserved3` | int 0 | 键 `0x007d`，由 `0x0004` 的零值装箱 |
| `field_reserved4` | int 0 | 键 `0x0084`，同上 |
| `field_groupId` | 字符串 `"50"`，骰子、猜拳共用 | `0x008d` 原始字 `041a 1382` |
| `field_source` | int 0 | 键 `0x0094`，同上 |
| `field_designerID` | null | `0x009b`–`0x009d` |
| `field_thumbUrl` | null | `0x00a2`–`0x00a4` |

PC `0x00e3` 的原始 invoke 字为 `3071 4fb1 0475`，目标为 `Lh/Hchat/utils/KavaReflector;->writeField(Ljava/lang/reflect/Field;Ljava/lang/Object;Ljava/lang/Object;)Z`。所有字段逐项尝试写入，然后返回累计成功标志；没有先制作副本，也没有逐项读回复核。未列入这 12 项的 EmojiInfo 字段保留原对象值。因此准确结论是“直接覆盖完整的 12 项写入集合”，不能扩大为“重建宿主 EmojiInfo 的所有字段”。

JADX 对该方法的累计变量生成了不完整的声明形态；原始 DEX 在 PC `0x00bf` 用 `const/4` 初始化 true、PC `0x00c0` 传给累计寄存器，并于 PC `0x00ee` 返回累计值。本报告的写入与控制流结论以原始指令为准。

## Hook 路径与固定、选择发送策略

1. `Lmu1;->h(Lzk1;)V` 创建 `su1` 运行时，提交 WARMUP 安装任务，并订阅后续准备事件。
2. 安装任务 `Lja;->invoke()Ljava/lang/Object;` 的对应分支读取 `Lzk1;->e:Lh/Hchat/dexkit/DexFinder;`，再读取其 `emojiSendMethod`。字段读取的 PC 分别为 `0x001d`、`0x001f`。它要求返回 void、参数数目至少 4、首参 String、第二参类名为 `com.tencent.mm.storage.emotion.EmojiInfo`，然后解析上述 12 项反射字段，安装单个 `ru1` before Hook。该游戏实现没有安装 manager Hook 或 task gate Hook；此处消费全局 DexFinder 的结果，不在本地另查原生 registry/工厂。
3. `Lru1;->beforeHookedMethod` 从 `args[1]` 读 EmojiInfo。PC `0x0038` 以文件名前缀 `dice` 识别骰子，或依据 `type="2"` 子串、骰子 MD5 集合；猜拳对应 `jsb` 前缀、`type="1"` 子串、猜拳 MD5 集合。它不要求 catalog=49/50 或完整协议一致。
4. 固定模式：把保存值约束至骰子 1..6 或猜拳 1..3，PC `0x010c` 调用 `su1.a` 直接写原 `args[1]`；返回后原 sender 自然继续。写入失败只记录错误，没有在该分支调用 setResult 阻断 sender。
5. 发送时选择：先阻断当前 sender，`Arrays.copyOf(args, args.length)` 在 PC `0x00c0` 浅复制参数数组，`qu1` 保存原 Method、receiver、数组及 game type；没有复制 EmojiInfo。主线程显示九结果各自的选择列表，选中回调调用 `su1.c(pending, result)`。
6. `Lsu1;->c` 从 pending 数组取同一 `args[1]`，PC `0x0012` 调用 `su1.a`。成功后设 ThreadLocal 重放标志，PC `0x002f` 通过 `KavaReflector.invokeOrThrow` 重放原 sender，防止再次弹选择器。选中结果写入失败时不重放。
7. 6.2.2 在 Activity 销毁或弹窗未显示的分支会调用 `su1.c(pending, null)`，跳过写入后重放原 sender。这是原发送的 UI 兜底，不是“查询目标记录失败后用原生工厂/资源补齐结果”的兜底。

本项未继续逆向全局 DexFinder 怎样找到 `emojiSendMethod`，不能据以上分支推定它在每一宿主版本最终指向的混淆类名。已充分确认的是游戏功能使用该最终 sender 属性、在 `args[1]` 上直接写入，且其游戏类及调用链没有结果 registry 查询、EmojiInfo 目标构造或资源获取。

## 对照 Code48：可证明差异与成功集合

对照以该提交的 [GameEmojiFeature](../app/src/main/java/dev/yoo/hooks/items/gameemoji/GameEmojiFeature.kt)、[GameEmojiContract](../app/src/main/java/dev/yoo/compat/GameEmojiContract.java)、[GameEmojiLocator](../app/src/main/java/dev/yoo/dexkit/GameEmojiLocator.kt) 为准；主代理后续修改应按最终 diff 单独评审。

| 项目 | Hchat 6.2.2 DEX 实际逻辑 | Code48 基线实际逻辑 |
| --- | --- | --- |
| 九结果编号、MD5、文件名、content | 与上表一致 | 一致 |
| 目标元数据来源 | 旧常量覆盖正在发送的原对象 | `root → storage → lookup(result.md5)` 返回原生目标记录 |
| size 门槛 | 不读取目标记录 size；覆盖为正数常量 | `copyNativeResult` 要求目标记录 size 为 int 且大于 0 |
| catalog | 两游戏统一写 50 | 原生记录须骰子50、猜拳49，并原样保留 |
| 其它 12 项 | 固定清空/归零值与常量 | 快照原生真实值，逐项写入与读回复核 |
| 对象归属 | 直接改 sender 原对象；选择时仅浅复制数组 | `EmojiInfo(IEmojiInfo)` 构造私有副本 |
| 发送入口 | 单个全局 `emojiSendMethod` | manager 承接意图，legacy sender 与可选 task gate 在最终入口替换参数 |
| 失败影响 | 固定模式写入失败仍可能继续原发送；选择写入失败不重放 | 无法取得合格私有结果时，固定和选择均可被提前终止 |

用户报告 Code48 中只有骰子 1/4/6 和石头能发，固定与发送时选择相同。6.2.2 表中各项均有明确编号、MD5 和正数 size 常量；成功、失败项没有不同的算法分支。特别地，石头与骰子2在旧常量中 size 同为 2278，但用户报告前者成功、后者失败，因此旧常量本身不能解释该分布。

Code48 的两模式都经过 `replacement → Binding.nativeResult → Layout.copyNativeResult`；在该共同路径中，原生 size=0 即返回 null。固定 manager 分支会消费原调用，选择分支也在重放前退出，因此同一结果在两模式呈相同失效集合符合代码控制流。

主代理转交的宿主结论已确认：原生 manifest 中存在合法的初始 size=0，原生发送准备阶段能从内置资源补齐；具体原始证据与逐结果分布见配套[微信宿主取证](WX310_GAME_HOST_EVIDENCE.md)。这一合法状态被 Code48 的共同前置校验直接拒绝，是两种模式同时失效的已定位机制。单看 Hchat 6.2.2 的 DEX 不能独立证明目标设备里骰子1/4/6、石头与其它结果分别具有何种原生 size；成功集合与原生各行的逐项对应必须依宿主报告，不能由参考表猜测。本项没有重复读取微信 APK，也没有读取用户设备数据库。

本项参考取证支持的修复边界是解除不成立的“目标 size 必须已为正数”条件，让 size=0 的原生目标副本进入已证实的原生发送准备链；保留负值拒绝、目标身份/协议一致性检查、完整元数据复制和最终入口 Hook。6.2.2 的固定旧 size、猜拳 catalog=50、共享对象写入及宽松游戏识别均不应因该参考版本可用而照搬。

## 原始方法定位与哈希

| 原始方法 | code_off | insns SHA-256 |
| --- | --- | --- |
| `Lsu1;-><clinit>()V` | `0x37376c` | `9b8d536a26701379b2d8f5ea747e68ef7eb9b97ea3dbefaed1b7686ab32ea18d` |
| `Lsu1;->a(Ljava/lang/Object;Lpu1;I)Z` | `0x3734b8` | `de3514acdcc7d4b15513a8cd9bc2b397fb29357b6bcb94ab487b2c6f1d619b49` |
| `Lsu1;->c(Lqu1;Lou1;)V` | `0x3739c4` | `d56870072a2cb947e92b2c8f6519e54a5f1ce65c27f7b4daf9f54b1c04ec9e07` |
| `Lsu1;->d(Ljava/lang/Class;)Ljava/util/LinkedHashMap;` | `0x3736ec` | `6d8be5d677bed6d02888f092c75783699db3cbe555fd4ba775d1681fa2bbcb1c` |
| `Lru1;->beforeHookedMethod(Lde/robv/android/xposed/XC_MethodHook$MethodHookParam;)V` | `0x373274` | `1abdc22555c20e7a01429a1ba73582f96722ed5d49734aab20240a3669e06ff5` |
| `Lpu1;-><clinit>()V` | `0x373068` | `bac25d6e0db906bedbb90f302f2dcd2e8c34487822d7e10f3ead7b23729bf7fe` |
| `Lmu1;->h(Lzk1;)V` | `0x371b7c` | `4c735885963b2a3a4437ea500c5fc746786f3cb0eb49823986335265cb4c0a09` |
| `Lja;->invoke()Ljava/lang/Object;`，包含安装分支 | `0x1a1cc4` | `ecf95bfc701d36aa6a51a0972fd84951aecf0364ec8131e62929394ff774c4ca` |
| `Lam;->run()V`，包含选择弹窗分支 | `0x1e2904` | `43fd061de2e7ca514662a63c76ba8068ab1d678f862c0d067d33b4ef1e6e055b` |
| `Lyl;->invoke(Ljava/lang/Object;)Ljava/lang/Object;`，包含选中回调 | `0x1e09d4` | `0795603962ec3167e842fa2decc6ad3fa66e45358bdcc4f3f84903aba05ea061` |

本项不以 JADX 输出行号替代 DEX PC。参考 APK 的静态逻辑、常量和差异可由上述偏移/哈希复核；设备中的存储记录、运行时 Hook 是否触发、网络/服务端接收和本轮修复后的实际发送仍需设备验收，未在本项运行或声称通过。
