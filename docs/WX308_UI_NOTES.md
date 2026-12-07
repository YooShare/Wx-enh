# Wx-enh 四项设置 UI 审查记录

本记录对应固定上游 `b9863a7be030823f1d53ec0f1db69b07c4d74fec`。只在现有 `ui/miuix/**` 恢复四项必要接线；产品登记、主页总开关映射和运行时由各自负责的代理处理。保留现有 Code45/46 源码、`dev.yoo` 包名和 3.0.7 的页面组件、字号、密度及独立右侧开关/左侧详情操作。

## 实际入口与修复

当前入口为 [设置根页面](../app/src/main/java/dev/yoo/ui/miuix/MiuixSettingsPage.kt) 的 `MainSettingsPage` → [YooSettingsHome](../app/src/main/java/dev/yoo/ui/SettingsHome.kt) → [HomeFeatureIndex](../app/src/main/java/dev/yoo/ui/HomeFeatureIndex.kt) → [FeatureControlRow](../app/src/main/java/dev/yoo/ui/FeatureControlRow.kt) 的详情回调 → `DetailPage.Feature` → `FeatureSettingsPage`。首页搜索复用同一个 `HomeFeatureIndex.sections`，并从 `featureSubSearchTerms` 获取已有子项关键词。

审查前，四项关键词和页面实现均已存在，但 `FeatureSettingsPage` 统一委托 [FeatureScreen](../app/src/main/java/dev/yoo/ui/FeatureScreens.kt)，四项会落入 `UnsupportedFeaturePage`。现在只在 `FeatureSettingsPage` 中为四个已有 ID 添加分发，其余仍沿原分支。用现有 `LocalSettingsNavigateBack` 给四项页面提供顶部返回；没有移植上游新导航。

| 功能 | 保留的 ID | 保留的设置文件/总开关 | 详情与保存 |
| --- | --- | --- | --- |
| 指定骰子猜拳 | `game_emoji_result` | `Yoo_game_emoji_config`；`game_emoji_fixed_result` 或 `game_emoji_pick_before_send` | 两模式互斥；选中即保存；固定模式下才显示结果选择 |
| 消息显示时间 | `yoo_message_time` | `Yoo_extra_config`；`message_details_enable` | 总开关即时保存；其余字段保留原“保存设置”草稿机制 |
| 会话时间样式 | `chat_time_style` | `Yoo_chat_time_style_config`；`chat_time_enable` | 开关、模式和格式即时保存；开启且 custom/every 才显示格式输入 |
| 解除状态词长度限制 | `status_text_limit` | `Yoo_status_text_limit_config`；`status_text_limit_enable` | 单一即时开关；主页按产品策略直接开关，保留可分发的既有详情实现 |

四项登记由主代理在产品层接入。游戏主页读取两个模式的逻辑或；关闭时原子关闭两个模式并保留结果，开启且两模式均关时启用固定结果。不增加另一套配置或总开关键。消息时间保持 [MessageDetailsSettingsProvider](../app/src/main/java/dev/yoo/hooks/items/yooextra/MessageDetailsSettingsProvider.kt) 的 ID，由独立 message-only 功能负责运行；没有因此登记群历史、红包详情、网页风险跳转等聚合功能。

## 上游选项完整性

[游戏页面](../app/src/main/java/dev/yoo/ui/miuix/MiuixSettingsPageSections.kt) 已保留“使用固定结果”“发送时选择”、骰子 1–6 点和猜拳剪刀/石头/布全部配置，整数键和数值不变。两个小枚举改为现有 `PopupChoiceRow`，使用现有 15sp/12sp 字号选项。发送前运行时结果选择继续复用 [VoiceForwardMiuixDialog](../app/src/main/java/dev/yoo/ui/miuix/VoiceForwardMiuixDialog.kt)；本次没有修改公共弹窗。

[会话时间页面](../app/src/main/java/dev/yoo/ui/miuix/MiuixSettingsPageSections.kt) 已保留 `original`、`custom`、`every`、`hidden` 四模式及任意时间格式。模式选择仍用现有 `PopupChoiceRow`，不新增字体选项。

