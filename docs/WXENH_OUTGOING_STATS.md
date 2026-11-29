# Wx-enh：真实发送统计增量汇总

## 目标与接线

[OutgoingMessageStatsRepository](<../app/src/main/java/dev/yoo/hooks/items/inputhint/OutgoingMessageStatsRepository.kt>) 原先在每次消息新增、更新或删除之后，遍历当日缓存并通过 `fold(InputHintStats())` 为每条消息创建新的公开统计对象。本轮仅将内部汇总算法改为按消息键维护贡献索引，保持公开 `InputHintStats` 与仓库 API 原样。

纯 Kotlin [OutgoingMessageStatsAccumulator](<../app/src/main/java/dev/yoo/stats/OutgoingMessageStatsAccumulator.kt>) 位于 `dev.yoo.stats`（1.4.1统一内部命名，算法不变）：

- 每个 key 仅保留文字条数、Unicode 字数、表情、转账、红包、文件的紧凑贡献；正文和 `WeChatMessage` 对象在接线阶段转换后释放。
- 新增贡献使总条数加一；更新先扣旧贡献再加新贡献；贡献完全相同的重复更新保持幂等。
- 删除仅扣除该 key 最后一次保存的贡献；不存在的 key 保持原值。
- 七个总数均使用 `Long`。文字仍按 `bodyContent().codePointCount(...)` 计数；类型与内容分类继续调用生产 `WeChatMessage` 的各个判断接口，各类别保持独立可重叠。
- 单条变更的索引/加减与快照构造为平均 O(1)，另加该条消息自身分类和正文计数的成本；其成本随这条消息的长度增长，而非随当日消息条数增长。
- 全量替换仍为 O(N)，同 key 保留最后一条记录；全量重建和全部增量操作继续只在同一个串行 executor 内执行，线程名自1.4.1统一为 `Yoo-Stats`（仅标识变更）。没有新增 worker、锁模型、调度策略或 UI 开关。
- 增量路径仅在贡献变化时构造公开统计对象；全量刷新构造一次快照。原 `publish` 的自然日/相等性去重与主 Handler 通知继续生效。

## 保持的查询与刷新语义

1. 首次、手动及回退刷新均通过原 `Calendar` 本地时区边界读取当日 `[00:00, 次日00:00)` **完整范围**，继续调用原 `getOutgoingMessagesOrNull(start, end)`；完整消息表/分表由原 store 处理。没有条数上限、采样、截断或只读最近记录。
2. 本地正 ID 仍使用 `id:<msgId>`；无正 ID 的整日结果仍使用原服务器 ID、时间、会话、类型、原文 hash 组合键。既有键冲突/去重行为保持一致。
3. 明确 `isSend=0` 的 insert 仍直接忽略；已解析 ID 的更新继续回读原消息，按出站方向及当前自然日决定替换或删除贡献，秒/毫秒时间戳归一化保持原规则。
4. 未知 ID 的变更、未知 ID 删除，以及正 ID 回读缺失仍触发原完整刷新；已知但缓存缺失的删除保持幂等。
5. `refreshRunning/refreshPending`、刷新中的晚到事件顺序和串行队列保持原实现。刷新途中收到的已知 ID 事件在全量结果写入后读取最新行；刷新途中再次请求刷新仍补跑完整查询。
6. store 未就绪、查询返回 `null` 或抛错时保留上次有效快照与贡献索引；成功返回空列表仍清空当天统计。`current()` 遇到过期自然日仍先返回零快照并触发完整刷新；新日重建后接受后续增量。

## 专项离线回归

[专项 runner](<../scripts/run_wxenh_outgoing_stats_tests.py>) 编译实际生产 accumulator、仓库、Settings、`DatabaseChange`、`WeChatMessage` 与类型归一化代码，沿用 [已有 gestures/hints runner](<../scripts/run_wxenh_gestures_hints_tests.py>) 的离线 Kotlin/JUnit 依赖方式。该 runner 与原 runner 相互独立。

```sh
python3 scripts/run_wxenh_outgoing_stats_tests.py \
  --junit-jar /root/workspace/toolchain/junit-4.13.2.jar \
  --hamcrest-jar /root/workspace/toolchain/hamcrest-core-1.3.jar
```

测试共 24 项：

- [12 项纯 accumulator 测试](<../app/src/test/java/dev/yoo/stats/OutgoingMessageStatsAccumulatorTest.kt>)：插入、重复更新、变正文、变类型、内容驱动的多类别变化、更新后删除、不存在/重复删除、全量/空替换、全量重复 key、Unicode code point、日切换重建，以及 4,000 步固定种子的混合变更对独立全量参考汇总逐步核对。
- [12 项真实仓库契约](<../scripts/tests/outgoing_stats/OutgoingMessageStatsRepositoryContractTest.kt>)：12,345 条完整日查询与范围、重复状态更新/发布去重、真实消息类型和群正文 Unicode、删除、出站与日期资格/秒级时间、未知 ID 与回读缺失、非消息表/明确入站忽略、无 ID 回退键、失败查询保留、刷新晚到事件、pending 重载、过期自然日重建。
- 真实仓库契约仅替换 [数据库与公共 API 边界](<../scripts/tests/outgoing_stats/WeChatApis.kt>)、[数据库 listener 边界](<../scripts/tests/outgoing_stats/WeChatDatabaseListenerApi.kt>) 及 runner 内最小 Android Handler/ContentValues/偏好链接对象；没有复制生产计数逻辑。
- 使用既有真实串行 executor 的 FIFO 屏障等待，设置有界 Future 超时；UI 通知由受控 Handler 队列交付。没有 sleep、忙轮询或依赖 GC。
- JUnit suite 反射计算 `@Test` 数并核对实际执行数；失败、忽略或 assumption 跳过均失败退出。

主侧已在计算器归位后执行专项runner：24项全部通过，跳过0；包含4000步独立参考差分和12345条完整日范围测试。离线fixture覆盖计数和队列契约，设备端微信数据库、ART Hook、输入框渲染与实测资源数据另行验证。
