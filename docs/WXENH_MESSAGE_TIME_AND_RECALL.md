# 消息时间合并与防撤回原气泡标记（未发版工作区）

## 范围

本记录描述当前未发版源码状态，不代表正式版本号、APK 发布或微信设备验收。时间页合并与防撤回样式是两项独立改动：前者调整设置入口和运行时归属；后者保留旧插入提示并增加可选行标记。

## 会话时间样式并入消息显示时间

- “会话时间样式”不再作为独立首页功能入口或单独设置页，四模式设置放入“消息显示时间”页面的分区卡片中。
- 模式仍为原样、每条、自定义和隐藏；原运行时仍在真实聊天绑定生命周期中应用，并随消息显示时间功能装配、销毁。
- 保留偏好文件 `Yoo_chat_time_style_config` 和旧键 `chat_time_enable`、`chat_time_mode`、`chat_time_format`。新增一次性合并迁移键 `chat_time_merged_global_migrated`，只把旧全局功能关闭状态迁入原启用偏好，不覆盖已有模式或格式。
- 会话时间开关、模式和格式在合并后的消息显示时间页作为草稿编辑，点击“保存设置”统一持久化；返回或关闭页面不保存未提交的草稿。这是沿用该页既有保存事务的交互变化。
- 旧全局 `chat_time_style_enabled=false` 迁移为会话时间偏好关闭，并优先于旧偏好中的开值；旧全局开值不改写既存本地开关。合并后 `yoo_message_time_enabled` 是整个合并功能（含会话时间运行时）的总门控；如果用户旧配置关闭了消息显示时间而单独开启会话时间，需重新开启合并后的消息显示时间功能。此门控变化是入口合并后的产品语义，不声称保留两套旧全局总开关的独立性。
- 合并后目录可见功能 ID 为 17 项；旧 `chat_time_style` ID 仅用于读取迁移兼容，不再注册为独立入口。

## 防撤回提示样式

- 新增样式键 `anti_recall_notice_style`，值为 `inserted` 或 `row_badge`；缺失或未知值归一化到 `inserted`。默认仍为旧的独立插入提示。
- 旧 `anti_recall_show_notice`、`anti_recall_notice_text` 和 `anti_recall_notice_time_format` 键不变。切换到原气泡标记时隐藏旧模板输入区，但保留并继续保存旧模板与时间格式；切回插入模式可继续使用。
- 选中原气泡模式、总防撤回开启且“显示撤回提示”开启时，撤回入口只持久化其正的原消息服务器 ID，键按 `<talker>:<msgSvrId>` 编码。payload 中用于解析源消息的其它候选 ID 不全部写入，避免多个候选都被当作原消息而误标其他行。
- 已保存标记最多保留 4096 个键，跨进程重启继续有效；达到上限时新登记的键会保留，但偏好集合本身不保证迭代顺序，因此旧键淘汰不承诺跨进程严格按时间先后。切到旧插入模式会清除当前可见行的徽标，但不删除已存标记；再次切回原气泡模式时，过去记录的标记会重新显示。导入/变更标记集合时会失效进程内缓存。
- 行绑定先撤销旧 alpha/overlay，再按当前消息重新核验 talker 与服务器 ID；回收和排除路径会清理徽标，功能销毁会清理所有绑定。标记使用 overlay 文本“已撤回”，原内容视图 alpha 设为 0.4；自己发送的消息尝试将徽标放在气泡左侧，收到的消息放在右侧。第一次预绘制尺寸为零时保留监听，直到视图具备正尺寸后定位。

## 验证

- `python -B scripts/run_wx308_ui_contract_tests.py --include-product`：设置页、默认值、旧键保存、原样式回退、记录 ID 过滤、行回收清理及产品集成源码合同。
- `python -B scripts/run_wx308_message_time_tests.py --project-abi`：消息详情与合并会话时间回归，并编译消息 Hooker、撤回功能和合并运行时源码，链接现有 Android、DexKit 与项目边界 ABI。
- `python -B scripts/run_wx308_chat_time_tests.py`：覆盖旧全局启停迁移、已有偏好优先级、模式/格式保留与一次性迁移标记，以及会话时间运行时回归。
- `python -B scripts/verify_wxenh_source.py`、`python -B scripts/verify_wxenh_pruned_source.py --self-test`、`python -B scripts/run_yoo_no_agreement_tests.py`：产品/精简范围和配置兼容合同。

这些离线检查不运行微信、不渲染实际 Compose 页面，也不证明真实 RecyclerView 行层级、徽标位置、零尺寸重试或不同微信版本表现。当前没有进行设备视觉/交互验收。正式发布前仍须核定版本名与 Code、确定当前大量未提交改动的纳入范围，并按仓库发布流程生成与回读核验资产。
