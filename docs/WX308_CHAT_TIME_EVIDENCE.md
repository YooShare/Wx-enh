# 3.0.8 会话时间样式接入证据

本项完整接回上游 `b9863a7be030823f1d53ec0f1db69b07c4d74fec` 的会话时间设置语义，并将定位、绑定与卸载适配到真实 8.0.78 / 8.0.80 APK。上游与当前休眠实现的 `ChatTimeStyleFeature`、`ChatTimeStyleSettings`、`ChatTimeStyleSettingsProvider` 及上游设置页均已完整核对。

本项独占修改 [chattime](../app/src/main/java/dev/yoo/hooks/items/chattime/ChatTimeStyleFeature.kt)、[测试入口](../scripts/run_wx308_chat_time_tests.py)、[回归夹具](../scripts/tests/wx308_chat_time/README.md) 与本证据文档。功能登记和现有 Miuix 页面分发由主代理、UI 代理分别接线；本项没有修改 FeatureCatalog、Registry、Enablement、Miuix、入口、版本、其它功能或缓存核心，也没有改写 Code45/46 的已有未提交成果。

## 配置合同与完整语义

ID 保持 `chat_time_style`，配置文件名保持 `Yoo_chat_time_style_config`，设置提供者保持 `ChatTimeStyleSettingsProvider`。参数定义在 [ChatTimeStyleSettings](../app/src/main/java/dev/yoo/hooks/items/chattime/ChatTimeStyleSettings.kt)。

| 配置键 | 类型 / 默认值 | 行为 |
| --- | --- | --- |
| `chat_time_enable` | Boolean / `true` | 关闭时恢复微信绑定后的原文与可见性 |
| `chat_time_mode` | String / `original` | 下列四模式；未知值归一为 `original` |
| `chat_time_format` | String / `yyyy-MM-dd HH:mm:ss` | `custom` / `every` 的日期格式 |

| 模式 | 完整语义 |
| --- | --- |
| `original` | 保留微信原样，包括原生间隔、隐藏行和原生文本 |
| `custom` | 只替换原生可见的时间文本，保留该行原生可见性与原生间隔 |
| `every` | 每条有效消息的原生时间行均设为 VISIBLE，并按指定格式显示 |
| `hidden` | 原生时间行设为 GONE，保留可恢复的原生文本快照 |

上游本项没有字体、颜色、字号配置。未新增该类设置。格式使用独立的 `SimpleDateFormat` 实例；空白、非法格式、超过 512 字符的输入回退到默认格式；导入配置类型错误也回退。没有挂钩全局日期函数、微信通用 formatter 或其它页面时间。

## 只读 APK 身份

只读取用户指定的两份 APK；SHA-256 与本机 SDK `aapt2 dump badging` 联合核验：

