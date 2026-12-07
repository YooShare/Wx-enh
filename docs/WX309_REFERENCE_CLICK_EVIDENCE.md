# WX309：6.2.2 参考 APK 点击详情静态证据

本报告确认参考实现的设置、点击绑定、当前消息读取、详情弹窗及显式发送边界。取证代理只新增本报告和外层 `reference-*` 研究文件，生产实现由主代理与消息时间运行时代理处理。

## 样本与方法

| 项目 | 实际核验值 |
| --- | --- |
| 输入 | [Hchat_6.2.2.apk](../../Hchat_6.2.2.apk) |
| 包名 | `h.Hchat` |
| versionName / versionCode | `6.2.2` / `496` |
| 字节数 | `6129209` |
| SHA-256 | `23945a1867efd473c58bd43961617d8767bc6bbecf4de563b08da83b8e05188e` |
| 目标 DEX | `classes.dex` |
| 开始取证时源码 HEAD | `d76864bb72fed90943968bc8507ba58ede0c440b` |

只用 ZIP/DEX 静态读取、已有 `aapt2`、JDK 21 和缓存 JADX 1.5.5。没有启动 APK、加载/执行 APK 类、请求 APK 中的 URL、读取凭据或读取设备聊天数据。证据中的 `content`、`talker`、`msgSource` 等都是程序字段名，不是用户消息值。

先按“点击显详情”“message_details”“消息显示时间”定位，再沿直接方法/字段引用缩小范围。JADX 只输出相关方法或相关方法的局部窗口，没有全包导出。部分混淆方法的 JADX 结果存在控制流告警；关键分支同时以原始 DEX 指令核对。

最小复核入口为 [关键 opcode 节选](../../.dev-tools/research/wx309/reference-critical-opcodes.txt)；其每个方法头带 DEX、`code_off`、指令区 SHA-256。PC 均为十六进制 **code-unit 偏移**，不是 APK 文件偏移。

## 设置 key、默认值与真实入口文字

`Lx02;->m0()Lq02;` 为运行时配置读取，`Lgu1;->i0(...)V` 为设置页初始化。两边都将 `message_details_click_show` 的缺省值设为 **true**。

直接证据：

```text
x02.m0  code_off=0x38d980
0156: 011a 93e6       const-string v1, "message_details_click_show"
0158: 1712            const/4 v7, 1
0159: 3072 04fb 0712  invoke-interface {v2,v1,v7}, SharedPreferences.getBoolean

示例设置侧 gu1.i0  code_off=0x369cb0
023f: 081a 93e6       const-string v8, "message_details_click_show"
0241: 1912            const/4 v9, 1
0242: 4071 2171 7982  invoke-static {v2,v8,v9,v7}, cm1.i(prefs,key,default,composer)
```

