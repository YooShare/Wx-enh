# 3.0.9 消息底部时间与点击详情修正

3.0.8 按此前参考将标签挂在头像上方，与用户确认的实际需求不符。本次以用户上传并授权只读逆向复用的 `Hchat_6.2.2.apk` 为主要参考：时间/模板标签放在整条消息内容下方，含引用预览与卡片；增加“点击显详情”，点击只显示当前消息详情，默认开启与该 APK 一致。查看、复制、关闭和进入编辑均不会发送，只有编辑后明确点击“发送”才复用已有发送接口。

本次消息生产改动限于 `YooExtraFeature.kt` 及新增 `MessageDetailsLayout.kt` / `MessageDetailsClickBinding.kt`。组件 ID 仍为 `yoo_message_time`，78/80 完整/payload/getItem 定位、共享串行安装器、运行时指纹缓存和其它四项功能不变。设置常量/UI/provider/版本由主代理与 UI 代理分别维护；消息运行时消费 `KEY_MESSAGE_DETAILS_CLICK` / `DEFAULT_MESSAGE_DETAILS_CLICK`，实际 key 为 `message_details_click_show`，默认 `true`。

## 参考 APK 身份与实际布局链

参考 APK：包 `h.Hchat`、版本 6.2.2 / Code496、6,129,209 字节；SHA-256 为 `23945a1867efd473c58bd43961617d8767bc6bbecf4de563b08da83b8e05188e`。只读取文件与 DEX 指令，没有将 APK 加入宿主进程、执行其中类、加载其账户数据或使用其网络/凭据。

压缩后的 `x02.m0()` 读取 `message_details_position`，默认 `message_bottom`。`x02.F(...)` 有其它位置分支，本次只实现用户明确要求的 message_bottom，不新增其它位置选项。

message_bottom 分支跳过头像锚点，从原生时间 TextView 的父 ViewGroup 查找内容：`x02.B(holder,parent)` 找零参 `getMainContainerView():View`，再以 `x02.l(content,parent)` 提升到该 parent 的直接子 View；找不到时用 `x02.X(...)` 做内容回退。父布局支持 RelativeLayout 和 LinearLayout。

RelativeLayout 以完整内容直接子项为 `BELOW` 锚点，收/发文字采用内容边界对齐。Vertical LinearLayout 将附加标签插在完整内容项之后。`x02.A0` 和 `b02.invoke()` 的预绘制路径读取 `offsetDescendantRectToMyCoords`、实测内容 Rect 和 marginStart/marginEnd，以处理隐藏头像等布局。未据 JADX 对包含合并分支的伪代码单独推断；使用仓库 DEX parser 保留了这些方法的原始指令、调用、字段与代码哈希。

| 参考方法 | classes.dex code_off | 指令 SHA-256 |
| --- | --- | --- |
| `x02.F(...)` 消息标签布局 | `0x3902c0` | `dcf037d8617c38ae07caa1e717417f1d1d9d85077f30c07b0eb34d8ef3e0edf8` |
| `x02.B(Object,ViewGroup)` 主内容容器 | `0x38e694` | `515b0d5a9ded6a2d72ec826631e048f61249da5e3d75f60cadc96d5eef57f753` |
| `x02.A0(TextView,ViewGroup,View,boolean,int)` 预绘制调度 | `0x394ce8` | `65415f63c6ca82433d88e094c83eac74be8841fc1ed2f65a04be61fc16c1d820` |
| `b02.invoke()` 内容边界对齐 | `0x38a828` | `3a5b4a101a5f4c1fe1a9583f9eb3fbd0c86b4d45b3479ddf875828033c3f662a` |

设置默认、点击重绑、详情全文与发送边界的独立 opcode 复核见 [参考点击证据](WX309_REFERENCE_CLICK_EVIDENCE.md)。其中 `xp1.onClick` 对捕获的消息调用 `x02.Y(message,type,true)` 重新读取完整详情；初态弹窗为“编辑 / 复制 / 关闭”。`a02.onClick` 先检查编辑状态，未编辑只 dismiss 并 return，编辑后才可能进入文本/AppMsg 发送路径。

## 本项目最小落地

`messageDetailsContentAnchor` 复用已存在的 `getMainContainerView` 反射缓存与原生时间的父布局，不再以头像或“最高 TextView”作为垂直锚点。它收集该 holder 中仍附着的内容 View，排除原生时间、头像、用户名、选择框和状态/进度辅助项。`MessageDetailsLayout` 将这些 View 提升为父布局的完整内容分支，使用可见分支的最低底界；独立引用预览在主文本下方时同样纳入。头像隐藏不再影响垂直布局。

