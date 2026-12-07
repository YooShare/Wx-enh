# 3.0.8 消息显示时间：接入与只读证据

本次只接入独立 `MessageDetailsFeature`，ID 为 `MessageDetailsSettingsProvider.FEATURE_ID` / `yoo_message_time`。它通过只暴露消息相关方法的 `MessageDetailsHooks` 接口复用休眠的 `YooExtraHooker`，没有调用聚合 `install()`，没有登记群历史、红包详情、网页风险扩展。首页产品登记与当前 Miuix 页面接线由主代理/UI 代理独立完成。

参考为只读工作树 `.dev-tools/cross-version-reference` 的 `b9863a7be030823f1d53ec0f1db69b07c4d74fec`，核对了 `HchatExtraFeature`、`HchatExtraSettings`、消息详情设置与队列实现。当前 dev.yoo 休眠实现已有对应模板/布局逻辑，本次没有复制整份 3k 行聚合功能。

## 设置与行为

保持 `YooExtraSettings.PREFS_NAME = Yoo_extra_config` 和原有 13 个配置键：启用、模板、时间格式、字号、四方向间距、明/暗文字与背景、内容格式化。保留现有字号 8–16sp、间距 -6–12dp、默认 `HH:mm:ss` 与 `${time}`。消息专用旧配置迁移只读取 `message_details_` 前缀，保留当前值和其它聚合扩展配置。

消息上方附加标签继续支持 `${token}` / `$token`：`time`、`relativeTime`、`type`、`appType`、`baseType`、`direction`、`talker`、`createTime`、`typeDec`、`typeHex`、`msgId`、`msgSvrId`、`atUserList`、`rawAtUserList`、`mentionedUsers`。未知 token 原样保留；错误时间格式回退 `HH:mm:ss`，缺时间戳输出空字符串，避免把当前时间伪装为消息时间。

标签挂在经确认的头像相对布局容器，使用四方向间距与原生时间锚点。头像隐藏时保留 MaskLayout/头像容器锚点兼容；嵌套 RelativeLayout 可使用实际相对父容器。变更锚点时恢复旧容器 padding。原生消息点击、长按和 timeTV 不由此功能替换。系统/撤回/拍一拍/通话状态行不插附加头像时间；原生展示保持。

完整绑定与 payload 绑定先清理旧标签，再在最外层绑定结束后挂载一次。已验证适配器的 typed getItem 是当前消息源，内部包装对象不能覆盖它，适配器明确缺消息时也不能用旧包装补回。支持离屏清理、缓存行重附着校验、真正回收时失效旧 token、禁用清理和重新启用已有行刷新。弱引用保存行/holder/消息关系，避免弱表 value 反向持有 key；销毁时注销偏好监听、取消观察器、恢复 padding 并解除消息 hook。

模板包含 `type` 时继续受控安装合并转发记录的类型附加标签，复用上游已有 `ForwardedRecordTypeLabels`；这不安装群历史、红包或网页功能。其数据类型字段缓存已按当前运行时指纹及 `record-type-fields-v2` schema 分区。

## APK 身份与并行路径检查

仅只读用户提供的两个 APK，使用仓库 `scripts/apk_evidence/dex.py` 在 DEX 指令边界提取字符串、字段、调用与代码 SHA-256。没有 DexClub 可调用工具时没有猜测混淆名；没有执行微信、读取聊天数据库/真实消息、运行 Gradle、签名或推送。

