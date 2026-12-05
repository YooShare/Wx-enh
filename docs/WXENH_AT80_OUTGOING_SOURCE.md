# 微信 8.0.80：自己发送 @成员的回调来源补齐

日期：2026-12-05。基线：`fix/shengtu-bot-compat` 的 Code40 源码提交 `7c4daa8c3b4a69fb3b3cb1200f7944a7facec2f1`。本项为Code40后的修复：Code41仍失败，Code42已本地构建交付并由用户确认目标场景成功，详见下述验收记录。

## Code42 用户真机验收（2026-12-05）

在询问“手动安装Code42并彻底重启微信后，自己通过成员选择器发送 `/gpt 描述 @成员`，能否使用被@成员头像作图”时，用户明确选择：**已成功使用成员头像**。据此记录微信8.0.80中本次故障目标已通过用户真机验收；这不是助手自动操作设备或独立观察成图的结果。

- 对应构建源码：`7765a5bdc6967af9582897c85f744f94a60f0474`，`3.0.6-test / Code42`，原签名V2、R8及资源压缩；5个native库与Code41逐字节一致。
- APK SHA-256：`10f22f5b639bc98424a5a7f89859ec43fe3e3ed2a074f27ae1018a57395962d2`。
- 代码和已交付APK、精确构建源码ZIP、原验证报告/校验和均保持不变；此后提交仅补验收文档，不重建或覆盖包，也不改正式main、标签、Release或触发Actions。
- 范围仅为用户本次确认的8.0.80自己@成员取头像生图。正常入站/Bot、8.0.78、引用图及82条预设保持实现/配置现状；不据此声称Code42对双@、引用图+@、所有系统/版本或边界场景已新增真机验收，也不取消软等待、账号缓存等已知限制。

## 已取得的证据与范围

用户手动启用独立、5分钟限时、无正文/身份标识日志的诊断后，在微信 8.0.80 / 3220、模块 3.0.6-test 观测到：

| 样本 | 回调名单 | 之后同条消息的只读 lvbuffer 名单 | 其它事实 |
| --- | --- | --- | --- |
| 本账号通过成员选择器 @另一成员 | bean/model 均为 0；来源是 XML | 0/250/1500/3000ms 四个最早执行阶段均为 1 | self 与账号 API 一致；RAW 名单的头像缓存非空且为 HTTP scheme |
| 另一成员真实 @本账号 | bean/model 均为 1 | 四次均为 1 | isAtMe=true，包含 self，头像缓存命中 |

用户随后确认：8.0.80 的 Bot @触发正常，他人发送 @成员可以取被 @人的头像生图；只有自己 @他人失败。因此不再修改 Bot 或入站路径。8.0.78 @、引用图及 82 条预设已由用户报告正常，保持其代码/配置现状。

经用户选择，再以只记录匿名标记和计数的单条检查确认：出站回调 `sourceMarkerPresent=false / sourceMarkerParsedEmpty=false / beanAtCount=0 / modelAtCount=0`。此处的 marker 是大小写无关 `contains("atuserlist")`，不是完整 XML 结构判定。

这些证据证明回调来源与稍后同条持久化来源存在差异；没有观测 pre-dedup ContentValues，不能断言具体哪次 update 被吞、列冲突的时点、或所有相同故障都由唯一原因引起。缓存有地址也不等于下载/图像服务验收成功。

## Code41 真机后续核验

用户确认Code41覆盖安装且重启微信后，自己@头像生图仍失败；他人@头像、Bot、8.0.78及预设/引用图正常，不再请求重测正常版本。经用户明确同意，只读调用Code41既有私有prepare方法，对同一条明示出站测试采集两次摘要：

- `now`：全部候选门控符合，self一致；人工helper返回原bean/名单0；Map与raw均一行、8列齐全、身份mask127、BLOB类型正常/前缀有效，但名单为0，没有getType/getBlob或字段名转换错误。
- `later`（1500ms最早调度）：相同原bean人工helper返回新bean/名单1；Map与raw仍身份一致、BLOB正常，名单均为1。

本样本支持“首次回调时来源尚不含名单，稍后可读取并增强”的时序问题，不支持本样本由BLOB转换或列名大小写丢失引起。人工调用发生在原dispatch之后，且多次SELECT不是原子快照；未精确测量落库时刻，也未观测pre-dedup update，不能据此承诺所有消息在1500ms内就绪。

以下调度改动位于Code41之后，已包含在用户确认目标场景成功的Code42中；Code41的既有一次来源补读和严格身份/显式空保护保持不变。

## 最小实现