| APK | 包 / 版本 | SHA-256 |
| --- | --- | --- |
| `微信_8.0.78.apk` | `com.tencent.mm` / 8.0.78 / 3180 | `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba` |
| `微信_8.0.80.apk` | `com.tencent.mm` / 8.0.80 / 3220 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` |

DEX 定义、指令边界、字段引用、调用边及代码 SHA 均通过项目已有 [dex.py](../scripts/apk_evidence/dex.py) 解析。本机缓存 DexKit AAR 的 `MethodData`、`UsingFieldData`、`FieldData`、查询与反射 ABI 经 `javap` 核对，并进行完整源码独立编译。没有依赖不可用的 DexClub，也没有执行 APK。

## 实际绑定目标与列表路径

| 版本 | 原生聊天绑定方法，均在 `classes11.dex` | 方法指令 SHA-256 |
| --- | --- | --- |
| 78 | `Lxl5/g;->h(Lvv5/s0;Lvv5/c;IIZLjava/util/List;)V` | `b38230aa6962089168ae5f23ae6461d06e62fa3a90a9b129dc6e982e616110a5` |
| 80 | `Lnm5/g;->h(Lqw5/s0;Lqw5/c;IIZLjava/util/List;)V` | `baa07d2891425944b23ddae208e9ad2369f083ad8a0ba574b972fc1a6305c1de` |

两版均包含精确业务锚点 `MicroMsg.MvvmChattingItem`、`[onBindView] finish position:`，实际读取和写入 `Lcom/tencent/mm/ui/chatting/viewitems/h0;->timeTV:Landroid/widget/TextView;`。该字段的定义及 `h0.create(View)` 赋值也已核对。根视图使用已存在的 `itemView` / `convertView` 字段，时间 TextView 必须属于当前根视图；没有猜测任何资源 ID。

完整与 payload 的调用边为：

| 版本 | 完整刷新 | payload 刷新 | 共同转换器 |
| --- | --- | --- | --- |
| 78 | 聊天 `adapter.k.E0(s0,int)` → `WxRecyclerAdapter.E0(s0,int)` | `WxRecyclerAdapter.F0(s0,int,List)` | `vv5.r.h` 虚派发到 `xl5.g.h` |
| 80 | 聊天 `adapter.k.C0(s0,int)` → `WxRecyclerAdapter.C0(s0,int)` | `WxRecyclerAdapter.D0(s0,int,List)` | `qw5.r.h` 虚派发到 `nm5.g.h` |

`WxRecyclerAdapter` 方法的指令 SHA：78 E0=`e1891f236d30dfa212416ae84fc26a08401bbf05c3e7be307268cebf2320b325`，78 F0=`bcd329359e2f70baf092d24e039c0351be3aa030e173b82d5764e7ca24c27888`；80 C0=`2f23a6a0c8b35c813095be47696fca4a6e6d542c9c4749bd48404dd3abef9e58`，80 D0=`b7814c0372f416e94dd29428485a182c62ed6ef9e25e80ccf063d12b9289571f`。

两版 `g.h` 均为 concrete public 方法，并非 final。全 APK 继承关系枚举确认各自没有任何子类，因此目标 APK 没有绕过此实现的子类 override。绑定方法还调用 `viewitems.b0.n(BaseViewHolder,ChattingContext,MvvmMsgInfo,String)`，旧 ChattingItem 的具体渲染与现代/灰度消息项共同经过此处。对所有原生 `h0.timeTV` 引用方法的枚举也已纳入证据，未发现独立旧 ChattingListAdapter 的时间绑定入口。

两版聊天 `adapter.k.getView(int,View,ViewGroup)` 都是 `const/4 null; return-object` 空桩，指令 SHA 同为 `ce2ff1e7819b86272810a0693bcc0f8c4f16cfd0e2ea63423abd4d7d3d234fab`。其它聊天包下 `getView` 属于图库、选择等列表，不是聊天时间通用绑定。故本项不额外挂全局 Adapter / AbsListView 的 `getView`。

## 时间来源与结构匹配

实际 `g.h` 读取其聊天适配器的 `getData()[position]`，再取原生消息。78 实际字段路径为 `am5.d.d → hn5.a.b → com.tencent.mm.storage.e9`；80 为 `qm5.d.d → xn5.a.b → com.tencent.mm.storage.f9`。这些混淆名只记录为 APK 证据，不进入生产定位代码。

[ChatTimeStyleAccess](../app/src/main/java/dev/yoo/hooks/items/chattime/ChatTimeStyleAccess.kt) 按类型找到绑定器唯一 `WxRecyclerAdapter` 实例字段，绑定前快照同一 `getData()[position]` 的时间；无法读取该数据源时才用当前 item 参数。存在实际数据源但当前项无法解析时保留微信原样，不借用旧参数中的其它时间。消息按最多两层字段类型结构提取，并要求存储消息提供 `getCreateTime():long` / `getMsgId():long`；多消息歧义拒绝改写，接受尚无本地 ID 的有效时间消息，兼容秒/毫秒时间戳。没有添加 78/80/81 全局版本门。

## 缓存、调度与生命周期

[ChatTimeStyleLocator](../app/src/main/java/dev/yoo/hooks/items/chattime/ChatTimeStyleLocator.kt) 使用精确聊天锚点、6 参数绑定签名、根视图字段、唯一聊天适配器及真实 `timeTV` 字段引用共同验证；收集全部命中的并行绑定器，整组保存。缓存沿用 `Yoo_chat_time_style_method_cache`，新 schema 为 `chat_time_style_v3_native_rows`，槽位为 `chat_time_binders`。每次读写实时使用完整 `DexMethodCache.runtimeKey(context,loader,schema)`。整组缓存有效时不进行任何 DexKit 查询；损坏成员、当前 loader 无法解析、补丁或 runtime 身份变化都会重建该组。扫描期间身份变化不保存旧结果。

所有定位和关联安装只在现有 `DexInstallScheduler` 串行门内执行，BRIDGE 阶段登记；没有功能裸线程、主动 sleep 或修改共享缓存核心。首次空结果、解析异常、实际 Hook 失败返回 false，由现有调度器有限补装。真实调度器回归验证：首次加 6 次重试后停止，不产生第 8 次查询；部分安装失败保留成功句柄，下次只补缺项，已缓存目标不重新扫描。

每个运行生命周期捕获 HookRegistry generation 和自己的安装任务键，安装成功只在全部实际句柄成立时报告 true。destroy 不等待 DexKit 扫描，立即使该生命周期失效、注销偏好监听、释放自身句柄；扫描返回后检查失效并抛出取消。直接或反射包装的取消均向统一调度器传播，不伪装成普通失败重试。新生命周期可重新安装。

绑定前恢复旧快照，绑定后只捕获微信本轮实际结果；完整与 payload 共用逻辑。递归绑定只在最外层提交，原生异常保留原异常。所有四模式都记录原生快照，配置修改可立即刷新已有行，切回原样或关闭可完整恢复。主线程刷新合并并读取最新配置；弱视图记录带生命周期所有权，旧的延迟清理不能覆盖新生命周期已经重绑的行。当前 root/tag 替换后不再写旧 holder 的时间视图。

## 可复现验证与边界

执行：

```text
python -B scripts/run_wx308_chat_time_tests.py --verify-apks
```

测试编译全部生产 chattime 源码，并同时编译和执行生产 `DexMethodCache`、`DexCacheIdentity`、`DexInstallScheduler`、`HookRegistry`；只使用合成 Android、反射元数据与聊天对象边界。另一次独立编译排除合成 Android / DexKit 边界，改用本机已缓存 Android SDK 与真实 DexKit AAR API。

回归覆盖：完整配置默认值及四模式、非法格式和错误配置类型、原生间隔、全量/增量复用、陈旧 item 参数与原生数据源快照、新旧 holder、嵌套绑定、原生异常、零 ID/秒时间、歧义消息、整组缓存命中无重扫、补丁/loader/坏描述符失效、部分 Hook 失败补装、扫描中身份变化、取消传播、销毁与 generation 重装、旧清理与新绑定竞态、实际调度器首次补装与重试耗尽。

所有临时输出只写到外层 `.dev-tools/research/wx308/chat-time-*`。APK 证据 JSON 包含方法定义、DEX 位置、字符串、字段读写、调用边、指令 SHA、继承与空桩判定，可由上述入口重新生成。未执行微信进程、用户插件或聊天数据；未运行 Gradle、APK 构建、签名或推送。本证据证明静态目标、生产逻辑回归及 API 编译成立；真机滚动、各消息类型实际布局、微信热补丁后的运行表现仍需设备验收。
