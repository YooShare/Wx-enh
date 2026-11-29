# Wx-enh 1.2.0 四项逆向证据（微信 8.0.78）

## 样本与边界

- APK：`com.tencent.mm` / `8.0.78` / `versionCode=3180` / arm64-v8a。
- APK SHA-256：`41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba`。
- 17 个 DEX 的 SHA-256 与既有 `evidence.json` 逐项一致；本轮仅使用 `/root/workspace/reverse8078/wxenh120_features.py` 的标准库 DEX parser，单个 DEX 驻留、在指令边界采集 `const-string`/invoke/field。
- 输出：`wxenh120_features.json`、`wxenh120_features.txt`；执行结果 `matches=25, classes=69, details=24, callers=21, errors=0`。
- 本轮没有读取聊天数据库，没有运行模块/插件，没有发送消息；以下是静态契约，不是手机行为结论。

## 1. 滑动引用/聊天触摸

### 1.1 聊天适配器绑定与消息对象

8.0.78 的可执行绑定方法不是旧版本文档中的固定 `J0`，而是：

```text
classes11.dex
Lcom/tencent/mm/ui/chatting/adapter/k;->E0(Lvv5/s0;I)V
access=public (0x1), code=0x43b490
```

该方法在同一方法内命中：`MicroMsg.ChattingDataAdapterV3`、`_onBindViewHolder[`、`holder`、`itemView`、`msgInfo`。参数是：

```text
arg0 = Lvv5/s0;  // holder
arg1 = int       // position
return = void
```

实际类 `com.tencent.mm.ui.chatting.adapter.k` 的消息访问链已由指令确认：

```text
k.X0(int): com.tencent.mm.storage.e9   code=0x43afe0
  -> MvvmList.o ArrayList
  -> d96.n0.Z(list, position)
  -> am5.d.d
  -> hn5.a.b : storage.e9

k.getItem(int): Object                  code=0x43b274
  -> k.X0(position)
  -> return storage.e9
```

因此当前源码的 `adapterItem` 应优先使用 `getItem(int):Object` 或精确 `X0(int):storage.e9`，不应按 `J0` 猜 getter。8.0.78 的 `k` 类没有确认到 `J0`/`K0` 作为 item getter；`K0` 在 `ChatFooter` 是 `(String,int):int`，不属于聊天适配器。

`E0` 还把当前消息绑定到 holder/itemView，适配器 Hook 的业务锚点成立；“命中字符串池”之外，本轮记录了同方法内的实际 `setTag`、`getItemViewType`、`msgInfo` 调用。

### 1.2 RecyclerView touch

目标类真实存在于 `classes17.dex`：

```text
Landroidx/recyclerview/widget/RecyclerView;
```

可执行方法：

```text
onInterceptTouchEvent(Landroid/view/MotionEvent;)Z  code=0x1f2cf8
onTouchEvent(Landroid/view/MotionEvent;)Z           code=0x1f2f90
```

类数据中另有 `M0(Landroid/view/MotionEvent;)V`，但它是内部方法，不应把它替代公开 `onTouchEvent` 作为统一触摸入口。源码当前 Hook 两个公开方法，业务逻辑限定为 RecyclerView 的引用手势状态，不扩大为全局关闭 View 触摸。

### 1.3 ChatFooter 引用方法

目标 `ChatFooter` 在 `classes3.dex`，类描述符为：

```text
Lcom/tencent/mm/pluginsdk/ui/chat/ChatFooter;
```

静态确认的稳定方法包括：

```text
V1(Ljava/lang/String;J;Lp95/i;)V      code=0x398f54
getLastQuoteMsgId():J                 code=0x393328
getLastText():String                   code=0x39309c
onAttachedToWindow():void             code=0x39f3c8
onDetachedFromWindow():void           code=0x39f530
setMsgQuoteRlVisibility(int):void     code=0x3a105c
setMode(int):void                      code=0x3a1040
setHint(CharSequence):void             code=0x3a0e1c
```

`V1(String,long,p95.i):void` 同方法内命中 `invalid quote msg id:%s`，并实际：

- 按 `String + long` 调 `ex0.k0.k2(String,long):storage.e9`；
- 读取 `getMsgId()`、消息 type；
- 构造 `storage.ba(e9,p95.i)` 并写入 ChatFooter 的 quote view tag；
- 无效消息 ID 进入错误日志与清空 tag 分支。