- 普通数据库 Hook、去重窗口、单线程 FIFO/128 等待位及目标插件捕获规则不变。不补发、重放或解除同消息去重，不增加 sleep、轮询、网络或新 Hook。
- 普通消息Hook先按既有规则捕获目标、记录去重key。对自己发出的群文本/App，只在正文有可见 @ 且当前回调来源无名单标记、无普通@/全体/公告语义时，捕获后为同一dispatch安排一次目标等待1500ms（主Handler积压、同步屏障、系统休眠及FIFO积压可使执行更晚；无墙钟上界或到期丢弃承诺）；到时只把原captured任务转交既有单线程worker，不额外调用或重放插件回调。目标插件实例在原捕获时固定，开始时仍存活的原实例共享本次至多一次来源准备；重载后的实例不接旧事件。现有dedup key/60秒msgId窗口不变；串行update会继续被去重，捕获检查和写key不是并发原子事务，本项不扩成全局严格并发dedup。同步 `dispatchOnHandleMsg()` 本身不强制线程，本软等待只用于实际 Hook→executor接线。等待队列128与原FIFO128独立，合计最多256个等待任务（不含运行中）；延迟队列满或Handler拒绝/抛错时回退原有立即入队。关闭最后消费者时取消等待任务并使出队旧代次失效；原captured插件实例身份复核仍生效。已运行的脚本/数据库同步调用不能被强制终止。
- `WeChatMessageStoreApi.enrichOutgoingMentionSource(snapshot)` 仅接受自己发出的群文本/App，要求正本地 msgId/创建时间、正文可见 `@` 或 `＠`、当前 `AtMentionType.NONE`。可见 @ 仅作查询闸门，绝不从显示昵称反推身份。
- 原来源含任何 `atuserlist` 文本就保守跳过；已有普通 @、全体/公告（包括只有 atall 标志、名单为空的全体语义）均不改。保留合法显式空声明，避免从旧 BLOB 复活被清除的名单。
- 使用会话对应的实际表，表名只能字母/数字/下划线并经公开 quoteTable 引用；无映射时仅回退主表 message，映射命中但无行不扫描/回退其它表。一次绑定 `WHERE msgId=? AND talker=? LIMIT 1` 的 SELECT 只取身份字段和 lvbuffer；不选择不存在的 msgSource SQL 列。首次表解析器自身可能还需要元数据查询，因此“一次”指来源行 SELECT，不保证底层总 SQL 数恒为一。
- 核对 msgId、talker、type、方向、创建时间及完整正文；服务端 ID 只在双方均为正时要求一致，允许原快照 0→稍后正值。来源只从已验证的 MsgInfo 前缀解析；缺失、畸形、非法 UTF-8 或空名单均保留原 bean。
- 比较原 self 与既有账号 API 的补读前/后返回值；缺失/不符则不增强。**账号 API 会缓存非空身份，此检查不是实时账号读取，也不能证明进程内切换账号安全**；本次没有增加账号缓存失效或 DB-session 代次机制。
- 有效时采用一个完整的持久化 source，不拼 XML、不合并名单，只新建 source 不同的 WeChatMessage/ScriptMessageBean；其余 ID、方向、正文、状态、时间、图片/引用、reserved、翻译、flag、self 全部保持原快照。字段/getter/@模型内部一致，原对象不变。

## 离线验证与边界

`python3 scripts/run_message_snapshot_compat_tests.py --native-library <已有Code40 Linux JNI库>`：使用实际生产 capture Runnable、prepare、Store/Reader、模型、ScriptMessageBean 及真实 JNI；数据库/加载映射/锁/日志是明确的合成边界。先在未修复生产代码上复现同条 RAW 有名单、实际回调为空的失败；修复后通过 41 个用例、324 项检查。

新增完整时序回归：`python3 scripts/run_outgoing_mention_settle_tests.py --native-library <已有Code40 Linux JNI库>`。它贯通当前生产 `ScriptMessageHook` 完整订阅入口、dedup、capture/prepare、Store、真实 `WeChatDatabaseApi.query/cursorValue`、fresh Cursor、Reader、模型、bean和Rust JNI；虚拟时钟确定性验证1499ms前不执行、1500ms点只从timer转交worker，producer侧零查询/零回调，落库由0变1后恰好一次更新source、双插件共用同一增强bean；并覆盖App/全角@与分表、入站/已有@/all/announcement/显式空、无名单昵称不伪造、1500ms后仍未落库不重试、late update不重放、clear和已出队task取消、强身份冲突。最终通过8组、18个finite cases、526 assertions（日志：`/root/workspace/Wx-enh-at80-settle-20261205/end-to-end-settle-final.log`；输入/fixture/native SHA稳定）。另外 `MessageRegression` 生命周期补充虚拟Handler饱和、post false/抛错回退、移除Handler队列后晚到Runnable和消费者卸载。所有数据库、计时调度、账号、发送/CDN均为合成边界。虚拟时钟及Android Handler替身不代表真实Looper墙钟上界、同步屏障、休眠/ANR行为。该离线验证完成后，Code42已按授权构建并由用户确认上述目标场景成功；离线夹具自身仍不能替代其它未测场景的真机验证。

覆盖 capture 时不查库、capture 后改变存储再运行真实 Runnable、单行 SQL 谓词/参数/LIMIT（含同 msgId 不同 talker 干扰行）、只回调一次、多个捕获目标共用一次准备/同一个 bean、卸载与重载实例隔离；账号缺失/不一致/API值变化、身份字段冲突、无行/查询失败/非法表、主/分表无行不串读、非 BLOB/坏 UTF-8/空名单、有序多成员/全体候选、普通/全体/公告/显式空源保护、入站不变和除 source 外字段不变。

既有来源历史回归仍通过：74 个严格历史用例、167698 项检查；回调识别/错误报告为 16 个 JNI 场景、56 个清单场景、60 个生产过滤/捕获检查。生图/引用图选定路由11项、Bot触发5项共160检查仍通过；Hook/延迟/消息FIFO生命周期回归及源码范围检查也通过。生命周期的旧Xposed替身包名在临时目录对齐当前compat命名空间后运行，未修改生产文件或测试断言；原版替身直接编译曾因包名不匹配失败。以上不把历史 Code40 构建结果当成本修复构建结果。

合成通过不等于 Android ART、真实 SQLite 事务时序、头像下载、线上多图接口或新 APK 验收。该修复不保证无可见 @、显式空标记、账号切换、补读时仍未落库等保守跳过情况；不改变历史/事件原有 source 优先语义。没有修改任何用户业务脚本、预设或密钥配置，也不覆盖 main/tag/Release，不触发 Actions。
