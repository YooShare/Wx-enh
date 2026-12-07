# WX312 原右下角操作横向化

## 最新范围

用户最新纠偏：**“仅原来右下角有按钮的才改，没有的不要新加。”**

以 `c285bbd651c27b10b3c849fe7d8bb4dc1220b7dc` 为审查基线，只把已有 `floatingActions` / `PageActionColumn` 的右下角竖排按钮移到页面最底部的全宽横行。按钮的可见集合、回调、启用禁用条件和返回路径均沿用基线；不自动补返回、取消、关闭，不给没有操作槽的页面新增底栏。原本已横向的 `BottomActionBar` 保留原实现与原按钮，包括主按钮本来就是“返回”的情况。

颜色输入行重置、选择工具条、消息预览按钮、消息列表滚动图标、主页标签导航、微信宿主 UI 仍在原位。

## 审查与纠偏

原智能体报告的 21 条 source 合同、15 组 / 1050 条策略断言确实可复跑通过，但其合同包含超出最新授权的按钮扩展。本轮已修正：

1. 删除 `fallbackBack` 自动补按钮及 `LocalSettingsFooterBack` 注入，footer 只渲染调用方已有动作。顶部原返回处理和 handler 注册保持。
2. [`PageActionPolicy.kt`](../app/src/main/java/dev/yoo/ui/PageActionPolicy.kt) 与 [`YooPageActions.kt`](../app/src/main/java/dev/yoo/ui/miuix/YooPageActions.kt) 恢复基线实现：secondary → middle → primary；空白与原本被过滤的“返回”仍过滤，取消和关闭保留，不扩展原浮动按钮集合。
3. [`MiuixSettingsPagePages.kt`](../app/src/main/java/dev/yoo/ui/miuix/MiuixSettingsPagePages.kt) 的 `BottomActionBar` 恢复基线 `Row` / `BottomBarButton`，避免让原横向底栏的“返回”经过浮动策略被过滤；其 `backAction` 选择和注册均保持。
4. [`YooLocalPluginPage.kt`](../app/src/main/java/dev/yoo/ui/miuix/YooLocalPluginPage.kt) 恢复 `if (snapshot != null)` 可见门控及原保存禁用表达式；读取中或读取失败时不新增保存/返回栏，已存在的顶部 `requestBack` 及未保存确认保持。
5. 原新 scaffold 把三键导航额外间距放在 footer 自身 padding 中，导致空操作槽仍测出额外栏高。现将该间距归入底部安全 inset，一次消费；空操作槽不再因导航间距产生非零操作高度。

上述前四项涉及的生产文件已恢复至基线对应代码；本轮实际保留的底栏生产改动集中在 [`SettingsScaffold.kt`](../app/src/main/java/dev/yoo/ui/SettingsScaffold.kt) 与 [`SettingsFloatingActions.kt`](../app/src/main/java/dev/yoo/ui/SettingsFloatingActions.kt)。未写入 [`MiuixSettingsPage.kt`](../app/src/main/java/dev/yoo/ui/miuix/MiuixSettingsPage.kt)。

## 实现与空间预留

`SettingsScaffold` 保留原 `bottomBar` 与 `floatingActions` 签名，只在调用方提供已有动作槽时挂载全宽 `BottomCenter` footer。浮动按钮不再右对齐、抬高或独立纵向滚动。

`SettingsFloatingActions` 保留兼容名称，内部为 `Row`。已有按钮等权分配实际可用宽度，文字允许换行，intrinsic height 取最高按钮并令按钮等高；无动作时直接返回，不在窄屏回退成竖列。原主动作 `enabled` 仍只控制自身点击与禁用外观。

footer 在全宽约束下用 `onSizeChanged` 回写真实动作高度；现有 `PageViewportPolicy` 按该测高缩小内容真实约束。安全区在测量前从可用窗口中扣除，因此内容不会继续使用 footer 遮挡的区域，也不会把安全间距误记为动作高度。

底部将 navigation bars、IME、既有导航资源 fallback 与三键导航额外间距作 union，一次消费最大的遮挡；IME 可见时不叠加三键额外间距。水平方向消费 `safeDrawing`，横屏侧边系统栏与刘海从实际按钮宽度中排除。