附加标签始终是模块拥有的独立 sibling；不包装、搬移或重排宿主消息主体，不覆盖宿主 click/longClick/tag。RelativeLayout 使用 BELOW；Vertical LinearLayout 仅插入自己的标签，保留所有宿主子项相对顺序。收/发按实际内容边界对齐，RTL 根据当前 layoutDirection 选择物理左右边。长模板从当前内容的对齐边到可用行边限宽，避免为了容纳长文字把时间推离消息边缘。默认底部间隔 2dp，沿用字号、模板、时间格式、明暗颜色/背景和四向间距；顶部/底部间距保留在安全边界内，负间距不会让文字覆盖消息底部或下一行。

本次移除头像 padding 补偿。行高度仅由自己的标签和稳定 margin 参与宿主布局决定，没有每条/每次 bind 累加 padding、minHeight 或宿主高度。异步内容尺寸改变时，附加的 layout listener 只更新标签必要的布局参数。整合审查补充处理首次显示时序：预绘制中更改 LayoutParams 或重排标签时保持 INVISIBLE，使用原有有界调度等待后续布局稳定后才显示；有效布局推进会重置之前零尺寸等待的尝试计数，避免异步内容恢复后标签仍不显示。需要生成锚点 ID 时只在 NO_ID 上生成，清理时仅恢复仍等于模块生成值的 ID；原有 ID、宿主后来写入的 ID、tag 与原有 listener 保留。

full/payload/item 的既有最外层绑定与 token 失效逻辑保留。每次新绑定先清理旧标签、点击和布局监听；偏好变化、关闭、离屏、回收、重新附着和 destroy 都沿用同一清理入口。布局会话与预绘制检查当前会话身份、root token 和所属行；旧 dispatch 快照不能使另一条消息的标签重新出现。

`MessageDetailsClickBinding` 只控制模块标签的 click listener。它持有行与原生消息的弱引用，并在点击时再次检查：当前 listener 身份、功能与点击开关、label 可见/附着、root token、当前行消息身份和 parent 链。捕获旧 listener、行复用、payload、禁用或 destroy 后均不能打开另一条消息。

完整消息在点击时由 `messageDetails(..., includeContent=true)` 重新读取，包含正文、talker、source、ID 与创建时间，不使用默认 `${time}` 模板下的懒读内容快照。既有详情显示/复制/格式化/编辑 UI 保留；`MessageDetailsDialogState` 明确区分初态“关闭”和编辑态“发送”。打开详情、复制和进入编辑不调用发送接口。

## 验证与实际边界

执行：

```powershell
python scripts/run_wx309_message_time_tests.py --project-abi
python scripts/tests/wx309_message_time/reference_layout_evidence.py --apk 'E:\deepseek\Wx-enh\Hchat_6.2.2.apk' --output 'E:\deepseek\Wx-enh\.dev-tools\research\wx309\message-time-reference'
```

第一条直接编译并执行实际生产 `MessageDetailsLayout`、`MessageDetailsClickBinding`、`MessageDetailsDialogState`、行状态与原预绘制队列；Android View/Rect/LayoutParams/observer 采用明确的合成边界。整合后的11项新用例包含首次安装/配置改变时必须等待后续稳定布局才显示，并继续覆盖：整块引用/卡片、独立预览分支、自发/接收与 RTL、Vertical LinearLayout 原顺序、隐藏头像/嵌套容器、宿主 ID/tag/listener 保留、旧预绘制/布局回调、零尺寸与异步内容、长标签和反复刷新不累加行状态、点击时读取新完整内容、即时关闭/重新开启、旧消息 click 快照、离屏/destroy、初态正按钮只关闭和编辑后明确发送。

同一条命令继续运行原有生产回归：状态/模板/迁移/离屏 9 例、定位器 5 例、原 pre-draw/attach 14 例和消息类型 96 断言，并完整编译当前 hooker/独立 Feature、新 helper 和公共定位/调度源码，对真实 Android API 与 bundled DexKit AAR 校验 ABI。其它公共 API 以已有项目 dependency classes 链接。最终同一生产版本全部 exit 0，未运行 Gradle。

第二条仅检查授权 APK 身份和上述布局方法的真实 DEX 代码/调用形状，输出原始指令与方法哈希，通过。原 78/80 绑定、包装和原生字段证据仍见 [3.0.8 取证记录](WX308_MESSAGE_TIME_EVIDENCE.md)，本轮没有改这些定位合同。

所有临时产物位于外层 `.dev-tools/research/wx309/message-time-*`（原回归编译产物沿用 `.dev-tools/research/wx308/message-time-*`）。没有读取真实聊天、运行微信、发送消息、签名、打包或上传。合成 JVM 回归与 ABI 编译不能代替 Android 实测测量、ART/Xposed 安装、真实微信各类型卡片/引用布局、滚动性能或设备截图验收；这些边界明确保留。
