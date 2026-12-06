# 微信 8.0.78 / API102：定时任务历史基线

## 范围与复用原则

以下记录的是此前仅保留聊天目标的历史基线及其验证范围；并非当前源码的完整范围。当前工作区已在该聊天实现上恢复上游朋友圈目标编辑与定时发布，目标类型、五种内容形式与设备验收边界见 [新增功能记录](YOO_ADDED_FEATURES.md)。聊天目标、内容、双发送通道和重复计划继续沿用本历史基线。

基础代码：`hooks/items/scheduledtask/ScheduledTaskFeature.kt`、`ScheduledTaskSettings.kt`、`ScheduledTaskSettingsProvider.kt`；设置页继续复用现有 Miuix 定时任务编辑器、联系人/收藏选择器、文件选择器及日期/时分/秒选择流程。

本任务未创建真实发送任务，未启用用户的任务开关，未调用发送 API、`executeNow` 或手机操控。隔离测试只构造内存 DTO 和读取 JSON 字符串。

## 当前新增/编辑任务页字号

- “发送到、发送通道、发送类型、重复方式、朋友圈形式”的下拉选择行，标题统一为首页开关行的 **15sp**，下方说明统一为 **12sp**；新增与编辑任务复用同一表单。
- 继续使用原 `WindowDropdownMenu`，仅在任务页局部覆盖行标题/说明对应的 Miuix `headline1/body2` 字号。颜色、字重、字体族、选项顺序、选中值、点击回调和选后收起规则不变；共享组件默认不启用覆盖，不改变其他页面。
- 已统一的输入行、开关行、信息行保持原样，页顶大标题、分组标题、输入内容和操作按钮不在此次字号调整范围内。模型、配置、排期、保存、立即执行与发送链路未改动。
- 本节只说明既有字号补丁；3.0.7 / Code44 另调整普通开关及输入项外层纵向留白，选择/信息/联系人/收藏行间距与菜单内距不变，详见 [3.0.7 说明](YOO_307_RELEASE.md)。
- 静态样式/接线回归见 `scripts/verify_yoo_ui_source.py`；它不等同于 Android 实机渲染、菜单手势或微信发送验收。

## 完整保留功能矩阵

| 能力 | 聊天专版行为 |
| --- | --- |
| 多任务、备注 | 多条独立任务，备注及任务摘要保留 |
| 联系人 | 统一多选器，模块通道可选好友、群聊、公众号及标签；原生通道只选好友 |
| 模块发送内容 | 按序发送文本、图片、视频、文件、表情、语音、XML、收藏 |
| 多条内容 | 新增、修改、删除内容，保留顺序及重复项 |
| 文本变量 | 模块通道继续支持 `%friendName%`；原生通道沿用原验证限制 |
| 文件与媒体 | 系统文档选择器及原私有目录复制逻辑，不要求手填绝对路径 |
| 收藏 | 使用原收藏选择器，保留收藏 ID 与原 API 发送路径 |
| 聊天记录转发 | 保留原 `SelectedMessageSnapshot` 编解码与发送器；不允许将记录快照与普通内容混发 |
| 发送通道 | 模块通道、微信原生群发助手；各自类型限制和真实完成回调保留 |
| 原生通道类型 | 文字、图片、视频、语音、表情、视频号；外部视频等限制沿用原通道验证 |
| 多个计划时刻 | 每条任务保存多个计划，去重并按时间排序，只调度最近一个时刻 |
| 日期、时间 | 日期 → 时分 → 秒数流程，计划精确到秒 |
| 单次/每日/每周 | 原重复算法保留；每周勾选一个或多个星期，首次及后续排期遵守所选星期 |
| 发送节奏 | 聊天间隔、多条内容间隔；与全局群发间隔取较大值 |
| 错过补发 | 1 分钟执行宽限、单次 10 分钟补发窗口、每日/每周按原策略补发或顺延 |
| 重启恢复 | 使用已有本地配置恢复；公共 API 预热后才开始恢复，避免冷启动缺绑定时提前消费旧任务 |
| 运行结果 | running/pending 状态、最近执行时间、成功/失败数量保留 |
| 立即执行 | 只有用户点选才入队；执行一次，不移除或推进原计划时刻 |
| 删除任务 | 删除配置并重载调度，取消原最近计划 |
| 进程/锁屏 | 复用 `WeChatTaskApi.runOnMainAtExact` 精确唤醒与 Handler 兜底；执行时局部 WakeLock，完成释放 |

