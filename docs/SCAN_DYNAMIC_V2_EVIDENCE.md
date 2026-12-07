# 扫码未知版本动态合同 v2：80/81 只读证据

本次修复面向未知版本定位/兼容逻辑，不新增 8.0.81 白名单。两份用户 APK 的真实 QBar 主入口都是 **16 参数**，共用的同 owner 直接 wrapper 是 **12 参数**。此前动态定位要求“同 owner 15 参数 caller”，会误拒这两份样本。没有在任一样本中观察到 15 参数 QBar 主入口或同 owner 15 参数 wrapper；未验证的 15 参数布局继续失败关闭。

## 样本与读取边界

| 样本 | 用户 APK SHA-256（本轮读取校验通过） | 唯一精确双锚点入口 |
| --- | --- | --- |
| 8.0.80 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` | `classes15.dex`，`Lr84/v;->g(...)V`，code item `0x699078` |
| 8.0.81 | `4b79d12f6ef12b396d3ba766553563f5010d8886057f37de01abc615f6a36b7a` | `classes15.dex`，`Lxc4/v;->g(...)V`，code item `0x7a2544` |

只通过项目已有的 [只读 DEX 解析器](../scripts/apk_evidence/dex.py) 检查原型、指令边界字符串、直接调用、寄存器传参和常量。APK 只读；未全包导出、未执行微信代码，未读取签名、账号或真实用户数据，未下载工具，未运行 Gradle/APK 构建。原始窄范围 JSON 与辅助脚本保留在外层 `.dev-tools/research/unknown-v2/scan-*`，不作为产品依赖。

先按主入口原型筛选，再读取双锚点目标；另按精确双锚点复核所有包含这些字符串的 DEX 方法，各只有一处方法定义同时命中，排除筛选时漏掉另一种 15 参数双锚点布局。按目标方法引用检查直接 caller，两版各有三处：同 owner 的 `h`、二维码结果处理 callback、`ExternRequestDealQBarStrHandler$2.callback`。这不是所有间接业务入口的穷举。

## 两版共同主入口

```text
80 Lr84/v;->g(
  Landroid/app/Activity;Ljava/lang/String;IIILjava/lang/String;II
  Lb84/d;Lcom/tencent/mm/plugin/scanner/view/s;Landroid/os/Bundle;ZIZ
  Lcom/tencent/qbar/ScanIdentifyReportInfo;Lgd5/tc0;
)V

81 Lxc4/v;->g(
  Landroid/app/Activity;Ljava/lang/String;IIILjava/lang/String;II
  Lic4/d;Lcom/tencent/mm/plugin/scanner/view/s;Landroid/os/Bundle;ZIZ
  Lcom/tencent/qbar/ScanIdentifyReportInfo;Lci5/cd0;
)V
```

两者均为 public 实例方法（access `0x1`），`registers_size=46`、`ins_size=17`，其中输入字数包含 `this`。16 个业务参数没有 `long`/`double` 双字槽。两版 code item 指令区 SHA-256：

- 80：`6e4bd29836fd95da1eeb058f91ca046ce939326e7cdefc1a36ab01ff380e510d`
- 81：`d01196a001d2aceca5010945d23d1c3df0611e0e021a36cf64c36e9147f50d83`

方法都直接引用精确字符串：

```text
MicroMsg.QBarStringHandler
key_offline_scan_show_tips
[handleCode-dealQBarString] info ： dealQBarString %s, scanUIScene: %d, source:%d, codeType: %s, codeVersion: %s, getA8KeyScene: %d, processOfflineScan: %b, networkStatus: %d, isFromScanUI: %b
```

下面的 `pN` 使用 DEX 实例方法寄存器编号，**包含 p0=this**；`args[N]` 是 Hook 参数数组的零起始下标。两版相关 PC 和搬运布局一致。

| 日志位置 | 实际输入寄存器/动作 | Hook 下标 | 已确认角色 |
| --- | --- | --- | --- |
| PC 35 `Integer.valueOf` → `v17` | `p3` | `args[2]` | `scanUIScene` |
| PC 39 `Integer.valueOf` → `v18` | `p4` | `args[3]` | `source` |
| PC 47 `Integer.valueOf` → `v21` | `p5` | `args[4]` | `getA8KeyScene` |
| PC 73 `move-object/from16` → `v19` | `p6` | `args[5]` | `codeType` 日志槽 |
| PC 43 `Integer.valueOf` → `v20` | `p8` | `args[7]` | `codeVersion` 日志槽 |
| PC 51 `Boolean.valueOf` → `v22` | `p12` | `args[11]` | `processOfflineScan` |
| PC 55–66 服务调用后 boxing → `v23` | 从服务读取，不是参数直接 boxing | — | `networkStatus` 日志值 |
| PC 67 `Boolean.valueOf` → `v24` | `p14` | `args[13]` | `isFromScanUI` |

PC 75 的 `filled-new-array/range` 按 `v16..v24` 组装九个日志值，PC 79 载入完整角色日志，PC 83 调用原生 `Log.i`。因此本轮只按已证的 `args[3]/args[4]` 改写来源/场景，不按总参数个数猜测索引，不改 `args[2]` 或布尔来源标志。

## 实际 12 → 16 wrapper 与来源映射

```text
80 Lr84/v;->h(
  Landroid/app/Activity;Ljava/lang/String;ILjava/lang/String;II
  Lb84/d;Lcom/tencent/mm/plugin/scanner/view/s;Landroid/os/Bundle;ZIZ
)V

