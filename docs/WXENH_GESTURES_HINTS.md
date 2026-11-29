# Wx-enh：滑动手势与输入框提示

## 范围与复用原则

本轮在微信 **8.0.78（3180）ARM64 / libxposed API102** 专版恢复原 Hchat 的两项完整功能，保留原设置键、默认值、消息/脚本接口和 JNI 兼容。注册、产品目录、入口、R8 与 UI 主路由由主整合负责；没有另造简化的文本复读器或静态输入提示 demo。

| 功能 | feature ID | Provider | 原页面 |
| --- | --- | --- | --- |
| 滑动手势 | `swipe_quote` | `SwipeQuoteSettingsProvider` | `SwipeQuoteMiuixPage`，原函数在 `MiuixSettingsPageSections.kt`，原三开关可直接复用 |
| 输入框提示 | `input_hint` | `InputHintSettingsProvider` | `InputHintMiuixPage`，原函数在 `MiuixSettingsPage.kt`，含变量编辑与预览 |

本子任务没有修改 FeatureRegistry、UIRegistry、现代入口、兼容桥、构建文件、R8、公共玻璃 UI、Pages 或 Sections。

## 滑动手势保留矩阵

设置文件保持 `Hchat_swipe_quote_config`，以下三个独立开关默认均为 `false`：

| 设置键 | 行为 |
| --- | --- |
| `swipe_quote_enable` | 左滑引用回复：设置微信原生 ChatFooter 引用状态，聚焦输入并拉起键盘；不代替用户发出引用消息 |
| `swipe_repeat_enable` | 右滑复读：复读到当前聊天，保留原生快速转发、引用与语音专用路径 |
| `repeat_menu_enable` | 长按菜单复读：保留自绘圆圈 `+1`、菜单置前与本次消息绑定；和右滑共用同一复读实现 |

- 保留 RecyclerView 拦截/触摸统一状态机、物理左右方向、纵向滚动让行、消息整行跟手、阈值松手触发、取消不发送、触觉反馈和位移/透明度复位。
- 左滑原生引用不经过模块 `sendQuote` 发送 API；由微信输入区完成后续发送。
- 右滑/长按保留文本、名片、图片、视频/短视频、表情、位置、支持转发的 AppMsg（含文件与音乐等）、引用消息和语音原逻辑。红包/转账保持原排除规则。
- 复读优先读取本地记录，未就绪时使用绑定阶段已持有的原生消息；AppMsg/引用保持原 payload 类型归一化与群聊正文处理。
- 普通媒体保留 `MsgRetransmitUI` quick-share 路径和原 extra；语音保留公共 Voice API 的文件定位、真实时长解析与发送路径。业务能力没有裁剪为仅复读普通文本。
- 菜单创建/点击继续复用公共 `SingleMessageMenuLocator`，本次不重写共享菜单、发送器或语音 JNI。

### 8.0.78 静态适配依据

由主侧对用户指定 APK 完成只读字节码核验，详见 `WXENH_120_EVIDENCE.md` 和归档内对应 JSON/文本：

- 聊天适配器绑定入口：`com.tencent.mm.ui.chatting.adapter.k.E0(vv5.s0,int):void`，classes11.dex，code `0x43b490`。
- 消息读取：同类 `X0(int):com.tencent.mm.storage.e9`，code `0x43afe0`；`getItem(int):Object` 桥接直接委托 X0。运行时排除 void 返回的同签名方法，避免沿旧版本 `J0/K0` 假设缓存非 getter。
- 原生引用：`ChatFooter.V1(String,long,p95.i):void`，classes3.dex，code `0x398f54`；第三参不是泛化的 Object 消息对象，应按该方法的实际语义使用。
- `rb4.i1` 在目标 APK 的 17 DEX 中没有定义；依赖该类及 `component.i/g/M0` 的旧版本辅助路径删除，不伪装为此版本可达。
- 引用入口解析应在统一安装阶段完成，不在用户的触摸回调里启动共享 DexKit 查询；已有描述符继续使用目标运行环境 key 隔离缓存。

静态签名和调用边存在，不等于已经在手机上滑动、发出消息或验证键盘/引用布局。

### 生命周期与安全的消息绑定

原实现没有适配器销毁入口，语音 worker 创建后也没有 shutdown；键盘延时闭包直接持有 footer。行重绑时，一旦新数据不支持，旧消息绑定还可能遗留。

本轮局部修复围绕以下边界，不更换业务发送链：

- Feature 销毁调用适配器 destroy，失效后台工作、取消自己的 Handler 队列、复位跟手视图和父级拦截状态、清空当前菜单目标与运行时缓存。
- 新生产 helper `SwipeQuoteWorkScope` 仅在第一次语音任务时创建单线程 worker；关闭幂等，shutdownNow，关闭后的提交返回 false，已在 executor 队列中的 wrapper 即使晚到也检查失效状态。
- 正在执行且底层忽略中断的读取不宣称被立即终止；业务和 UI 交付点仍须检查 scope 及账号状态，再决定是否执行发送。
- 新绑定开始先清理旧 root target；触摸终止时再次检查会话/本地 ID 是否仍是同一绑定，避免 RecyclerView 复用旧行后操作上一条消息。
- 触摸 state 的行引用使用 WeakReference，防止 WeakHashMap 的 value 经 hit/visualRow 反向持有自己的 key 或 Activity。
- 延时键盘操作限定到仍存活的 feature/附着 footer，并使用弱目标；不把 Activity 直接放进 Toast 延时闭包。

真实挂钩句柄仍由公共 HookRegistry 管理，安装代次与全量卸载的行为保持原有机制。不能只清功能的 installed 布尔值却遗留句柄，也不在此目录重写现代桥。