进程被终止或用户强停期间无法执行微信内部发送链，恢复后按任务本身的超时补发规则处理。实际 Android 精确闹钟策略由公共任务 API 运行时判断和降级，不能把 manifest 声明当作权限授予。

## 历史版本的聊天限定三层契约（非当前全部范围）

### 模型与导入

- `targetTypeIsValid` 只接受 `TARGET_CHAT=0`。
- 旧版缺省 `targetType`、`sendChannel` 的合法聊天格式保留兼容，仍可迁移单 `planTime`。
- **显式** `TARGET_MOMENTS=1`、未知/空/损坏目标类型整项跳过，不默认改写为聊天。
- 未知内容类型、未知发送通道和未知重复方式整项跳过；未知的内容项不会降级成文本，损坏的内容列表不会通过 legacy fallback 发出其余内容。
- `saveTask`、`normalizeForSave` 拒绝非聊天或未知类型 DTO；批量编码排除这些 DTO。
- DTO 中保留旧 `momentsType` 与历史常量，仅用于兼容源码/旧结构，编码不会写出朋友圈字段；无发布 API 可达路径。

### 设置页

- 任务目标固定显示“聊天”，移除朋友圈选项、朋友圈类型、图文/视文编辑器及对应媒体选择回调。
- 所有聊天内容、目标选择、双通道选择、多计划、重复、间隔、立即执行和删除编辑器保留。
- 保存前调用 `isSupportedChatTask`，异常旧 DTO 不会经 UI 自动转换成聊天任务。
- 无效旧内容不会在编辑器中被重新标为文本；旧 SNS/未知任务也不会因打开编辑器而意外成为聊天内容。

### 调度与执行

- `ScheduledTaskSchedulePolicy` 是实际运行时调用的纯排期 gate，不是测试里复制一份逻辑。
- 执行前同时复核聊天契约、任务状态、回调携带的原计划时刻与当前最近时刻；过期回调被忽略，时钟回拨会重新排期。
- 保存/导入过滤之外，`reload`、`schedule`、`executeNow`、`sendTask` 都有防御检查。
- 最终发送前保留总开关与 runtime started 检查；SNS 发布分支 `sendMomentsTask` 和所有 `snsApi` 调用已移除。
- 单次正常完成只删除本次计划；循环只推进本次计划；立即执行保留所有原计划。

## 发送基础设施与主侧接线

公共 API 与设置 UI 已在前版源码中存在，主侧需要恢复：

1. Feature 注册：`ScheduledTaskFeature()`，feature ID `scheduled_task`。
2. UIRegistry 白名单加入 `scheduled_task`，首页列出其 provider；原 `showFeature` dispatcher 已有定时任务页面分支。
3. `ScheduledTaskSendSupport.attach(context, logger)` 必须在 runtime 创建前完成；该内部支撑复用原双 sender 与聊天记录完成 Hook，避免单注册定时任务时 coordinator state 为空。
4. `ScheduledTaskSendSupport.install()` 通过统一 `DexInstallScheduler` 的 `WARMUP` 阶段执行，收到 `DexReady` 再补装，返回真实 Boolean；runtime 在该任务内调用 `start()`，保留公共 API 预热顺序。
5. Feature 销毁先 detach coordinator/shutdown runtime，再 `ScheduledTaskSendSupport.detach()`。
6. 原生群发和重发完成 Hook 的 8.0.78 定位由主侧补静态证据和整合；本次没有猜测或新增微信混淆 Hook。