`q02.toString()` 的字段标签直接将 `q02.k` 对应为 `clickShow`；`m0` 将上述布尔读取结果传入该配置对象。见 [设置与读取方法](../../.dev-tools/research/wx309/reference-jadx/reference-click-settings.java.txt) 和 [配置字段名称](../../.dev-tools/research/wx309/reference-jadx/reference-content-helpers.java.txt#L448)。

相关默认值如下；颜色和尺寸仅作为参考事实记录。

| key | 参考 APK 缺省值 |
| --- | --- |
| `message_details_enable` | `false` |
| `message_details_click_show` | `true` |
| `message_details_format_content` | `false` |
| `message_details_position` | `message_bottom` |
| `message_details_format` | `${time}` |
| `message_details_time_format` | `HH:mm:ss` |
| `message_details_text_size` | `10` sp |
| `message_details_avatar_gap` | `2` dp，读取后限制到 `0..64` |
| `message_details_left_margin` | `64` |
| `message_details_right_margin` | `64` |
| `message_details_light_text` / `message_details_dark_text` | `#FFFF0000` |
| `message_details_light_bg` / `message_details_dark_bg` | `#00000000` |

主功能缺省关闭与点击选项缺省开启是两个独立设置。

`gu1.i0` 将页面标题与标识都传为“消息显示时间”。`Ltp;->invoke(Object,Object)` 的 case 3 实际调用设置组件 `xc2.w0`，可见文字为：

| 控件 | 标题 | 说明 |
| --- | --- | --- |
| 主开关 | 消息显示时间 | 开启后按所选位置显示自定义消息时间 |
| 点击开关 | 点击显详情 | 点击详情文字后打开消息内容详情 |
| 格式化开关 | 内容格式化 | 打开详情时格式化 XML 内容 |

这些文字来自 [实际设置组件调用窗口](../../.dev-tools/research/wx309/reference-jadx/reference-settings-labels.java.txt)，不依赖搜索索引中的同名字符串。

参考 APK 确实提供四项位置选项。`Lgu1;->e2()List`，`code_off=0x35d5b4`，直接构造以下列表：

| 持久化值 | 下拉选项文字 |
| --- | --- |
| `message_bottom` | 消息下方 |
| `bubble_right` | 消息气泡旁边 |
| `avatar_above` | 头像上方 |
| `avatar_below` | 头像下方 |

`Lo63;->invoke(Object,Object)` 的 case 0 调 `gu1.f2(currentValue)`、`gu1.e2()`，再调用 `xc2.i0("显示位置", summary, options, currentValue, callback, ...)`，因此这四项参与真实设置控件。`gu1.f2("bubble_right")` 的摘要为“对方消息在右侧，自己消息在左侧”；其余摘要与对应选项名称一致。见 [选项定义](../../.dev-tools/research/wx309/reference-jadx/reference-send-position.java.txt#L256) 和 [选择器调用](../../.dev-tools/research/wx309/reference-jadx/reference-position-selector.java.txt)。

本轮用户请求采用“消息下方”，四项列表是参考证据，不构成本轮恢复其它三个位置入口的要求。

## click listener → 当前消息 → dialog

完整调用链如下，混淆类名只作为该样本证据：

```text
SharedPreferences[message_details_click_show, default=true]
  → x02.m0 → q02.k (clickShow)
  → x02.F(details,row,...,currentMessage)
  → new xp1(currentMessage, details, runtime, 1)
  → label.setOnClickListener(listener)
  → xp1.onClick 的 case 1
  → runtime.Y(capturedMessage, capturedDetails.type, true)
  → 获取本次完整消息字段与详情内容
  → AlertDialog：编辑 / 复制 / 关闭
```

### 绑定与回收

`Lx02;->F(...)Z`，`code_off=0x3902c0`：

- `pc032f` 读取 `q02.k`；`pc0331 if-eqz` 跳到禁用分支 `0350`。
- 开启时先查 `label.isClickable()` 和弱表中的 `p02.d`。`pc033f if-ne` 比较旧消息对象与本次消息对象；不相同则跳到 `0343` 创建新监听器。已经可点击且消息对象相同才复用原监听器。
- `pc0346` 调 `xp1.<init>(currentMessage, details, runtime, 1)`；`pc0349` 安装监听；`pc034c` 置可点击。
- 关闭且当前可点击时，`pc0357` 将监听器清为 `null`，`pc035b` 置 `clickable=false`。
- `x02.t0` 更新 `WeakHashMap<TextView,p02>`，记录当前行、相关视图、消息对象及详情。

[F 的局部反编译](../../.dev-tools/research/wx309/reference-jadx/reference-listener-binding.java.txt)丢失了一个 goto 的结构，不能按该伪代码的缩进推断复用/重绑条件；上述结论已按 [原始 opcode](../../.dev-tools/research/wx309/reference-critical-opcodes.txt#L441) 核对。

### 点击时重新取完整消息

`Lxp1;->onClick(View)V`，`code_off=0x34e7b0` 的 case 1：

- `pc0086` 调 `x02.Y(message, Integer.valueOf(oldDetails.a), true)`。第三个参数来自方法头 `pc000a const/4 v12,1`。
- `x02.Y(Object,Integer,boolean)`，`code_off=0x38dca8`，在完整读取分支通过 `getContent / field_content / content`、`getTalker / field_talker / talker` 等取本次消息字段。
- `px2.toString()` 将 `d/f/g/h/j` 分别标为 `talker/content/body/msgSource/nativeClassName`，可用于确认混淆字段语义。
- 弹窗正文先用 `M0(details.f)`，空白则回退 `details.g`，再空白回退 `details.h`。不是把时间标签文字当作正文。
- 标题采用 `details.j`，为空才回退“消息详情”。
- `pc0434 / 043a / 0440` 分别设置中性“编辑”、负向“复制”、正向“关闭”按钮；`pc0444` 显示弹窗。
- 显示后再给按钮安装 `wz1`（编辑）、`zz1`（复制）、`a02`（正按钮）监听器。

详见 [点击与建弹窗](../../.dev-tools/research/wx309/reference-jadx/reference-click-settings.java.txt#L540)、[消息字段读取与正文处理](../../.dev-tools/research/wx309/reference-jadx/reference-dialog-actions.java.txt#L207) 和 [字段名称](../../.dev-tools/research/wx309/reference-jadx/reference-content-helpers.java.txt#L429)。

## 格式化、复制、编辑与发送边界

### 显示格式化

点击分支读取 `message_details_format_content`，缺省 **false**。真实条件为：

```text
display = (format_content || V(originalBody))
        ? replace(originalBody, "><", ">\n<")
        : originalBody
```

所以即使格式化开关关闭，满足 `V` 的 XML 形态内容仍自动换行。`V` 只检查 trim 后以 `<` 开头、以 `>` 结尾且第一个 `>` 索引大于 1，是形态判断，不是 XML 解析器。

`M0` 会在正文包含 `":\n"` 且此前缀非空、不含 `<` 和换行时移去该前缀；因此这里的 `originalBody` 是选出的消息正文，不必然等于含发送者前缀的底层原始字段。

这些操作是字符串处理与视图赋值，未调用发送 API。可复核 [xp1 的格式化 PC00a7..00be](../../.dev-tools/research/wx309/reference-critical-opcodes.txt#L495) 以及 [M0/V 方法](../../.dev-tools/research/wx309/reference-jadx/reference-dialog-actions.java.txt#L455)。

### 复制

`Lzz1;->onClick(View)V`，`code_off=0x38a478`：

- 查看状态有选区：复制显示文本的选区；无选区：复制上述 `originalBody`。
- 编辑状态有选区：复制编辑框选区；无选区：调用 `H0` 取得正文后复制。
- `x02.j(Context,String)`，`code_off=0x394538`，仅取 `ClipboardManager` 并调用 `setPrimaryClip(ClipData.newPlainText("消息详情", text))`。
- 复制分支未调用 `za6.A`、`za6.y` 等发送入口。选区复制可保留显示换行；不能将所有复制情况概括为始终返回底层原始 XML。

`H0`，`code_off=0x393850`：编辑文本与初始显示串完全相同时返回 `originalBody`；发生修改时用正则 `>\s+<` → `><` 压缩标签之间的空白。这不是完整的 XML 序列化。见 [H0 与剪贴板](../../.dev-tools/research/wx309/reference-jadx/reference-content-helpers.java.txt#L3) 和 [复制监听器](../../.dev-tools/research/wx309/reference-jadx/reference-dialog-actions.java.txt#L73)。

### 进入编辑与显式发送

`xp1` 创建新的 `ak4` 布尔状态对象（`pc037f`），初始 `j=false`。`wz1.onClick` case 1 在未编辑时只调用 `x02.I0`：

- `I0`，`code_off=0x394f9c`，`pc0006 const/4 v0,1`、`pc0007 iput-boolean` 设置 `editing=true`。
- 将只读正文视图换为 EditText、保留阅读位置并聚焦编辑框。
- 中性按钮由“编辑”变为“搜索”；正按钮由“关闭”变为“发送”；负按钮仍为“复制”。
- `I0`、`L0`、`wz1` 的编辑/搜索切换路径没有发送调用。

真正发送只出现在正按钮的 `La02;->onClick(View)V`，`code_off=0x38a654`：

```text
0002: iget-boolean editing = ak4.j
0009: if-nez editing → 0019
0011: dialog.dismiss()
0014: return-void
0019: 编辑状态后续路径
0021: x02.H0(...) → trim
0084: cm1.k() → 消息发送 API
0097: za6.A(talker, content)  // AppMsg XML 分支
00b2: za6.y(talker, content)  // 普通文本分支
```

发送前取 `details.d`（talker），空白时回退当前聊天页会话；会话或正文为空则提示失败。完整 `<appmsg ... </appmsg>` 走 `za6.A`，其它 XML 形态不支持直接发送；不属于 AppMsg 的图片 XML 也直接拒绝。`za6.A` 继续使用 `DexFinder.sendXmlAppMsgMethod`；`za6.y` 走文本消息发送请求。没有实际运行这些方法。

因此本次检查的详情链中：**打开、格式化、复制、切换到编辑均不发送；进入编辑后，用户再次点击已显示为“发送”的正按钮，才进入发送 API。** 这不是“编辑保存覆盖原消息”。

关键门控与调用见 [a02 的原始 opcode](../../.dev-tools/research/wx309/reference-critical-opcodes.txt#L7)、[编辑状态切换](../../.dev-tools/research/wx309/reference-jadx/reference-content-helpers.java.txt#L13)、[正按钮监听器](../../.dev-tools/research/wx309/reference-jadx/reference-dialog-actions.java.txt#L3) 和 [发送 API 的静态目标](../../.dev-tools/research/wx309/reference-jadx/reference-send-position.java.txt#L3)。`a02`、`za6` 的部分 JADX 布尔/异常分支有告警，不能据反编译里可疑的 Toast 三元表达式断言发送成功；门控与两个直接发送调用已独立核对 DEX。

## 可复现入口与确认边界

- [目标字符串与调用索引脚本](../../.dev-tools/research/wx309/reference-index.py)：基于项目现有只读 DEX 解析器，支持精确方法/类元数据/调用者筛选；输出限制为外层 `reference-*` 文件，禁写 Python 字节码缓存。
- [有限 opcode 证据生成脚本](../../.dev-tools/research/wx309/reference-focus.py)：先核对固定 APK SHA-256，再按列出的目标方法和 PC 窗口生成关键证据。
- [JADX 方法提取器](../../.dev-tools/research/wx309/reference-jadx/ReferenceMethodDump.java)及[离线启动脚本](../../.dev-tools/research/wx309/reference-jadx/reference-run.py)：使用已有缓存依赖，只提取所选方法；`方法@锚点` 仅输出锚点附近窗口。

```powershell
& <bundled-python> .dev-tools/research/wx309/reference-focus.py
& <bundled-python> .dev-tools/research/wx309/reference-jadx/reference-run.py reference-check.java.txt 'x02:m0' 'a02:onClick' 'gu1:e2'
```

本报告确认的是所核验 6.2.2 样本的静态行为。未验证设备上的布局、手势、列表回收、设置即时刷新或真实发送成功；未将混淆类名当作跨版本稳定 API；没有推断其它功能也不存在发送行为。整条消息下方的布局与当前源码的点击接线，由对应实现代理独立完成与验证。