81 Lxc4/v;->h(
  Landroid/app/Activity;Ljava/lang/String;ILjava/lang/String;II
  Lic4/d;Lcom/tencent/mm/plugin/scanner/view/s;Landroid/os/Bundle;ZIZ
)V
```

80 wrapper code item 为 `0x69a848`，81 为 `0x7a3d44`。两者 `registers_size=30`、`ins_size=13`（包含 this），共 12 个业务参数。PC 39 的 `invoke-virtual/range v0..v16` 调用完整 16 参数主入口，映射相同：

| 主入口参数 | wrapper 来源 |
| --- | --- |
| `args[0] Activity`、`args[1] String` | `wrapper[0]`、`wrapper[1]` |
| `args[2] scanUIScene` | 常量 `0`，PC 26 |
| `args[3] source` | `wrapper[2]`，PC 6 搬入 `v4` |
| `args[4] getA8KeyScene` | 同 owner `z(wrapper[2])`，PC 31 invoke、PC 34 move-result |
| `args[5..13]` | `wrapper[3..11]` 逐项转发，含相同 callback/view/Bundle 类型 |
| `args[14] report`、`args[15] result` | `null`，PC 35/37 |

两版的 `z(I)I` 指令区 SHA-256 完全相同：

```text
534437c19b3c667b750c6098864936794e2813ba54a3e261c982ecfe271d42f2
```

其原始指令分支为：

| source | getA8KeyScene | 指令证据 |
| --- | --- | --- |
| `1` | `34` | PC 0/1 与 1 比较，PC 3 `const/16 0x22` |
| `0` | `4` | PC 6 零分支，PC 8 `const/4 4` |
| `3` | `42` | PC 10/11 与 3 比较，PC 13 `const/16 0x2a` |
| 其余 | `30` | PC 16 `const/16 0x1e` |

这直接证明 wrapper 来源 `1` 对应主入口 `(source=1, scene=34)`、来源 `0` 对应 `(0,4)`。保留产品既有的 `(4,37) → (0,4)` 策略，但本轮 **没有** 将它描述为由这两个 `h/z` 新验证的来源组合：在两版 `h` 中 source=4 会映射到 30。既有 `(4,37)` 处理的设备业务覆盖范围仍需运行时验证；本轮没有增加其他来源组合。

## v2 定位与缓存合同

实现位于 [纯结构合同](../app/src/main/java/dev/yoo/compat/DynamicFeatureContracts.java)、[QBar 定位分支](../app/src/main/java/dev/yoo/dexkit/WxEnhFeatureLocator.kt) 和 [来源策略](../app/src/main/java/dev/yoo/scan/ScanSourcePolicy.java)。

未知版候选必须同时满足：

1. 完整 16 参数原型、实例/非抽象/非 native/void 方法；稳定 Activity、Bundle、ScanIdentifyReportInfo 类型；scanner view 位于已证业务包；callback/result 是宿主引用类型。
2. 精确业务双锚点，以及与两版真实字节码一致的完整角色日志。
3. 同 owner 直接 caller 满足 `qbarWrapper(wrapper, body)`：12 参数类型逐项等于主入口 `[0,1,3,5,6,7,8,9,10,11,12,13]`。
4. 该 wrapper 的直接 invokes 中存在 `qbarSourceSceneMapper(mapper, body)`：同 owner、实例、非抽象/非 native 的 `(int)->int` 方法。
5. 全部候选去重后恰好一个。零个/多个失败关闭，不按顺序选择。

运行时不要求混淆 owner/callback/result 名称或 `g/h/z` 方法名，不把 81 交给 80 profile。78/80 已有精确 profile 快路径保留；本轮实际横向字节码样本仅为用户提供的 80/81，其他版本未新增 APK 验证。

QBar 独立使用 `Yoo_wxenh_qbar_wxenh-qbar-contract-v2` namespace、runtime identity 加 `wxenh-qbar-contract-v2` 的 key，以及 `method_v2` 描述符。旧 `wxenh-feature-shapes-v1/method_v1` 不会授权新合同。缓存按现有 runtime key 继续隔离宿主身份、补丁和 ClassLoader；暖缓存复核方法结构并可在禁用 DEX 搜索时恢复，不逐次启动重扫。共享缓存核心没有修改。

运行时 DexKit 校验的是已证原型、日志和调用图；常量/寄存器角色通过本次两份 APK 的只读指令检查建立。未来若同样锚点/结构内部语义发生变化，需要新样本复核，不能把这些静态规则写成对所有未来版本的行为证明。

[实际扫码功能](../app/src/main/java/dev/yoo/feature/scan/FakeScanCameraFeature.kt) 继续 Hook 微信原生主入口，设置打开时才调用来源策略。只修改 `source/getA8KeyScene`，其他 14 个参数按对象身份保留；再次调用改写幂等。没有替换扫码页面、识别链或原生回调。

## 离线回归与验证边界

新增独立 [测试入口](../scripts/run_scan_dynamic_v2_tests.py)、[测试用例](../scripts/tests/scan_dynamic_v2/ScanDynamicV2Suite.kt) 和 [合成边界](../scripts/tests/scan_dynamic_v2/support_sources.py)。测试编译真实完整定位器、结构合同、来源策略和扫码功能；另外删除合成 DexKit 类，使用项目实际依赖的 idle DexKit AAR 再编译完整定位器与扫码功能，验证真实 API 兼容。

```powershell
python -B scripts/run_scan_dynamic_v2_tests.py --gradle-user-home E:\deepseek\Wx-enh\.dev-tools\gradle-user-home
```

本轮结果：**21 个用例、209 条断言 PASS**；真实完整 QBar 定位器和扫码功能对项目实际依赖的 DexKit ABI 编译 **PASS**。首次不带显式工具路径的调用因环境 `GRADLE_USER_HOME` 下没有离线编译器退出；上面的显式离线目录调用通过，未下载或改动环境配置。

覆盖真实样本的 16 主体/12 wrapper 类型、改名 owner/callback/result、错误布局、15 主体与假 15 caller 拒绝、精确日志/调用边缺失、零/多候选、已知 profile 快路与失配回退、v1 缓存隔离、v2 暖缓存/错误描述符/身份变动/无指纹、取消传播、默认关闭/动态开关、失败 Hook 重试、来源两项改写与其余参数不变、幂等与原生相机/其他业务场景放行。

合成 wrapper 只复现读取到的转发，不执行 APK 代码；合成 DexKit 元数据/缓存/调度/Hook/Android/Kava 边界不能证明真实 ART、相机、图片识别或设备业务行为。共享缓存核心的实际实现由主代理的缓存隔离套件另行验证。没有声称 15 主入口或实机扫码已验证。