因此“新引用”精确方法是三参 `V1`，第三参是 `p95.i`，不是泛化的第三个任意对象。`invalid quote msg id` 是该方法内的有效锚点，且方法签名已核实。

当前源码中的 `findNewQuoteMethod` 只要求第三参为非 primitive、非 Java/Android 类；在本版本会筛中 `V1`，但生产定位可以进一步收窄到 `ChatFooter` + `(String,long,p95.i)` + `invalid quote msg id` 的 Dex 缓存。

静态证据没有确认 `setLastQuoteMsgInfo` 或 `setLastQuoteMsgId` 在 8.0.78 `ChatFooter` class_data 中存在；本轮输出中能确认的是 `getLastQuoteMsgId` 与 `setMsgQuoteRlVisibility`。`rb4.i1` 未在目标 DEX 定义中出现，旧 legacy component 分支不能作为 8.0.78 已证入口。源码里的 `rb4.i1`、组件字段 `i/g` 和 `M0()` 应视为未证兼容候选，不应单独扩大 Hook。

## 2. 聊天输入 Hint

源码目标是：

```text
Lcom/tencent/mm/pluginsdk/ui/chat/ChatFooter;->onAttachedToWindow()V
```

8.0.78 真实方法位于 `classes3.dex`，`code=0x39f3c8`，同方法实际先调用 `View.onAttachedToWindow()`，再激活 listener、键盘高度和布局逻辑。当前 `InputHintFeature` 在 after 回调绑定输入对象，生命周期时序成立。

ChatFooter class_data 还明确存在：

```text
getToSendEt(): Lst5/i;     code=0x3935dc
setHint(CharSequence):void code=0x3a0e1c
```

8.0.78 输入对象的真实对象类型是 `Lst5/i`，不是直接假定标准 `EditText`。源码通过 `ScriptSendButtonHook.findInputView(footer)` 读取字段并按 `getText`、`clearComposingText`、`getSimilarPasteSeqStr`、`getPasterContent`、View 可赋值性评分；这是运行期对象适配，不是 DEX 猜名。Hint 读写兼容两条路径：标准 `TextView.hint` 或反射 `getHint()/setHint(CharSequence)`。

本轮静态证据确认了 `ChatFooter` 的挂载、真实输入 getter 和 `setHint`，未确认具体字段名作为稳定绑定点；应继续使用运行期对象能力检查。`InputHint` 的统计来源和模板渲染不涉及新的微信混淆方法。

## 3. 朋友圈广告去除

源码目标：

```text
Lcom/tencent/mm/plugin/sns/storage/ADInfo;
```

该类在 `classes6.dex`，存在两个构造器：

```text
ADInfo():void              code=0x3b61d4
ADInfo(String):void        code=0x3b6278
```

两个构造器都初始化大量广告信息字段，例如 `xml`、`uxInfo`、`adAction*`、`adUnlikeInfo`、`forbidClick`、`isPersonalizedAdClose`、`pId`、`sessionKeyAd`、`costLevel`。`ADInfo(String)` 进一步调用：

```text
ADInfo.feed(String)
```

调用者静态证据不是一个单独入口，而是多个 SNS 数据/模型路径，包括：

```text
cf4.n3.<init>(int,Context,SnsInfo,JSONArray,y0)
rh4.i.U0(p0)
xe4.v1.e(j5,int):boolean
SnsInfo.getAdInfo()
SnsInfo.getAtAdInfo()
AdSnsInfo.getAdInfo()
AdSnsInfo.getAtAdInfo()
```

共记录多处直接 `new ADInfo(String)` 的 caller。当前源码在目标构造器 before 回调中将 `param.result=null`，开关关闭时放行原构造。此静态证据支持“广告信息对象构造层”的定向 Hook；它不证明所有朋友圈广告展示入口都被覆盖，也不证明构造返回 null 不会触发某个调用者的空对象分支。不要把该功能写成已证明“列表广告去重”或“所有广告已移除”。

`installedLoaders` 是模块自身的 `ClassLoader` 级安装去重；本轮没有将它误判成微信业务的广告去重逻辑。

## 4. 相册扫码来源替换

目标方法唯一命中两个精确字符串：