## 输入框提示保留矩阵

设置文件保持 `Hchat_input_hint_config`；功能开关 `input_hint_enable` 默认关闭，统计开关 `input_hint_statistics_enable` 默认开启。提示模板键 `input_hint_template` 与默认文案 `今日已发${totalMsg}条` 保持不变。

| 变量 | 原中文名称/语义 |
| --- | --- |
| `${totalMsg}` | 发送总数 |
| `${textMsg}` | 文字消息数 |
| `${textWord}` | 文字字数（Unicode code point，不按 UTF-16 单元） |
| `${emojiMsg}` | 表情消息数 |
| `${transferMsg}` | 转账消息数 |
| `${redBagMsg}` | 红包消息数 |
| `${fileMsg}` | 文件消息数 |

- 保留原中文变量插入器、光标编辑、实时预览、保存、取消、重置和统计开关，空/空白模板使用原默认值；未知占位符保留原文。
- 保留本地自然日时区边界、完整消息表与分表汇总、实际出站记录统计、按本地消息 ID 去重、状态变化增量更新、删除触发重校准和读取失败保留上次有效快照。
- 手动、模块和脚本发出的消息只要进入真实出站记录，仍使用同一统计快照；没有改成只统计“发送按钮点击次数”。
- 运行时仍从稳定 ChatFooter 挂载入口定位真实输入接口，复用 ScriptSendButtonHook 的 input resolver，而不是遍历全局 TextView。
- 输入对象不必继承 TextView；稳定 `getHint()` / `setHint(CharSequence)` 反射接口保持支持。
- 关闭或销毁时只在当前提示仍等于模块写入值时恢复原 hint，避免覆盖微信后来写入的其它提示。

### 统计仓库的共享边界

`OutgoingMessageStatsRepository` 同时被输入框提示、发送文本格式和设置页预览复用。此子任务最终没有扩写统计仓库的订阅/worker 架构；其共享进程级缓存、数据库订阅与串行 worker 保持原实现，不能把功能 UI 开关关闭或单个 view 解绑描述成“全局统计 worker 已销毁”。

InputHintFeature 原有 BaseFeature 跟踪统计 listener，并在功能销毁时 unsubscribe。主侧已落实最小收口：自有 Handler 销毁时清队列、所有待绑定/刷新输入用弱引用且检查 active，恢复原 hint 也仅用弱目标且校验仍为本功能写入；统计 Subscription 解绑后清空 action，但共享仓库的数据库观察、worker 和缓存算法保持原行为。这是运行时引用释放修复，不改变统计计数与自然日语义。

本轮模板回归不读取真实数据库，也不验证完整统计仓库的监听/持久化；这些界限与保留功能应分别陈述。

## 未就绪补装与主侧接线

- SwipeQuoteFeature 在安装阶段登记两项统一调度任务：`swipe_quote`（适配器/触摸/footer/重发完成）与 `swipe_quote:repeat_menu`（长按菜单）；返回 true 才结束补装，并订阅 `Events.DexReady` 重新调度。
- InputHintFeature 直接安装稳定 ChatFooter 挂载 Hook；DexReady 再次尝试输入 Hook 和统计 listener，避免启动时公共 API 未就绪被永久当成功。
- 这两个目录不负责注册入口：主侧在 FeatureRegistry 与产品 catalog 加入原 feature ID/provider，并分派到已有设置页即可。原页面已使用公共组件，无需修改禁区文件。
- Hook 补装必须遵循全局取消代次；旧 in-flight installer 不能在销毁后重新挂钩。实例 active/work gate 与 HookRegistry 各自解决不同层级的问题。

## 隔离回归

新增 `scripts/run_wxenh_gestures_hints_tests.py`，直接编译生产的 `SwipeQuoteWorkScope.kt`、`InputHintSettings.kt` 与对应 JUnit4 测试；使用已缓存 Kotlin 编译器和本地 JUnit/Hamcrest，离线执行。

```sh
python3 scripts/run_wxenh_gestures_hints_tests.py \
  --junit-jar /root/workspace/toolchain/junit-4.13.2.jar \
  --hamcrest-jar /root/workspace/toolchain/hamcrest-core-1.3.jar
```

测试共 15 项：

- 7 项真实工作 scope 契约：worker 惰性/复用、未执行的排队操作在关闭后失效、关闭后的提交、幂等 shutdown、RejectedExecutionException、不可中断在途读取之后的交付 lease，以及行绑定身份校验。
- 8 项真实模板/设置契约：原 schema/default、空白归一化、七变量、重复与未知 token、Unicode/换行、Long 精度、原偏好键读取、本地自然日/时区。
- CountDownLatch 控制在途时序，没有 sleep/忙轮询，没有依赖 GC 偶然回收；所有 await/线程回收都有有界超时。
- Suite 校验实际 runCount 与反射取得的 @Test 数一致，任何忽略、assumption 跳过或失败均失败退出。

Android Context/SharedPreferences、HchatStorage 与统计仓库只作为最小链接 fixture；一旦测试试图打开真实偏好或查询统计仓库会抛错。没有触摸注入、ART Hook、真实发送器、聊天库或用户插件。Helper 的生命周期测试不冒充对完整 Android Adapter、Handler、UI 提示渲染或消息计数仓库的设备回归。

主侧实际运行结果：**15 项全部通过，跳过 0**。主侧同时闭合 SwipeQuoteFeature 的工作 scope、弱 row/visualRow、精确 X0/getItem 与 V1、账号复查、弱键盘回调并移除失效 legacy component 分支。本测试只证明被编译真实 helper/模板的契约，不等于完整手势与输入栏渲染实机验证。
