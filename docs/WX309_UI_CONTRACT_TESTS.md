# Wx-enh 3.0.9 / Code48 设置源合同维护记录

本轮由测试代理 `wx309-ui-checks` 独占维护测试与本记录。起始源码为 3.0.8 / d76864bb72fed90943968bc8507ba58ede0c440b；生产设置、UI、Provider、版本与消息运行时由主代理及运行时代理修改。本代理没有修改生产或运行时测试。

## 参考来源与固定基线

- 本机只读参考目录 `E:\deepseek\Wx-enh\.dev-tools\cross-version-reference` 的 HEAD 已核对为 `b9863a7be030823f1d53ec0f1db69b07c4d74fec`。该快照的消息设置精确为 **13 键、15 个模板变量、5 个时间预设**，不包含点击详情键。
- 新增契约来自本任务已提供并经 opcode 确认的 Hchat 6.2.2 APK 证据：SHA-256 `23945a1867efd473c58bd43961617d8767bc6bbecf4de563b08da83b8e05188e`；`KEY_MESSAGE_DETAILS_CLICK = "message_details_click_show"`，`DEFAULT_MESSAGE_DETAILS_CLICK = true`。本代理的测试不重新读取或运行 APK。
- [共享源合同](../scripts/tests/wx308_ui/test_source_contracts.py) 保留 `MESSAGE_KEYS` 为原 13 键，单列 `APK_MESSAGE_KEYS`，以 `CURRENT_MESSAGE_KEYS = MESSAGE_KEYS | APK_MESSAGE_KEYS` 精确要求当前 14 键。参考合同继续要求 b986 原 13 键并明确断言其没有 click 键，没有扩大为数量下限。

## 本轮改动与新增覆盖

[新 3.0.9 入口](../scripts/run_wx309_ui_contract_tests.py) 和 [既有 3.0.8 入口](../scripts/run_wx308_ui_contract_tests.py) 共享同一套合同，避免复制用例。没有重复新建另一份 UI suite；本轮新增的 9 个用例集中在 [MessageDetails309Contracts](../scripts/tests/wx308_ui/test_source_contracts.py#L225)。

1. 原 13 键、15 变量、5 预设基线保持；新增键精确只有 click，字面量与 true 默认正确。
2. `clickShow` 从新键和新默认读取，初始化不写入偏好。
3. `setClickShow` 更新状态后即时 `apply`，只写 click 单键，不提交样式、调用保存或修改总开关。
4. 点击开关仅在 enabled 时显示；“内容格式化”同时处于 enabled 与 clickShow 的有效范围，并保持草稿回调。
5. 原 12 个样式输入保持可用，不会因关闭点击详情而被 clickShow 隐藏。
6. 保存按钮确实调用 `saveValues`；保存一次精确写 14 键，键不缺失、不重复，原 Boolean / Int / String 类型保留，并写入当前 clickShow。
7. 恢复默认通过既有即时 setter 写总开关默认及 click true；12 个样式只重置草稿，没有额外 editor、直接写入、保存或隐藏提交调用。恢复默认按钮本身也不得在 `resetValues` 之后额外调用保存。
8. 除两个即时 setter 与显式保存函数，页面的样式编辑不会直接写入偏好。
9. Provider 及页面摘要明确显示于完整消息内容下方，并移除将消息时间锚定到头像的旧文案。

原 17 个用例（12 个 UI 源合同、3 个只读上游核对、2 个产品接线）全部保留。游戏互斥/骰子与猜拳枚举、会话四模式及输入 gate、状态词单开关、四项详情与返回/搜索路由、备份清单、组件字号、间距与字号范围、颜色清理、自定义格式和排除聚合扩展的实质断言不变。参考核对另加强了旧快照五个时间预设一致性。纯 Python AST 比对核实：原 15 个用例的 AST 原样保持，另 2 个为 13+1 键适配及参考预设/无 click 证据加强；原基线三组常量 AST 也保持一致。

[产品源范围检查](../scripts/verify_wxenh_source.py) 只将版本默认断言与成功文字从 3.0.8 / 47 更新至 3.0.9 / 48，18 个可见 feature、20 个组件以及其余实质断言原样保留。[协议移除检查](../scripts/run_yoo_no_agreement_tests.py) 不含待更新的 3.0.8 / 47 文字或版本默认断言，因此没有修改。

## 授权回归与结果

以下命令均在项目根目录执行；`-B` 避免产生新的 Python 字节码缓存，`-X utf8` 保证 Windows 源码解码一致。

```powershell
python -B -X utf8 scripts/run_wx309_ui_contract_tests.py --include-product --reference E:\deepseek\Wx-enh\.dev-tools\cross-version-reference
python -B -X utf8 scripts/run_wx308_ui_contract_tests.py --include-product --reference E:\deepseek\Wx-enh\.dev-tools\cross-version-reference
python -B -X utf8 scripts/verify_wxenh_source.py
python -B -X utf8 scripts/run_yoo_no_agreement_tests.py
python -B -X utf8 scripts/verify_yoo_ui_source.py
git status --short
git diff --check
git diff --stat
```

| 检查 | 实际结果 |
| --- | --- |
| 3.0.9 完整 UI / 产品 / 固定参考合同 | 主代理修正“下间距”旧头像文案后，26执行、26通过、0失败、0错误、0跳过 |
| 3.0.8 兼容入口 | 代理冻结时25/26，唯一失败为同一个旧文案；本轮最终由3.0.9入口执行两入口共用的完整26项测试 |
| 3.0.9 / Code48 产品源范围 | PASS；精确 18 features / 20 components 等原断言通过 |
| 协议移除及既有边界 | 4 / 4 通过 |
| 既有界面源检查 | 75 / 75 通过 |
| 内存变异验证 | 13 个原控制通过；13 个错误版本均产生预期 AssertionError，无测试错误 |

内存变异只替换测试类读取到的字符串，不改磁盘生产文件。已验证会被拒绝的错误包括：click 默认 false、键字面量错误、读取默认 false、点击 setter 提交样式、点击 setter 调用整页保存、保存遗漏 click、重复保存 click、多存无关字面量键、格式化 gate 反向、绕过 enabled 显示点击开关、重置提交草稿、重置 click false，以及恢复默认按钮在调用 reset 后额外保存。

## 验证边界与冻结

本代理只执行源合同和纯 Python 内存检查，没有运行 Gradle、构建、APK、签名、GitHub 或设备验证，没有写 Own、输入 APK、附件及只读参考。没有复制截图内的聊天内容或身份 ID。

消息布局默认 `message_bottom`、完整内容下方的实际 View 布局、点击 token 与关闭时清 listener 的运行时验证由运行时代理负责；本记录不将源码断言当作 Compose、Android、微信设备或实际点击结果。

测试冻结状态：测试代理保留当时抓到的旧头像文案失败后冻结测试，未放宽断言。主代理已将“下间距”说明修正为时间文字下方的间距，再执行完整3.0.9合同得到26/26通过，测试内容保持冻结。消息运行时另完成首帧稳定布局修正及第11项生产helper回归，详见 [布局与点击记录](WX309_MESSAGE_TIME_EVIDENCE.md)。