```text
classes16.dex
Lv74/v;->g(
  Landroid/app/Activity;
  Ljava/lang/String;
  int; int; int;
  Ljava/lang/String;
  int; int;
  Lf74/d;
  Lcom/tencent/mm/plugin/scanner/view/s;
  Landroid/os/Bundle;
  boolean;
  int;
  boolean;
  Lcom/tencent/qbar/ScanIdentifyReportInfo;
  Lpc5/kc0;
)V
code=0x72c058
```

方法内命中：

```text
MicroMsg.QBarStringHandler
key_offline_scan_show_tips
```

16 个参数的关键寄存器和日志调用已确认：

```text
arg[0]  Activity
arg[1]  String
arg[2]  int   -> scanUIScene
arg[3]  int   -> source
arg[4]  int   -> getA8KeyScene
arg[5]  String -> codeType
arg[6]  int   -> codeVersion
arg[7]  int   -> another integer
arg[8]  f74.d
arg[9]  scanner.view.s
arg[10] Bundle
arg[11] boolean -> processOfflineScan（日志 value）
arg[12] int -> networkStatus，方法内由服务读取/使用
arg[13] boolean -> isFromScanUI（日志 value）
arg[14] ScanIdentifyReportInfo
arg[15] pc5.kc0
```

方法内日志格式字符串在 `0x72c106`：

```text
[handleCode-dealQBarString] info ： dealQBarString %s,
scanUIScene: %d, source:%d, codeType: %s, codeVersion: %s,
getA8KeyScene: %d, processOfflineScan: %b, networkStatus: %d,
isFromScanUI: %b
```

因此当前源码 `FakeScanCameraHooker.patchQBarStringArgs` 对 16 参数取 `3 to 4`，将 `source` 改为 `0`、`getA8KeyScene` 改为 `4`，参数位置与日志/寄存器证据吻合；它保留 `scanUIScene` 与其它 14 个参数。源码对 15 参数仍保留 `2 to 3` 兼容分支，但本 APK 的唯一精确 QBar 入口是 16 参数；15 参数分支在本样本未命中业务方法。

该方法由 `Lv74/v.h(...)` 的 15 参数 wrapper 调用时，caller 在 `0x72d862` 传入 `g` 的 16 参数；caller 明确把 wrapper 的部分参数复制为 `g` 参数，并将若干值设为 0。该 caller 证实 `g` 是实际执行入口，但不能单独证明所有相册来源都经同一路径。

静态证据未确认“相册”唯一来源名称或所有相册扫码入口；只确认 QBar handler 的来源/场景参数语义及当前 patch 的参数边界。该功能仍应只 Hook `v74.v.g` 这一精确方法，不要全局 Hook Scanner 或关闭共用扫码保护。

## 5. 已确认与未确认

### 已确认

- 8.0.78 DEX identity 与 17 个 DEX 哈希未变。
- ChatFooter `V1(String,long,p95.i):void`、`onAttachedToWindow()`、`getLastQuoteMsgId():long`、`setHint(CharSequence)`、`setMsgQuoteRlVisibility(int)`。
- Chat adapter `k.E0(holder,int):void`、`k.X0(int):storage.e9`、`k.getItem(int):Object`；不应将 J0/K0 当作本版本 item getter。
- AndroidX RecyclerView 的两个 public MotionEvent 方法。
- `ADInfo(String)` 构造器及多处直接 caller。
- QBar 16 参数真实签名、字符串锚点、参数寄存器和 caller。
- 目标 DEX 解析 errors=0。

### 未确认

- RecyclerView 手势在目标设备上的消费/滑动体验。
- `ADInfo` 构造返回 null 后所有上层 caller 的实际渲染行为。
- 输入组件在特定微信主题、键盘和多窗口下的运行时类型变化。
- 具体 15 参数 QBar 分支在本 APK 中是否由其它灰度/热更新代码另行到达。
- 朋友圈广告去除、扫码来源替换、输入 Hint 与滑动引用的真机效果。
- 默认版本集合的横向兼容；本次只有用户指定 8.0.78 APK，有意没有把该单版本证据外推到其它微信版本。

## 6. 输出材料

- `wxenh120_features.py`：只读、逐 DEX、边界指令证据脚本。
- `wxenh120_features.json`：结构化输出。
- `wxenh120_features.txt`：可读方法、参数、字段、调用窗口和 DEX 地址。

本报告不修改 app 源码，不提供未由目标 APK 证实的混淆名称，不读取实际聊天库，不发消息，不执行插件。