快捷终止的运行时在此子任务中保持原样；快捷终止设置项、微信加号菜单及原生入口由主侧接回，与定时任务支撑分开。

## 隔离回归

新增：

- `app/src/test/java/h/Hchat/hooks/items/scheduledtask/WxEnhScheduledTaskContractTest.kt`。
- `scripts/run_wxenh_scheduled_tests.py`。
- 直接编译生产 `ScheduledTaskSettings.kt` 与生产 `ScheduledTaskSchedulePolicy.kt`，真实 org.json/JUnit/Kotlin；Android Context/Storage 是边界桩，测试访问宿主存储即失败。
- 26 个 `@Test` 覆盖全部聊天内容类型、顺序/重复值、双通道、联系人/计划列表、旧聊天格式、SNS/未知导入拒绝、保存拒绝、媒体/收藏/聊天快照 payload 保留、运行结果序列化、每日/每周、旧回调、最近计划、时钟回拨、宽限与补发边界。
- Suite 以反射统计实际 `@Test` 数，任何失败、忽略、Assume 跳过或执行数不符均失败。
- 主侧实跑结果：`Static scope PASS`、`OK (26 tests)`、`Scheduled-task contracts fully executed: 26 tests; skipped=0`。主工程 Kotlin/Java 整合编译亦由主侧执行并返回 `BUILD SUCCESSFUL`。
- 另有源码静态范围检查：发布 API 清除，联系人/收藏/日期秒/内容编辑器/双发送通道/快照/立即执行/删除仍存在。

命令（只读本地 jar，脚本不联网）：

```sh
python3 scripts/run_wxenh_scheduled_tests.py \
  --junit-jar '[junit-4.13.2.jar]' \
  --hamcrest-jar '[hamcrest-core-1.3.jar]' \
  --json-jar '[json-20240303.jar]'
```

参数也支持 `JUNIT_JAR`、`HAMCREST_JAR`、`JSON_JAR`，默认优先工作区 `toolchain/`，其次 Gradle cache。该 **26 项结果属于历史聊天专用模型**，不证明当前扩展的朋友圈分支或实际 AlarmManager 唤醒、ART Hook、微信登录态下媒体发布、数据库持久化或设置页渲染。

## 当前源码扩展：朋友圈定时发布

- 当前工作区在保留上述聊天路径的基础上恢复了 `TARGET_MOMENTS=1` 目标。聊天与朋友圈使用独立内容归一化/校验；未知 target 和未知 payload 仍失败关闭，不转换成普通文字。
- 朋友圈编辑器支持纯文字、文字+图片、文字+视频、纯图片、纯视频；图片上限 9，视频 1 个。媒体经系统文件选择器，选择器在导入前限制数量。到计划时调用既有 `WeChatSnsApi` 纯文字、图片列表或视频高层 API；每次发布作为一个目标计数。
- 单次/每天/每周、多计划、超时补发、进程恢复、立即执行和完成后推进计划复用同一排期模型。聊天联系人选择、两种发送通道、聊天间隔以及历史 JSON 缺省目标仍保持原行为。
- DTO 与现有上传 API 没有可见范围设置参数，故不添加猜测性的公开/私密开关；任务采用当前 API 默认行为，具体范围和服务端结果须设备验收。详情见 [当前功能与静态证据](YOO_ADDED_FEATURES.md)。
- 新增 27 项纯 JVM 回归覆盖旧聊天契约、目标 discriminator 兼容、Moments 类型/媒体 payload、验证、重复计划和排期 gate；运行结果：`OK (27 tests)`、`skipped=0`。同一脚本静态检查确认聊天编辑器/双通道/计划流程继续保留，朋友圈编辑器和发布支路已接入。这不是 Gradle 整合编译、微信发送、自动发布、AlarmManager 或 ART Hook 验收。