[消息时间页面](../app/src/main/java/dev/yoo/ui/miuix/MiuixSettingsPage.kt) 与 [YooExtraSettings](../app/src/main/java/dev/yoo/hooks/items/yooextra/YooExtraSettings.kt) 一致，完整读写以下 13 个上游配置键：

- `KEY_MESSAGE_DETAILS` 总开关。
- `KEY_MESSAGE_DETAILS_LIGHT_BG`、`LIGHT_TEXT`、`DARK_BG`、`DARK_TEXT` 四个浅/深色颜色。
- `KEY_MESSAGE_DETAILS_FORMAT` 文本模板与 `KEY_MESSAGE_DETAILS_TIME_FORMAT` 时间格式。
- `KEY_MESSAGE_DETAILS_MARGIN_LEFT`、`MARGIN_TOP`、`MARGIN_RIGHT`、`MARGIN_BOTTOM` 四边间距。
- `KEY_MESSAGE_DETAILS_TEXT_SIZE` 字号与 `KEY_MESSAGE_DETAILS_FORMAT_CONTENT` 内容格式化。

消息时间保留五个格式预设、任意自定义格式、15 个模板变量（`time`、`relativeTime`、`type`、`appType`、`baseType`、`direction`、`talker`、`createTime`、`rawAtUserList`、`typeDec`、`typeHex`、`msgId`、`msgSvrId`、`atUserList`、`mentionedUsers`）及恢复默认操作。保存时保持四边间距 -6–12dp、字号 8–16sp、颜色清理和空格式回退规则。关闭后隐藏颜色、模板、格式、字号、间距及内容格式化；总开关只即时写启用键，不提前提交样式草稿。恢复默认会立即关闭总开关，默认样式仍需保存，提示文字已说明。

状态词页保留原单一开关，没有添加无关选项。现有配置备份清单补入遗漏的 `GameEmojiSettings.PREFS_NAME`；其他三项设置文件原已在清单内。

## 离线源合同检查

运行 [检查脚本](../scripts/run_wx308_ui_contract_tests.py)，其 [源合同测试](../scripts/tests/wx308_ui/test_source_contracts.py) 读取真实生产源码，覆盖可达详情分发、顶部返回回调、首页/搜索共用回调、全部键读写/重置、启用条件内输入、完整模板/预设/枚举、数值范围、独立开关保存、备份清单、当前组件/字号与无聚合功能写入。`--reference` 额外核对本地参考仓库 HEAD、全部配置键/默认值/范围及上游选项；`--include-product` 额外核对主代理的目录、首页、开关和详情策略。

```powershell
python scripts/run_wx308_ui_contract_tests.py --reference E:\deepseek\Wx-enh\.dev-tools\cross-version-reference
python scripts/run_wx308_ui_contract_tests.py --include-product --reference E:\deepseek\Wx-enh\.dev-tools\cross-version-reference
```

交付检查：主代理产品登记后，带 `--include-product --reference` 的源合同 **17/17 通过**；既有 [UI 源检查](../scripts/verify_yoo_ui_source.py) **75/75 通过**；所改范围 `git diff --check` 通过。人工回读确认 [FeatureAssembly](../app/src/main/java/dev/yoo/product/FeatureAssembly.kt) 分别注册四组件，消息时间使用独立 `MessageDetailsFeature`；[主页开关](../app/src/main/java/dev/yoo/ui/FeatureControlRow.kt) 确实复用当前 `ChatTimeStyleSettings.KEY_ENABLE` / `DEFAULT_ENABLE`、消息启用键、状态启用键及游戏双模式原子写入。Windows 上既有脚本使用系统默认 GBK 解码会失败，使用 `python -X utf8 scripts/verify_yoo_ui_source.py` 后通过，没有为此改动既有脚本。

这属于源代码合同证据，不代表 Android 编译、Compose 渲染、点击/输入/IME、微信设备运行或真实消息效果验证。本次未运行 Gradle、构建、签名、网络、Own、发版或 APK 逆向；没有改产品目录、runtime/settings、缓存、入口和版本。