现有 viewport policy 的内容最小空间上限仍保留；极低窗口或极窄屏配超大字体可能因物理空间不足而裁剪，需设备验收。本轮没有修改该策略算法或通过覆盖内容绕开限制。

## 七处原浮动调用

| 页面 | 保留的原按钮与可见条件 |
| --- | --- |
| `InputHintMiuixPage` | 重置 / 取消 / 保存，三个原动作与回调 |
| `ScriptPluginManagerPage` | 仅导入插件，仍受 `busyText.isEmpty()` 控制 |
| `ContactPickerPage` | 原确认或保存按钮；多选且当前候选非空时才显示全选 / 取消全选，不加返回 |
| `FavoritePickerPage` | 保存选择；多选且当前结果非空时才显示全选 / 取消全选，不加返回 |
| `ScheduledTaskEditorPage` | 可选立即执行 / 可选删除 / 保存任务，共 1–3 个原按钮，不加第四个返回 |
| `AntiRecallMiuixPage` | 仅保存设置，原校验与提交回调保持 |
| `YooLocalPluginEditor` | 仅 `snapshot != null` 时显示原保存按钮；保存中 / 无修改禁用，不加返回 |

专项 source 合同将这七处完整操作槽（含构造、全部回调、动态可见条件、禁用条件）逐字对照基线快照 [`baseline_floating_slots.json`](../scripts/tests/wx312_bottom_actions/baseline_floating_slots.json)，并确认所有 `PageActionColumn` 调用仍只出现在这些槽内。测试运行时不依赖 Git 或联网。

原本已横向的 `BottomActionBar` 调用继续使用原 renderer；`ScriptPluginAgentSkillsPage` 仍在此路径内。扫描未发现额外 `BottomActionSurface`；Agent 对话的右下角“回到底部”、主页 `FloatingBottomBar`、`ScriptFloatingGlassBarHost` 及 `VoiceForwardMiuixDialog` 不属于此次页面操作迁移。

## 离线验证

执行：

```powershell
python scripts/run_wx312_bottom_actions_tests.py
```

本轮结果：

- **33 条 source 合同通过**：仅原槽创建 footer、无自动返回注入、7 处动作构造与回调完整匹配基线、旧横栏返回保留、本地编辑器加载门控保留；同时检查全宽横排、测高预留、长标签、等宽等高、导航 / IME union 与水平安全区。
- 现有本地缓存 Kotlin 编译器编译执行真实生产 `PageActionPolicy` 与 `PageViewportPolicy`，**15 组 / 1065 条断言通过**。覆盖原 1/2/3 按钮集合与顺序、回调隔离、取消 / 关闭保留、原浮动返回过滤、动态任务按钮、禁用隔离、重组无副作用、实测栏高增减、窗口 / IME 缩减及空 footer。
- runner 不运行 Gradle、不联网、不下载、不读取用户插件 / 聊天 / 凭据，不使用预编译 app 类。`--source-only` 会明确报告未执行 Kotlin。

这些结果不代表 Android / Compose 编译或渲染、系统手势、软键盘、真机字号或 R8 验证。本轮未执行 Gradle、构建或发布；设备仍需检查 1/2/3 按钮、横竖屏、窄屏、超长标签、字体缩放、手势 / 三键导航、键盘开合及未保存确认。

## 旧合同适配边界

本轮不修改旧验证脚本，由父集成按最终实现调整：

- `verify_yoo_ui_source.py` 的右侧动作列 / 独立纵滚断言改为全宽横行、测高约束和无竖排。`heightIn(min = 48.dp)` 保留在浮动 renderer。
- `verify_wxenh_source.py` 的 `imePadding` / `BottomEnd` / `floatingLift` / 浮动 `Column` 断言改为导航与 IME union、`BottomCenter`、零 lift 与横向 `Row`。
- `UiInteractionPolicyTest.kt` 的原“返回过滤”合同无需改动，因浮动策略已恢复基线。原横向 `BottomActionBar` 的返回继续由其原 renderer 保留。