| APK | SHA-256 |
| --- | --- |
| 微信 8.0.78 | `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba` |
| 微信 8.0.80 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` |

| 角色 | 8.0.78 | 8.0.80 |
| --- | --- | --- |
| 聊天完整绑定 | `adapter.k.E0(vv5.s0,int)` | `adapter.k.C0(qw5.s0,int)` |
| 公共父类完整绑定 | `WxRecyclerAdapter.E0(vv5.s0,int)` | `WxRecyclerAdapter.C0(qw5.s0,int)` |
| payload 绑定 | `WxRecyclerAdapter.F0(vv5.s0,int,List)` | `WxRecyclerAdapter.D0(qw5.s0,int,List)` |
| 通用消息业务绑定 | `xl5.g.h(vv5.s0,vv5.c,int,int,boolean,List)` | `nm5.g.h(qw5.s0,qw5.c,int,int,boolean,List)` |
| typed getItem | `adapter.k.X0(int):storage.e9` | `adapter.k.W0(int):storage.f9` |
| getItem bridge | `adapter.k.getItem(int):Object → X0` | `adapter.k.getItem(int):Object → W0` |
| 包装到原生消息 | `am5.d.d → hn5.a.b → storage.e9` | `qm5.d.d → xn5.a.b → storage.f9` |
| 原生时间字段 | `viewitems.h0.timeTV:TextView` | `viewitems.h0.timeTV:TextView` |
| 回收入口 | `WxRecyclerAdapter.onViewRecycled(androidx.recyclerview.widget.k3)` | 同形状入口 |

原生消息继承链字段已独立核对：78 由 `im.c8`、80 由 `lm.d8` 声明 `field_msgId:J`、`field_msgSvrId:J`、`field_createTime:J`、`field_type:I`、`field_isSend:I`、`field_content:String`、`field_talker:String`，与现有详情读取及原生消息识别结构一致。

两版完整绑定都调用其 WxRecyclerAdapter 父实现，父实现与 payload 实现均调用公共 `vv5.r.h` / `qw5.r.h`，由同一实际业务 `g.h` 实现完成原生时间与消息行绑定。聊天适配器自身 `getView(int,View,ViewGroup)` 两版均为空桩；不能凭保留方法名将其当作旧聊天列表绑定。

额外全 APK 检查每版均有 41 个 `viewitems.h0.timeTV` 字段引用方法。除通用 `g.h` 外，其余是 holder 创建、DyeingTemplate、少数具体 viewitem 绑定或点击逻辑，没有确认第二套独立旧 ChattingListAdapter 通用绑定。没有只取第一个字符串候选，也没有把 gallery/选择/搜索列表的 getView 当成聊天列表。定位器会枚举所有满足六参形状与实际 timeTV 字段证据的业务绑定，不依赖候选排序。

主要方法的 DEX 与代码哈希：

| 目标 | DEX | 代码 SHA-256 |
| --- | --- | --- |
| 78 聊天完整 E0 | classes11.dex | `cec0c1a041d1a69da2da3a15a121faf45548b1bcf40be3056f183eb12d572f87` |
| 78 payload F0 | classes10.dex | `bcd329359e2f70baf092d24e039c0351be3aa030e173b82d5764e7ca24c27888` |
| 78 消息业务 h | classes11.dex | `b38230aa6962089168ae5f23ae6461d06e62fa3a90a9b129dc6e982e616110a5` |
| 80 聊天完整 C0 | classes11.dex | `2dcb48cb74c087e6251bfbc360e88ae0f615df1043d04468ad372d12f68be9c4` |
| 80 payload D0 | classes2.dex | `b7814c0372f416e94dd29428485a182c62ed6ef9e25e80ccf063d12b9289571f` |
| 80 消息业务 h | classes11.dex | `baa07d2891425944b23ddae208e9ad2369f083ad8a0ba574b972fc1a6305c1de` |

合并转发附加类型：78 `record.ui.h0.getView` 在 classes12.dex，80 同方法在 classes15.dex；详情页为 78 `RecordMsgDetailUI.s7()`、80 `RecordMsgDetailUI.N7()`，锚点 `record_nest` / `record_show_share`。实际 `getItemViewType` 与 getView 读取同一个 int datatype 字段的检查保留。

## 调度、缓存与回归

两个消息安装任务由已有 `DexInstallScheduler` 的 BRIDGE 阶段串行调度。主任务只有完整绑定、payload、所有业务绑定和回收 hook 都安装成功才返回 true；失败不会提前设置已安装标记。专用 `MessageDetailsLocator` 在同一共享串行门内复用已验证 `WxEnhFeatureLocator.swipeBinding` 的完整/payload/getItem 合同，保留 78/80 精确快路和未知版本动态定位。缓存读取/写入前实时取得 runtimeKey，另加 `message-details-paths-v1` schema，不保存在构造时固定的 key。取消异常含反射包装继续向上抛出，行绑定/偏好/附着/预绘制回调不启动 DexKit。

本次命令：

```powershell
python scripts/run_wx308_message_time_tests.py --project-abi
python scripts/tests/wx308_message_time/apk_evidence.py --apk-dir 'E:\deepseek\Own\WX' --output 'E:\deepseek\Wx-enh\.dev-tools\research\wx308\message-time-final'
```

第一条使用实际生产状态栈、弱行状态、模板、偏好迁移、专用定位器、pre-draw/attach 队列和类型分类器；Android 观察器、缓存、反射和 DexKit 输入使用显式合成边界。覆盖完整/payload 嵌套绑定、适配器优先级、权威空消息、复用/旧 token 失效、关闭销毁、模板与格式容错、并行候选、暖缓存、runtime/ClassLoader 隔离、损坏缓存和取消传播。复用原队列回归时发现并修复“同一 attach listener 被旧 dispatch 快照用于新绑定”的缺陷。完整生产 hooker/独立功能与当前公共 locator/scheduler 另对真实 Android API/DexKit AAR 编译；链接其它公共 API 使用已有项目 dependency class，不调用 Gradle，不执行生成的 Android 功能。

结果：生产状态/模板/偏好与 detach 清理 9 例、专用 locator 5 例、原队列回归 14 例、消息类型 96 断言全部通过；完整消息生产源码的真实 Android/DexKit ABI 编译通过。两版 APK 的完整/payload/业务/包装/消息字段与各 41 个 native time 引用检查通过。

测试及取证输出全部在外层 `.dev-tools/research/wx308/message-time-*`，无真实用户数据。合成 JVM 测试证明对应生产逻辑及 ABI 编译，不等于 Android 布局测量、微信 ART/Xposed 安装、设备滚动视觉、不同头像布局或实际用户配置体验已经通过。其它微信版本没有此次 supplied APK 横向验证；未知版本动态机制保留，实际可用性需对应宿主证据与设备验证。
