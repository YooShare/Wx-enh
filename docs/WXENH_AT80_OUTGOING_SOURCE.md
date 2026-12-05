# 微信 8.0.80：自己发送 @成员的回调来源补齐

日期：2026-12-05。基线：`fix/shengtu-bot-compat` 的 Code40 源码提交 `7c4daa8c3b4a69fb3b3cb1200f7944a7facec2f1`。本项是后续源码修复，不在已交付 Code40 APK 中；未据此宣称新包真机通过。

## 已取得的证据与范围

用户手动启用独立、5分钟限时、无正文/身份标识日志的诊断后，在微信 8.0.80 / 3220、模块 3.0.6-test 观测到：

| 样本 | 回调名单 | 之后同条消息的只读 lvbuffer 名单 | 其它事实 |
| --- | --- | --- | --- |
| 本账号通过成员选择器 @另一成员 | bean/model 均为 0；来源是 XML | 0/250/1500/3000ms 四个最早执行阶段均为 1 | self 与账号 API 一致；RAW 名单的头像缓存非空且为 HTTP scheme |
| 另一成员真实 @本账号 | bean/model 均为 1 | 四次均为 1 | isAtMe=true，包含 self，头像缓存命中 |

用户随后确认：8.0.80 的 Bot @触发正常，他人发送 @成员可以取被 @人的头像生图；只有自己 @他人失败。因此不再修改 Bot 或入站路径。8.0.78 @、引用图及 82 条预设已由用户报告正常，保持其代码/配置现状。

经用户选择，再以只记录匿名标记和计数的单条检查确认：出站回调 `sourceMarkerPresent=false / sourceMarkerParsedEmpty=false / beanAtCount=0 / modelAtCount=0`。此处的 marker 是大小写无关 `contains("atuserlist")`，不是完整 XML 结构判定。

这些证据证明回调来源与稍后同条持久化来源存在差异；没有观测 pre-dedup ContentValues，不能断言具体哪次 update 被吞、列冲突的时点、或所有相同故障都由唯一原因引起。缓存有地址也不等于下载/图像服务验收成功。

## 最小实现

- 普通数据库 Hook、去重窗口、单线程 FIFO/128 等待位及目标插件捕获规则不变。不补发、重放或解除同消息去重，不增加 sleep、轮询、网络或新 Hook。
- 现有 Hook 将捕获的任务交给消息 worker。任务开始且仍有捕获时的插件实例存活后，最多准备一次来源增强消息，随后所有本次存活目标共用它；重载后的新实例不接收旧事件。同步 `dispatchOnHandleMsg()` 本身不强制调用线程，worker 保证只针对现有 Hook→executor 接线。
- `WeChatMessageStoreApi.enrichOutgoingMentionSource(snapshot)` 仅接受自己发出的群文本/App，要求正本地 msgId/创建时间、正文可见 `@` 或 `＠`、当前 `AtMentionType.NONE`。可见 @ 仅作查询闸门，绝不从显示昵称反推身份。
- 原来源含任何 `atuserlist` 文本就保守跳过；已有普通 @、全体/公告（包括只有 atall 标志、名单为空的全体语义）均不改。保留合法显式空声明，避免从旧 BLOB 复活被清除的名单。
- 使用会话对应的实际表，表名只能字母/数字/下划线并经公开 quoteTable 引用；无映射时仅回退主表 message，映射命中但无行不扫描/回退其它表。一次绑定 `WHERE msgId=? AND talker=? LIMIT 1` 的 SELECT 只取身份字段和 lvbuffer；不选择不存在的 msgSource SQL 列。首次表解析器自身可能还需要元数据查询，因此“一次”指来源行 SELECT，不保证底层总 SQL 数恒为一。
- 核对 msgId、talker、type、方向、创建时间及完整正文；服务端 ID 只在双方均为正时要求一致，允许原快照 0→稍后正值。来源只从已验证的 MsgInfo 前缀解析；缺失、畸形、非法 UTF-8 或空名单均保留原 bean。
- 比较原 self 与既有账号 API 的补读前/后返回值；缺失/不符则不增强。**账号 API 会缓存非空身份，此检查不是实时账号读取，也不能证明进程内切换账号安全**；本次没有增加账号缓存失效或 DB-session 代次机制。
- 有效时采用一个完整的持久化 source，不拼 XML、不合并名单，只新建 source 不同的 WeChatMessage/ScriptMessageBean；其余 ID、方向、正文、状态、时间、图片/引用、reserved、翻译、flag、self 全部保持原快照。字段/getter/@模型内部一致，原对象不变。

## 离线验证与边界

`python3 scripts/run_message_snapshot_compat_tests.py --native-library <已有Code40 Linux JNI库>`：使用实际生产 capture Runnable、prepare、Store/Reader、模型、ScriptMessageBean 及真实 JNI；数据库/加载映射/锁/日志是明确的合成边界。先在未修复生产代码上复现同条 RAW 有名单、实际回调为空的失败；修复后通过 41 个用例、324 项检查。

覆盖 capture 时不查库、capture 后改变存储再运行真实 Runnable、单行 SQL 谓词/参数/LIMIT（含同 msgId 不同 talker 干扰行）、只回调一次、多个捕获目标共用一次准备/同一个 bean、卸载与重载实例隔离；账号缺失/不一致/API值变化、身份字段冲突、无行/查询失败/非法表、主/分表无行不串读、非 BLOB/坏 UTF-8/空名单、有序多成员/全体候选、普通/全体/公告/显式空源保护、入站不变和除 source 外字段不变。

既有来源历史回归仍通过：74 个严格历史用例、167698 项检查；回调识别/错误报告为 16 个 JNI 场景、56 个清单场景、60 个生产过滤/捕获检查。生图/引用图选定路由11项、Bot触发5项共160检查仍通过；Hook/延迟/消息FIFO生命周期回归及源码范围检查也通过。生命周期的旧Xposed替身包名在临时目录对齐当前compat命名空间后运行，未修改生产文件或测试断言；原版替身直接编译曾因包名不匹配失败。以上不把历史 Code40 构建结果当成本修复构建结果。

合成通过不等于 Android ART、真实 SQLite 事务时序、头像下载、线上多图接口或新 APK 验收。该修复不保证无可见 @、显式空标记、账号切换、补读时仍未落库等保守跳过情况；不改变历史/事件原有 source 优先语义。没有修改任何用户业务脚本、预设或密钥配置，也不覆盖 main/tag/Release，不触发 Actions。
