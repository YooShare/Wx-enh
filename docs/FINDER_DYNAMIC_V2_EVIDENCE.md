# Finder 未知版本动态 CGI v2 证据

目标是从真实业务语义和调用关系支持未知版本。实现不新增 8.0.81 profile，不使用 80/81 的混淆类名作为动态候选入口；已验证 78 四参 NetScene 与 80 34 槽 CGI 的原有精确路径继续优先保留。

## 样本与方法

| 样本 | 文件字节 | SHA-256 |
| --- | ---: | --- |
| 8.0.80，com.tencent.mm / 3220 / arm64 | 286320088 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` |
| 8.0.81，com.tencent.mm / 3220 / arm64 | 296164820 | `4b79d12f6ef12b396d3ba766553563f5010d8886057f37de01abc615f6a36b7a` |

两 APK 仅只读访问，完整 SHA 与大小已核验。使用仓库现有只读 DEX 解析器按 URI 字符串索引筛选，随后有限导出命中类、构造调用者及必要父类的方法定义、指令边界、字段读写；未下载工具、未全包反编译、未加载或执行微信类。临时证据在外层 `.dev-tools/research/unknown-v2/finder-main/`，不进入源码或最终 APK。

## 两样本共同结构

详情 URI `/cgi-bin/micromsg-bin/findergetcommentdetail` 在各自样本中均只有一个方法定义使用，均位于构造体中。其完整角色顺序相同，变化集中在混淆类、字段和方法名。

| 角色 | 8.0.80 | 8.0.81 |
| --- | --- | --- |
| URI 构造定义 | `classes2.dex`，`th2.g4.<init>`，code offset `0x905848` | `classes4.dex`，`tk2.h4.<init>`，code offset `0x834e70` |
| CGI 直接父类 | `q63.o`，进一步继承 `q63.j` | `ha3.s`，进一步继承 `ha3.n` |
| 公共 CGI 根 | `com.tencent.mm.modelbase.i` | 同左 |
| 原生三参调用者 | `classes9.dex`，`xa1.r7.am(J,String,int):pa6.l`，code offset `0x8ec804` | `classes12.dex`，`com.tencent.mm.plugin.a8.Bm(J,String,int):eg6.l`，code offset `0x2b25d4` |
| 原生发送 | `th2.g4.k():f06.g` | `tk2.h4.l():g56.g` |
| 完整响应回调 | `th2.g4.A(int,int,String,protobuf.f,modelbase.n1):void` | `tk2.h4.F(int,int,String,protobuf.f,modelbase.o1):void` |
| 默认参数标记 | `kotlin.jvm.internal.j` | 同左 |

构造完整 JVM 参数角色（零起始，非 DEX word index）：

| 槽 | 类型/角色 | 两样本中的真实证据 |
| ---: | --- | --- |
| 0 | `long` feedId | 三参调用者第 1 输入 long 的两个寄存器直接转送；构造 `iput-wide` 到 80 `t` / 81 `u`，并以 protobuf `set(1,Long.valueOf(feedId))` 写请求对象 |
| 1 | `String` nonce | 三参调用者第 2 输入直接转送；构造以 protobuf `set(11,nonce)` 写请求对象 |
| 2 | `int` commentScene | 三参调用者第 3 输入直接转送；构造写 80 `u` / 81 `v`，用于 commentScene/原生来源日志和请求语义 |
| 3 | `int` getIdScene | 两原生调用均固定 `2`，构造写 80 `v` / 81 `w`，并含 `getIdScene scene:` / `, commentScene:` 日志；没有传入模块 identity hash |
| 4 | `String` feedUsername | 两原生调用均 `""`；构造以 `feedUsername` 校验后写字段 |
| 5 | `boolean` 更新标志 | 两原生调用均 `true`；构造写 80 `x` / 81 `y`，回调在成功分支读取并进行原生更新逻辑 |
| 6 | `protobuf.g` buffer | 原生 null，使用默认值 |
| 7 | Finder storage 对象 | 80 `yn0` / 81 `zp0`；原生 null，默认；真实 storage 包和继承结构保持业务角色 |
| 8 | `long` | 原生零，默认 |
| 9–12 | `String,boolean,boolean,String` | 原生零/null，占位值由 mask 默认化；构造含 `username`、`encryptedObjectId` 非空检查与字段赋值 |
| 13 | protobuf context | 80 `gd5.z03` / 81 `ci5.t33`，均继承 `protobuf.e`；原生明确 null，mask 此位不置 1；直接转送 CGI 父构造 |
| 14–17 | `int,protobuf,boolean,protobuf` | 原生零/null，默认；对应 protobuf 类型重混淆且均继承 `protobuf.e` |
| 18–21 | `protobuf.g,String,protobuf,String` | 原生零/null，默认；包含 `clientUdfKv` 的默认空串和请求写入 |
| 22–26 | `int,int,String,Integer,protobuf.g` | 原生零/null，默认 |
| 27–31 | `protobuf,boolean,String,protobuf,protobuf` | 原生零/null，默认；protobuf 均继承 `protobuf.e` |
| 32 | `int` Kotlin mask | 两个原生调用均 `-8256` / `0xffffdfc0` |
| 33 | Kotlin 内部 marker | 原生 null |

其中 80 的 protobuf 角色为 `gd5.z03/r92/ho6/bb4/c33/jq2/rq2`，81 对应 `ci5.t33/wb2/yr6/ke4/w53/bt2/mt2`。动态实现只检查这些类型的业务继承关系及槽位，不复制混淆名称。

## mask 不是按参数个数猜出

两构造的默认位图前缀 PC `0000..010b` 指令结构相同：从最后的 mask 参数读取位值，逐个分支选择默认值。位 5 默认 false、位 6/7 默认 null、位 8 默认 0L、位 9 默认空串、位 10 默认 true、位 11 默认 false、位 12 默认空串、位 14 默认 6、位 16 默认 true，其余已观察的可选引用默认 null/数值默认零。位 13 未默认化，context 显式传给父构造。此后字段赋值、请求 protobuf 建立、请求 URI 和响应类装配顺序对应。

原生调用者的构造前均无分支，34 个实参由移动/常量直接建立。80 的 mask `const/16 v36,-8256` 位于 PC `0088`，81 位于 PC `0086`；随后分别在 PC `008c` / `008a` 对该 URI 构造执行 `invoke-direct/range`，调用 words 为 `{v1..v37}`。紧接着对同一 allocation 的 `v38` 调用该请求的 `k()` / `l()`。

`-8256 = ~(((1<<6)-1) | (1<<13))`。它保留显式传入的前六项与 context，其余 32 个逻辑参数中的可选项使用原生默认。动态 v2 除完整类型角色/URI/业务字符串/调用链，还从**实际已加载代码容器**对该三参调用者做有限寄存器证书：输入 long/nonce/scene 必须位于对应目标槽，所有固定值、null、零、mask、marker 必须逐项相等，dispatch 接收者必须是刚才构造的相同对象。存在一个 `-8256` 常量或恰好 34 参数都不足以通过。

## dispatch 和 callback 证据

两个三参原生调用者同时含 `tryGetFinderObject `、`requestFinderObject wait `、`requestFinderObject notify `；动态从 URI 构造的 callers 中选择这个业务方法，再证实原生 construct→run 对象关系。

80 `g4.k()` / 81 `h4.l()` 都记录 elapsedRealtime，然后对 CGI 父类调用相同签名的 run。根 `modelbase.i` 的相应入口含 `RunCgi NetSceneQueue not ready!` 和 `You should set a CommReqResp!`，返回对应异步 promise。动态返回类型和方法名来自候选的实际继承关系和根方法业务字符串，未锁定 `k/l/f06/g56`，也不锁定公共 modelbase 包内根 CGI 的 `i` 混淆名。

80 `g4.A(...)` / 81 `h4.F(...)` 的 5 个 callback 参数依次为 errType、errCode、errMsg、protobuf 响应、NetScene；方法先将响应转换到 `gd5.b81` / `ci5.i91`，调用相同签名的父 callback，再打印共同 `[onCgiBack] errType=` / ` errCode=` / `[onCgiBack] feedId=` 业务日志并使用响应。框架桥接为：

- 80 CGI 根回调 `modelbase.i.j(...)`，`q63.j.j(...)` 覆写后在 PC `0064` 直接虚调用 `A(...)`。
- 81 CGI 根回调 `modelbase.i.k(...)`，`ha3.n.k(...)` 转到 `C(...,boolean)`，再虚调用 `F(...)`。

动态要求 child callback 的完整签名、父调用及业务字符串；同时验证公共 CGI 根 callback→可选 boolean 桥→虚 callback 的调用路径。错误 callback、只有相似签名、无框架调用边均不接受。

## 有界读取、缓存和可用性边界

`FinderCgiDexEvidenceReader` 仅服务 Finder 已定位三参调用者。通过该调用者所属 ClassLoader 的 `pathList.dexElements[].dexFile.getName()` 获取实际代码文件，读取已加载 dex/apk/jar/zip，针对目标 owner 二分有序 type_ids，再扫描定宽 class index、只解码目标 classData/method，不建立全包方法图。两个真实样本的 class_defs 分段排列，不能假定该表全局按名字有序。每次仅保留一 DEX，单 DEX 上限 96 MiB、总读上限 512 MiB、64 个 DEX、32 个容器；直线前缀最多 1024 个已知指令。只有 moves/constants/new/invokes 与 move-result/nop 可被证明，其他行为保守关闭详情补全项。

不遍历目录，不读取聊天/账号/凭据，不使用磁盘上“最新 patch”推断加载状态。不可读/in-memory DEX、同 owner 在 patch/base 重复定义、来源不确定或证书失败时，不拿 base APK 冒充 patch 证据。这会让部分热补丁宿主的此项不可用，但不会停止其他功能。

新命名空间 `Yoo_finder-detail-native-v2` 与 key 后缀 `finder-detail-native-v2` 隔离旧 legacy v1。缓存保留构造、callback、dispatch、native caller、framework callback route 五个描述符，命中后通过当前 loader 重建并复核完整形状与继承。继续使用项目公共 runtimeKey 的版本、clientVersion、补丁、ClassLoader 隔离；命中不再 DexKit 搜索或读取 DEX。失败、零候选和多候选不保存成功结果。

Resolver 的动态分支现在把 `Binding.dispatch` 传入 CGI 发送路径；legacy 仍是 null 并走原 NetScene queue。成功响应沿用现有 feed ID 核验和有界 FinderObject 提取，未新增业务请求探测。

## 验证

新增独立 runner 和 `finder_dynamic_v2` 测试目录，直接编译完整生产 contract、locator、证书 reader 与 Resolver，Android/DexKit metadata/hook/network 边界用合成夹具替代。夹具包含两套全面改名的现代 CGI、URI 噪声、零候选/多候选、错误 mask/输入角色/getIdScene/context/dispatch receiver、未知分支、callback/框架桥/dispatch 父调用缺失、缓存损坏与 runtime/loader/schema 隔离、callback hook 失败重试、同步/异步响应、错误响应、78/80 精确路径与未知旧四参路径。

`--verify-apks` 还会只读校验两真实 APK 的 SHA/字节，直接让同一生产 reader 验证各自原生三参方法，不加载微信类；在内存副本翻转实际 mask 一位，验证拒绝。另独立对项目 bundled DexKit 真实 ABI 编译，不以 synthetic stub 编译冒充 ABI 兼容。

运行 `--verify-apks` 前须先设置本机环境变量 `WECHAT_APK_8080`、`WECHAT_APK_8081`，分别指向上述 SHA 对应的只读 8.0.80、8.0.81 APK 绝对路径；测试用例不保存本机路径。例如在 PowerShell 设置 `$env:WECHAT_APK_8080 = '本机8.0.80样本的绝对路径.apk'` 和 `$env:WECHAT_APK_8081 = '本机8.0.81样本的绝对路径.apk'`，再执行测试命令。

最终执行 `python -B scripts/run_finder_dynamic_v2_tests.py --verify-apks`：**81 个运行时断言通过**，包含两真实 APK 的生产 reader 证书与实际 mask 位翻转反例；完整生产源码对 bundled DexKit 真实 ABI 编译 **PASS**。JDK 仅提示 `-source 17` 的 system module path 警告，无测试失败。新增夹具还验证根 CGI 类改名、patch 中 owner 缺方法以及坏 patch 在前/valid base 在后时的保守拒绝。最终研究输出目录为外层 `.dev-tools/research/unknown-v2/finder-tests/run-20a98ea06bb3/`。

生产 4 文件已冻结供主代理构建；本子任务未运行 Gradle、未签名、未修改 Own 或其他 feature/缓存核心/入口，未推送。现有共享旧 runner 的 `Binding.dispatch` stub 与 reader 编译列表由主代理做最小接口同步。上述测试与 DEX 证据均不证明 ART/Xposed hook 时机、服务器请求可用性、账号状态或真机端到端成功。
