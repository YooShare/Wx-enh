# 消息时间合并与防撤回原气泡标记（未发版工作区）

## 范围

本记录描述当前未发版源码状态，不代表正式版本号、APK 发布或微信设备验收。时间页合并与防撤回样式是两项独立改动：前者调整设置入口和运行时归属；后者保留旧插入提示并增加可选行标记。

## 会话时间样式并入消息显示时间

- “会话时间样式”不再作为独立首页功能入口或单独设置页，四模式设置放入“消息显示时间”页面的分区卡片中。
- 模式仍为原样、每条、自定义和隐藏；原运行时仍在真实聊天绑定生命周期中应用，并随消息显示时间功能装配、销毁。
- 保留偏好文件 `Yoo_chat_time_style_config` 和旧键 `chat_time_enable`、`chat_time_mode`、`chat_time_format`。新增一次性合并迁移键 `chat_time_merged_global_migrated`，只把旧全局功能关闭状态迁入原启用偏好，不覆盖已有模式或格式。
- 会话时间开关、模式和格式仍在修改时立即写入原偏好文件，与合并前独立设置页一致；返回页面不会丢弃这些更改。消息时间自身的颜色、模板和布局仍沿用页面原有草稿加“保存设置”事务。
- 旧全局 `chat_time_style_enabled=false` 迁移为会话时间偏好关闭，并优先于旧偏好中的开值；旧全局开值不改写既存本地开关。合并后 `yoo_message_time_enabled` 是整个合并功能（含会话时间运行时）的总门控；如果用户旧配置关闭了消息显示时间而单独开启会话时间，需重新开启合并后的消息显示时间功能。此门控变化是入口合并后的产品语义，不声称保留两套旧全局总开关的独立性。
- 合并后目录可见功能 ID 为 17 项；旧 `chat_time_style` ID 仅用于读取迁移兼容，不再注册为独立入口。

## 防撤回提示样式

- 新增样式键 `anti_recall_notice_style`，值为 `inserted` 或 `row_badge`；缺失或未知值归一化到 `inserted`。默认仍为旧的独立插入提示。
- 旧 `anti_recall_show_notice`、`anti_recall_notice_text` 和 `anti_recall_notice_time_format` 键不变。切换到原气泡标记时隐藏旧模板输入区，但保留并继续保存旧模板与时间格式；切回插入模式可继续使用。
- 选中原气泡模式、总防撤回开启且“显示撤回提示”开启时，只持久化 resolver 已确认的、未撤回且会话匹配的源消息服务器 ID；resolver 没有提供该源对象时不登记徽标。payload 中其它候选 ID 不会被全部写入，避免多个候选误标其他行。键按 `<talker>:<msgSvrId>` 编码。
- 已保存标记最多保留 4096 个键，跨进程重启继续有效；达到上限时新登记的键会保留，但偏好集合本身不保证迭代顺序，因此旧键淘汰不承诺跨进程严格按时间先后。切到旧插入模式会清除当前可见行的徽标，但不删除已存标记；再次切回原气泡模式时，过去记录的标记会重新显示。导入/变更标记集合时会失效进程内缓存。
- 标记行绑定由防撤回功能自身的 controller 管理，不依赖消息显示时间功能是否开启、模板 token、`timeTV`、消息时间类型可见性或消息详情行表。full/payload 绑定结束后从当前 adapter position 读取原生消息；每次绑定先移除旧 overlay 并恢复旧 target alpha，回收前清理 weak row 状态。行标识从原生 `getTalker`/`field_talker` 和 `getMsgSvrId`/`field_msgSvrId` 读取，不从按模板裁剪的 `MessageDetails` 取值。
- target 优先取 holder 的微信 `getMainContainerView()`，并限制必须属于当前行；仅在该方法不可用时尝试 `clickArea`。overlay 文本为“已撤回”，原 alpha 乘以 0.5。按 WXRecall102 `BadgePosition.place` 的 no-overlap 规则，自己发送的消息放气泡下方，来信优先放右侧；空间不足也放下方。行/气泡布局监听在尺寸就绪后重新定位，并在下方超出行时暂时补足底部 padding。

## 验证

- `python -B scripts/run_wx308_ui_contract_tests.py --include-product`：设置页、默认值、旧键保存、原样式回退、源消息 ID 过滤、按防撤回生命周期的行绑定和回收清理合同。
- `python -B scripts/run_wx308_message_time_tests.py --project-abi`：消息详情与合并会话时间回归，并编译消息 Hooker、撤回功能和合并运行时源码，链接现有 Android、DexKit 与项目边界 ABI。
- `python -B scripts/run_wx308_chat_time_tests.py`：覆盖旧全局启停迁移、已有偏好优先级、模式/格式保留与一次性迁移标记，以及会话时间运行时回归。
- 消息时间回归 runner 编译并执行 `RecalledBadgePlacementRegression.kt` 的入/出方向、侧/下方、窄行裁切与无效尺寸用例；`--project-abi` 额外编译独立的防撤回 controller、`MessageDetailsHooker` 及 Android/DexKit 相关源。

这些离线检查不运行微信、不渲染实际 Compose 页面，也不证明真实 RecyclerView 行层级、微信主气泡边界、撤回入口 ID 与当前 adapter 项的一致性、alpha/位置视觉或不同微信版本表现。当前没有进行设备视觉/交互验收。发布范围、候选版本和附件流程见[4.0.9候选说明](YOO_409_RELEASE.md)。
