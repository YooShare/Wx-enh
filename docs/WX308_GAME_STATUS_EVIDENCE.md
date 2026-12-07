# 3.0.8 指定骰子猜拳与状态词限制证据

> 3.1.0更正：下文是3.0.8当时实现记录，其中“目标size必须为正”的前置条件已确认错误。78/80清单导入的合法内置结果size初始为0，发送准备阶段才测量并填充。3.1.0允许0、仍拒负值，保留原生元数据；详见 [本次宿主证据](WX310_GAME_HOST_EVIDENCE.md) 与 [修复说明](YOO_310_RELEASE.md)。不要沿用本历史段落重新加回`size>0`门控。

本项仅覆盖 `gameemoji/**`、`statuslimit/**` 及其独立合同/定位器。保留 `dev.yoo` 命名、现有产品设置、配置键及 Miuix 运行时选择器。全局目录、启用策略、版本、公共 UI、缓存核心及发布由主代理接线；此前 Code45/46 工作树不回退、不覆盖。没有修改 Own、上游参考或任何微信 APK，没有执行微信、读取聊天/凭据、运行 Gradle/签名或推送。

## 样本与方法

| 样本 | APK SHA-256 | 本项静态核验 |
| --- | --- | --- |
| 微信 8.0.78 | `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba` | 发送/随机化/表情字段、原生结果清单、状态词 watcher 与截断字段 |
| 微信 8.0.80 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` | 同上，并核验并行 SendEmojiTask 入口 |

只读上游固定为 `b9863a7be030823f1d53ec0f1db69b07c4d74fec`；对比 `h.Hchat/hooks/items/gameemoji`、`statuslimit`。DexClub 此前不可用，本项使用仓库 `scripts/apk_evidence/dex.py` 指令边界解析器直接读取真实 APK DEX。临时提取/报告只写外层 `.dev-tools/research/wx308/game-status-*`，不把 DEX 或 APK 复制进源码。

本地取证文件包括 `game-status-78.json` / `game-status-80.json`、`game-status-detail-*`、`game-status-manager-disasm-*`、`game-status-task-*` 和 `game-status-manifest-*`；其中原始 `assets/custom_emoji/manifest.xml` 同时给出游戏类型、目录与全部结果 MD5/文件名/协议内容。

## 原实现缺口

休眠代码并非完整功能。游戏表情仅 Hook 旧 sender，按字段名存在即可安装；`startsWith("dice")` / 任意 `type="2"` 子串会误匹配；12 项原对象写入失败后可能残留混合元数据；取消、重复回调、Activity 销毁及卸载没有完整的单次消费/释放保障。状态词扫描 Activity 中所有值为 10 的 int，且类/构造目标缺失也标记 installed。

本轮替换这些实现，不保留值为 10 的全字段扫描、宽松游戏子串识别或新旧缓存兜底分支。

## 游戏发送的真实入口与随机化

以下成员都在 `classes12.dex`。生产定位不硬编码表中的混淆名。

| 角色 | 8.0.78 | 8.0.80 |
| --- | --- | --- |
| 用户点击管理器 | `b72.h.W(Context,String,String,MsgIdTalker,int):boolean` | `i82.h.W(Context,String,String,MsgIdTalker,int):boolean` |
| 旧发送器 | `feature.emoji.b0.sj(String,EmojiInfo,storage.e9,MsgIdTalker,p95.d,int):void` | `feature.emoji.b0.Vj(String,EmojiInfo,storage.f9,MsgIdTalker,ga5.d,int):void` |
| emoji registry 单例 | `storage.m5.f():m5` | `storage.n5.f():n5` |
| emoji storage getter | `m5.c():gh5.l` | `n5.c():wh5.l` |
| 原生按 MD5 读取 | `gh5.l.G2(String):EmojiInfo` | `wh5.l.i3(String):EmojiInfo` |
| 并行任务 gate | 此 manager 没有该被调用分支 | `i82.h.Y(String,EmojiInfo,storage.f9,MsgIdTalker,ga5.d,int):boolean` |

业务锚点为 `sendEmoji: context is null` / `sendEmoji: emoji not found`、`MicroMsg.EmojiFeatureService` / `NetSceneUploadEmoji: msgId`、`trySendEmojiTask failed, fallback legacy`。定位器要求完整签名、唯一候选，以及 manager 的真实调用边串起单例→storage→按 MD5 读取；新任务 gate 若存在，必须与 sender 六参完全一致并包含其已证实的 fallback 锚点。未满足合同即本项返回未就绪，不阻断全模块，也不退回版本白名单。

**仅替换 manager 的 MD5 参数并不可靠。** 80 `W` 的 PC `0x0052` 读取 catalog，调用 `EmojiInfo.s0(int)`；后者对 49/50 返回 true。随后原生 `D3(catalog)` 建游标，在 PC `0x00b6` 调用 `Q(0,count-1)` 随机选行。即使传入某个结果 MD5，只要原生记录 catalog 为 49/50，仍会再次随机。78 存在相同语义分支。此方案已经否决。

最终实现让 manager 只承接固定结果/选择结果意图，然后在 **旧 sender 与 80 新任务 gate 两个实际最终入口** 替换 EmojiInfo 参数。80 `Y` 在 PC `0x006a` 将收到的 IEmojiInfo 放入 `feature.emoji.kb` DTO，PC `0x0085` 调用任务提交方法；因此选中对象在异步派发前已进入原生 DTO。跨线程工作持有完整私有 EmojiInfo，未依赖调用线程的 ThreadLocal。ThreadLocal 仅用于 manager 的同步调用范围及防止同一事件二次选择，回调退出后恢复；无意图的直接 task 调用在“发送时选择”模式下沿原生 false→legacy fallback 进入唯一 selector。

## 结果清单与成套元数据

真实清单中猜拳目录为 `0x31`（49），骰子目录为 `0x32`（50）；对应协议为猜拳 `type=1,content=1..3`，骰子 `type=2,content=4..9`。

| 结果 | 原生文件名 | 原生标识 MD5 | 协议 content |
| --- | --- | --- | --- |
| 剪刀 | `jsb_j.png` | `514914788fc461e7205bf0b6ba496c49` | 1 |
| 石头 | `jsb_s.png` | `f790e342a02e0f99d34b316547f9aeab` | 2 |
| 布 | `jsb_b.png` | `091577322c40c05aa3dd701da29d6423` | 3 |
| 骰子 1 | `dice_1.png` | `da1c289d4e363f3ce1ff36538903b92f` | 4 |
| 骰子 2 | `dice_2.png` | `9e3f303561566dc9342a3ea41e6552a6` | 5 |
| 骰子 3 | `dice_3.png` | `dbcc51db2765c1d0106290bae6326fc4` | 6 |
| 骰子 4 | `dice_4.png` | `9a21c57defc4974ab5b7c842e3232671` | 7 |
| 骰子 5 | `dice_5.png` | `3a8e16d650f7e66ba5516b2780512830` | 8 |
| 骰子 6 | `dice_6.png` | `5ba8e9694b853df10b9f2a77b312cc09` | 9 |

基础选择图标为 `jsb.png` / `9bd1281af3a31710a45b84d736363691`、`dice.png` / `08f223fa83f1ca34e143d1e580252c7c`。普通表情只因文件名前缀或 XML 中出现 type 属性不会被识别；最终对象还须处于 native game catalog，元数据矛盾时拒绝。

12 项字段在 78 的 `im.w2`、80 的 `lm.w2`（EmojiInfo 的父类）中均为可写实例字段：

- int：`field_size`、`field_catalog`、`field_reserved3`、`field_reserved4`、`field_source`。
- String：`field_md5`、`field_content`、`field_name`、`field_svrid`、`field_groupId`、`field_designerID`、`field_thumbUrl`。

生产先通过上表真实原生读取链取得目标结果 EmojiInfo，验证 MD5、文件名、catalog 和完整 gameext 协议及正 size；使用两版都存在、仅通过 getter 读取源的 `EmojiInfo(IEmojiInfo)` 构造副本，再将上述 **原生目标记录的全部 12 项实际值** 快照写入并逐项读回复核。全部成功才提交新参数；中途失败只丢弃私有副本。原生共享对象从未写入。

**size、groupId 等不是从旧上游常量推算。** 例如 APK 内 `r/h/dice_2.webp` 为 2272 字节，休眠代码曾硬编码 2278；原生结果标识 MD5 也不能当成现代 WebP 压缩资源的 MD5。生产已删除全部硬编码 size 和假定所有 groupId=`50` 的策略，保留 native record 的精确 size/groupId/source/其余元数据。这样既修复猜拳目录，又不会构造一组仅部分更新的元数据。

## 配置、选择器与生命周期

沿用以下 ID 和配置，默认均关闭：

- 功能 `game_emoji_result`；配置 `Yoo_game_emoji_config`；键 `game_emoji_fixed_result`、`game_emoji_pick_before_send`、`game_emoji_dice_result`、`game_emoji_rps_result`。骰子范围 1..6；猜拳 1=剪刀、2=石头、3=布。两模式同时开启时“发送时选择”优先。
- 功能 `status_text_limit`；配置 `Yoo_status_text_limit_config`；键 `status_text_limit_enable`。

运行选择复用 `VoiceForwardMiuixDialog.showChoices`。该 API 先同步 dismiss、再在下一动画帧通知选中；本项 token 保留到该帧，未选中则第二帧取消，并有只释放、不发送的 1 秒脱窗清理。取消/关闭、无有效 Activity、销毁、开关关闭、选择器异常和卸载均不重放。单个待选事件通过同步 claim 消费一次；重复回调、重复 dismiss、并发取消不可触发第二次发送。已有待选时的新触发不随机发送。

待选对象只弱引用 Activity；manager 参数中的 Activity Context 转为 Application Context。清理覆盖尚未执行的主线程任务、待交付选择、dialog handle、token payload 和 ActivityLifecycleCallbacks；卸载移除本项实际 Hook 句柄并关闭运行时。真正调用原生发送后的网络/服务端任务不可由本项撤销，未声称可中断已提交的宿主任务。

## 状态词局部截断证据

两版目标为 `com.tencent.mm.plugin.textstatus.ui.TextStatusDoWhatActivityV2` 内的个人状态词编辑，不是朋友圈正文或普通聊天框。

| 角色 | 8.0.78 | 8.0.80 |
| --- | --- | --- |
| 精确长度字段 | `p1:int`，final instance | `H1:int`，final instance |
| 构造赋值 | PC `0x00c7` const 10，`0x00c9` iput | PC `0x00c8` const 10，`0x00ca` iput |
| 状态词 watcher | `ui.k6.afterTextChanged(Editable):void` | 同左 |
| 普通状态词框 | `C:MMEditText` | 同左 |
| 自定义状态词框 | `y1:EditText` | `J1:EditText` |

watcher 先运行原生加权计数，PC `0x0043` 读取上述限制，`0x0047` 比较 count≤limit；超过限制才调用原生字符串截断器。该字段在本路径不参与乘除或索引计算。78 的计数/截断器为 `k62.m.a(v4):int` / `m.b(int,v4):String`，80 对应 `r72.m.a(y4)` / `m.b(int,y4)`。

定位用 watcher 的两个精确日志锚点，验证 TextWatcher、Editable→void、唯一 Activity owner 字段、实际读取的唯一 Activity int、两个具体输入框类型，以及同一计数器类的计数/截断调用边。缓存恢复仍重新校验此完整结构；不固化 `p1/H1/y1/J1/k6`。

开启时只在该 watcher **一次回调内部** 把唯一已证明字段临时设为 `Int.MAX_VALUE`，保留原生 watcher，其 after 无论宿主抛错还是开关变化都会恢复原值。关闭立即使用原生 10。这里没有沿用上游任意 2000 字本地上限，也没有修改其它值为 10 的 int、全局 InputFilter、EditText 或其它页面。

准确产品语义为：**解除该状态词编辑路径的本地 10 字截断**。没有修改或验证服务端接受长度、协议/展示端上限；离线证据不能证明任意长度发布一定成功。

## 实时缓存、串行安装与失败边界

两定位器每次解析实时读取完整 `DexMethodCache.runtimeKey(context,loader,schema)`；schema 分别为 `wx308-game-emoji-v2` 与 `wx308-status-text-v1`。本项独立偏好空间 key 变化即清空旧 descriptor 并保存当前 runtime；只存 descriptor，不静态保存 Method/Class。缓存命中完整恢复、当前 ClassLoader 与形状证书通过后不重扫；扫描后再次比对 live key 才保存/安装。

所有实际定位和相关挂钩都通过共享 `DexInstallScheduler` 串行门和其有界补装；回调不执行 DexKit 查询。目标缺失、歧义、缓存损坏或 Hook 失败返回 false；游戏多入口批次有一项失败则回滚已装句柄，不能宣称 installed。取消异常及反射包裹取消向调度器传播，卸载后旧任务拒绝安装。继续使用当前未知版本的分功能合同策略，没有引入固定全局版本白名单。

## 离线回归与待设备验收

运行：

```powershell
& '<现有 Python>' scripts/run_wx308_game_status_tests.py
```

跑手使用外层既有 JDK/Kotlin compiler 与项目实际 DexKit AAR，不运行 Gradle、不下载依赖。涵盖：

- 真实生产 Java 合同：269 条断言。九结果、协议内容、native metadata 原样复制、错误 int 类型、错误 sender、非游戏/冲突身份、错 ClassLoader、复制/字段写入故障、无部分原对象修改、取消/claim 并发单次消费、status 范围与类型合同。
- 实际生产 Kotlin feature/runtime：41 条断言。开关、固定/选择优先级、manager 再随机化后最终校正、直接 legacy、Task 提交前捕获对象、新线程交付仍保留结果、先 dismiss 后选中、重复回调、取消/销毁/卸载/无 owner/弹层失败/排队卸载、引用释放、原生状态字段异常恢复、缺目标和部分 Hook 失败不误报 installed、runtime 改变补装。
- 完整两个生产 locator 针对实际项目 DexKit AAR 的独立 ABI 编译，另加 schema、串行门、取消传播、唯一候选、无全局输入限制等源合同。

以上是 APK 静态证据与合成 JVM 回归，不是 ART Hook、真实微信 UI 或服务器验收。最终 R8/统一编译及发布由主代理处理；设备仍须验收 78/80 的九结果、固定和每次选择、撤销/关闭/切换开关、两状态词输入框超过 10 字、普通聊天等其它输入限制保持原生行为。
