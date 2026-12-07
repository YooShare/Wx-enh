# WX311 消息时间横向对齐只读审查

审查基线：`5a6ebe1b25129d6bc686df0980aab6065d85181e`，用户指定 `3.1.0/49`。本审查不修改生产、测试或既有研究；新增内容仅为本文及独占研究目录。下述源码行号指审查开始时的 HEAD，后续主代理修复可能改变行号。

目标是消息可见外边缘与时间 **整个背景矩形** 的边缘关系。时间文字的 glyph/baseline 不作为水平基准；当前标签左右各有 `4dp` padding，它已属于背景矩形内部。

## 已确定的结构问题

[MessageDetailsLayout.kt](<../app/src/main/java/dev/yoo/hooks/items/yooextra/MessageDetailsLayout.kt#L92>) 的 `position()` 同时承担两个不同问题：

- L94–99 把内容映射成插入父容器的完整 direct branch，取最低分支作为 BELOW；这样可覆盖正文下面的引用/卡片。
- L100–110 又把所有原始 holder view 的 bounds 合并，用 `min(left)` / `max(right)` 决定横向边。这里没有“主内容 view 优先”的语义。

[YooExtraFeature.kt](<../app/src/main/java/dev/yoo/hooks/items/yooextra/YooExtraFeature.kt#L1280>) 的 `messageDetailsContentAnchor()` 先放入 `getMainContainerView()`，随后加上全部反射内容字段并去重；列表顺序不会影响上述 min/max。因此，即使主内容方法返回正确背景容器，额外宽 wrapper、引用、未识别辅助 view 仍可覆盖它的横向边。反过来，若 holder 只暴露媒体/卡片的内层 view，union 也不能恢复未暴露的外层背景边。

`messageContentViews()` 的字段名过滤在 [同一文件](<../app/src/main/java/dev/yoo/hooks/items/yooextra/YooExtraFeature.kt#L2296>)：它排除 time/avatar/click/check/status 等语义名称，但混淆字段名、标题/缩略图与外层宽 wrapper 无法只凭名称区分。这足以证明当前结构不能保证跨消息家族相同的边缘语义；仅凭该源码还不能反推出用户截图具体差值来自哪一层。

例如，父内容宽 `300`、右设置边距 `8`，主背景右边 `240` 时标签右边应为 `232`；同一 holder 多一个右边 `248` 的字段，旧 union 便把标签右边改成 `240`。另一家族只暴露右边 `236` 的内层图/文字，即使真实卡片右边仍为 `240`，旧计算也只能得到 `228`。按消息类型补 dp 无法消除这种语义不一致。

**用户截图根因仍应按实际配置与绘制边界核查，不能把 union 当作已证实的唯一原因。** 主代理后续转述用户设置为字号 `10`、左 `4dp`、上 `-6dp`、右 `6dp`、下 `12dp`，不是默认值。本代理未复制截图或私聊。若文字 view 的右侧包含 `tailRight` 的箭头/透明/非主体区域，而媒体 view 恰好紧贴可见主体，则即使各只有一个候选，也有：

```text
textOuterRight = textBodyRight + tailRight
mediaOuterRight = mediaBodyRight
oldTextLabelRight = textBodyRight + tailRight - marginRight
oldMediaLabelRight = mediaBodyRight - marginRight
```

当 `tailRight` 接近已设 `6dp`，文字时间背景会恰贴主体，媒体背景却内缩 `6dp`；收到消息的左侧也可有 `textOuterLeft = textBodyLeft-tailLeft`，正左边距 `4dp` 恰好补文字而把紧贴边图片向右推。这是与截图描述相容、且不依赖 union 的明确替代解释；`tailLeft/tailRight` 的真实值及来源须由宿主 XML/皮肤/绘制证据证明。

不能把所有 anchor 改成 body 边之后直接沿用相同 margin 就宣称保留原本文字：那会把原本文字也再向内移动。若目标是保留文字当前参数对应的视觉基准，需确定共同的 text-compatible reference，例如经证实的标准消息列/外壳边，或用可证实的主体→reference 几何转换。理想统一公式为 `labelRight = bodyRight + referenceTailRight - userMarginRight`，左侧同理；`referenceTailRight` 必须来自宿主几何，不能从用户设定的 `6dp` 倒推出补偿或直接取消设置。若产品改为统一以可见主体为零点，则还须明确迁移 margin 语义；本审查不建议未经说明改语义。

## 合并宿主只读证据后的可见边解释

本代理已只读复核同伴新增的以下研究结果，没有改写其输出：

- 78 文字背景解析（本机证据 R1） 与 80 解析（本机证据 R2）：自发 `drawable/o_ → bzu.9.png` 同为 `142×120` 的 xxhdpi PNG，SHA-256 `35c6974d35e29b17a3d124b766fc9dce806cee78ede63c74564a555553b0568d`。alpha≥128 的平直主体右边 x126、箭头最外 x141，相差 15px，即资源密度下 `5dp`。`npTc` padding 为左36/右51/上24/下24；`npOl` 前四整数为 `[0,0,1,0]`。接收 `bzp` 镜像为主体左15、箭头左0，padding 左51/右36，`npOl=[1,0,0,0]`。这说明 opticalInset 不是 5dp 主体箭头差，完整内容 padding 更不是主体边。
- 78 自发文字 w7 层级（本机证据 R3） 保留文字的有箭头背景，消息列与头像 include 分离；78 自发音乐 x3（本机证据 R4） 与 80 对应层级（本机证据 R5） 则是 `bjy → marginEnd=bn 的内部 wrapper → bpl圆角容器 → bpm → MusicView`。最终 78 字段赋值指令（本机证据 R6） 和 80 指令（本机证据 R7） 证实 music clickArea/main 为外框 `bpl`，不是内部 `bpm`（同伴已纠正早期口头名字映射）。`bpl/bpm` 同宽，无可据此恢复的箭头；bn 的值（本机证据 R8） 是 `6dp`。因此只从 bpm 升到同宽 bpl 仍不消除这个原生 6dp 缩进。
- 头像 include（本机证据 R9） 为 `MaskLayout(bk4) → ChattingAvatarImageView(bk1)`。对应 样式（本机证据 R10） 中两者外框都是 52dp，而 IV 自身有6dp padding。共同列必须取实际外框交界，不能取 IV 的 padding 内容矩形。
- 78 MVVM 图片 main 指令（本机证据 R11） 明确调用 `ChattingImgMvvmView.getMainContentIv()` 返回内层 ImageView，证明 `getMainContainerView` 名称本身不保证背景外壳。

对已确认的普通消息行，以自发 `columnRight = avatarMask.left`、接收 `columnLeft = avatarMask.right` 表示消息与头像列交界，与上述静态层级吻合：文字外框保留箭头，而 tight 音乐已在列内有约6dp 原生 margin；统一从同列应用用户左4/右6，可保留文字当前视觉位置并避免媒体再次内缩。这里不是按消息类型添加5/6dp，而是使用实际同根列交界，也不修改宿主 padding。真实字体、缩放、皮肤、动画与隐藏头像仍须单独验证，不能从静态 XML 宣称所有运行状态均已覆盖。

主代理后续拟修方案为：仅接受同根、正宽高且祖先 VISIBLE 的 MaskLayout，选择能同时容纳 nativeTime/content/column 的受支持父容器，取该列交界；没有共同父容器、slot 方向错误、零尺寸或不可见则回退明确单 main。最低共同祖先下的 mask branch 与 main branch 应分离且方向吻合，垂直重叠也比较 branch 整体，以容纳群用户名和长卡。该方案初审符合已证几何；实际落盘后的只读复核结论见本文末节。

[HideChatAvatarFeature.kt](<../app/src/main/java/dev/yoo/hooks/items/hideavatar/HideChatAvatarFeature.kt#L103>) 的现有实现确实把 mask LayoutParams.width 改成0，并把 avatar 置 GONE。主代理选择宽0槽先回退单 main、保留安全边界。因此本轮不应宣称隐藏头像时跨类型列统一已经验证。

## 6.2.2 直接依据与公式

只读输入 6.2.2参考 APK（本机证据 R12）：`6129209` bytes，SHA-256 `23945a1867efd473c58bd43961617d8767bc6bbecf4de563b08da83b8e05188e`。独占 提取脚本（本机证据 R13） 先校验此 hash，使用仓库静态 DEX parser；没有执行 APK 类。有限输出为 横向指令见证（本机证据 R14），共 1118 行；保留原始 u16 words、十六进制 code-unit PC 与方法代码 hash。其余无关指令窗口显式省略。

| 方法 | 已确认行为 | 直接 PC |
| --- | --- | --- |
| `x02.B(holder,parent)` | 查零参数 `getMainContainerView` 且返回 View；要求在 parent 内、非 GONE。若恰为 clickArea，还要求实测后足够“消息宽”而非覆盖近整行。 | `0x005f–0x00e6` |
| `x02.F(...)` | 分别保留 `l02(parent,directBranch,main)`；main 缺失才调用 X。 | `0x0136–0x015b` |
| `x02.l(view,parent)` | 找到 parent 的 direct child，最多向上八层；其结果作为完整纵向分支。 | 全方法 |
| `x02.A0(...)` | 创建 `b02(...,j=1)` 并挂预绘制回调，不在这里算边。 | `0x0000–0x0018` |
| `b02.invoke()` 的 j=1/default | 只对一个选中 view 构造完整 Rect，转到 parent 坐标，然后写标签一侧 margin。 | `0x002f–0x0087` |
| `x02.X(...)` | 反射字段筛选后取 Q0 **评分最高的一个 view**；不合并候选 bounds。 | `0x0107–0x0142` |
| `x02.Q0(view)` | 评分为截顶后的宽+高，加 TextView/子项/布局参数权重，扣头像描述与小尺寸项；不是最大面积。 | 全方法 |

`B` 的 clickArea 验收条件（`g=dp(8)`，`P_L/P_R` 是父 padding）为：

```text
rect.width < parent.width - P_L - P_R - g
    OR rect.left > P_L + g
    OR rect.right < parent.width - P_R - g
```

只有 main 就是 clickArea 才作此验收；它不验证 main 是否具有可见 background，更没有背景像素/箭头识别。

`A0 → b02(j=1)` 的具体公式：

```text
R = Rect(0, 0, anchor.width, anchor.height)
parent.offsetDescendantRectToMyCoords(anchor, R)

self:  rightMargin = marginEnd   = max(0, parent.width - parent.paddingRight - R.right)
other: leftMargin  = marginStart = max(0, R.left - parent.paddingLeft)
```

这里没有减 `anchor.paddingLeft/Right`，没有 drawable padding / optical inset / bubble arrow 修正，没有 union；水平输入是 main 本身，并非 directBranch。已有 b02 有限反编译（本机证据 R15） 与原始 DEX 符合。

必须保留的参考行为边界：`F` 的普通 `message_bottom` 并不一律走 A0。`z14 = hide_chat_avatar_{self/other} || avatarPlaceholder`；`F 0x05fa–0x0605` 确认该条件，`0x07cb` / `0x093a` 为 A0 门控。普通路径使用 `ALIGN_PARENT_END/START` 与配置左右 margin，另加 `translationX = dp(distance.d-distance.c)`；隐藏头像相关路径才用 main Rect 修正 margin。见 F 有限反编译（本机证据 R16）。本次可采用其“纵横分轴”的结构依据，不能将普通/隐藏头像的历史行为或 padding 调整整体迁移。

`b02(j=0)` 是 `bubble_right` 模式，公式也不同：先对单个 anchor Rect 转父坐标；对方的理想标签左边为 `R.right+dp(4)`，自己的理想左边为 `R.left-dp(4)-labelMeasuredWidth`，再加 `dp(distance.d-distance.c)` 并 clamp 到父 padded 范围。该 `4dp` 是气泡旁间隔，不能拿来补消息底部模式。

X 的评分细节（用于说明参考结构，不建议无审查照搬）：宽、高分别优先实际尺寸，再 measured，再正 layoutParam；各截顶 `dp(420)` 后相加；TextView `+80`，ViewGroup `+min(childCount,8)*20`，width 为 WRAP_CONTENT/MATCH_PARENT `+40`，contentDescription 含 avatar `-600`，宽高均在 `1..dp(72)` 再 `-500`。X 的 predicate 排除 nativeTime、holder root、clickArea、GONE、parent 之外的 view。零尺寸与小媒体因此可能没有正分候选，这也是参考的适用边界。

## 最小结构与几何要求

最小必要改动是显式传递两个概念：`verticalContent: List<View>` 与 `horizontalReference`（单个 view，或可证明来源的同父坐标边缘；用等价命名的结构也可）。纵向继续完整分支/引用底界；横向不再用该列表的最外边。该拆分解决候选干扰与引用底界耦合，本身不消除文字 tail 与 tight media 的 reference 差异。

水平选择应由真实 holder/XML 合同决定：可靠 `getMainContainerView()` 是首选 seed；若它本身是整块消息外壳且符合既有 reference 语义就保留。若 seed 是图片、标题或缩略图内层，应在可证实的消息宽容器范围内找到整块外壳，遇到近整行 wrapper 前停止。可用的 clickArea 也可能正是消息外壳，但不可只根据字段名称、存在 background 或 directChild 直接认定。

主内容方法、点击区域、头像标准列与 directBranch 的选择边界如下：

- 主内容方法有明确语义，但真实实现可能返回内层图片，因此是优先 seed 而非无条件正确的最终外壳。
- clickArea 既可能包整卡，又可能仅为整行触摸范围；须有同根关系、可见性与实际布局证据。
- directBranch 可代表全宽 LinearLayout，主要适合 BELOW；不能统一作为横向输入。
- 头像列定义行内统一 x；本次普通 text/music 的宿主层级已支持以实际 mask 交界作共同 text-compatible reference。它不等于每个可见主体边，也不需要恢复历史头像 padding。对隐藏、零宽、脱离本行或不同 MVVM wrapper 的头像，不能无条件沿用该列，须验证或安全回退。
- `background != null` 无法证明它画到 View 外缘；透明 drawable、九宫格透明边、自绘、内层圆角 background 都可能存在。参考 APK 没有提供通用的 background/arrow 识别器。不要把所有类型固定挪几 dp，也不要对所有 main 统一减 padding。

当前坐标与限宽结构可以保留。采用列交界时，将下面的 `anchorRect.right/left` 分别替换为同父坐标下的消息列交界。mask 若是标签父容器之外的兄弟，不能对它直接调用该 parent 的 descendant 转换；需在已验证共同 row root 下转换双方，再投影到插入 parent 的坐标，或选择同时包住两者的合法插入父层。严格核对其仍属于同次绑定的行。

把选定 reference 转入 **标签插入 parent** 后，全部计算使用同一套物理坐标：

```text
innerLeft  = parent.paddingLeft
innerRight = parent.width - parent.paddingRight
alignRight = isSelf XOR (parent.layoutDirection == RTL)

edgeRight = anchorRect.right - marginRight  // alignRight
edgeLeft  = anchorRect.left  + marginLeft   // !alignRight

availableRight = edgeRight - innerLeft - max(marginLeft,0)
availableLeft  = innerRight - edgeLeft - max(marginRight,0)
label.measure(AT_MOST(max(1, available)), UNSPECIFIED)
labelLeft = alignRight ? edgeRight-label.measuredWidth : edgeLeft

leftMargin  = labelLeft - parent.paddingLeft
rightMargin = parent.width - parent.paddingRight - (labelLeft+label.measuredWidth)
```

保留现有 parent 范围 clamp 与配置 margin 语义即可。`measuredWidth` 计整个标签，包括左右 `4dp` padding；因此背景边的对齐不应再减标签 padding。祖先 padding 已体现在已布局的 child 位置里，转过的 Rect 不能再重复加祖先 padding。parent padding 仅在将绝对位置换成 LayoutParams inset 时扣除一次。

垂直与水平观察路径也应分开：若中间 wrapper 移动，但 main 的本地 bounds 与 directBranch 的 bounds 都未变，main 在 parent 中的坐标仍会变。当前只观察 parent、原字段 view 与 directBranch 会漏这种变化；需要观察有效 horizontalAnchor 到 parent 的中间祖先，或有等价的受控重算机制。所有延迟回调仍须经过现有 bind token、同根、可见性检查。

## 当前回归遗漏与修复审查清单

审查开始时 [MessageBottomRegression.kt](<../scripts/tests/wx309_message_time/MessageBottomRegression.kt#L23>) 直接把构造 view 列表传给 Layout，没有执行真实 holder helper。`received/sent` 用例仅一层 content，`long label` 也只检查参数；因此它不能证明实际 text/image/music 的 anchor 选择一致。

[测试运行器模型](<../scripts/run_wx309_message_time_tests.py#L95>) 的 Rect 转换仅加 left/top，没有 scroll/transform；TextView 测量是 `min(intrinsicWidth,maxWidth,specSize)`，不含 padding；RelativeLayout/LinearLayout 不真正按参数布局子 view。旧用例证明的是生产 helper 产生的 LayoutParams，不是最终 label/background 的可见边。主代理已表示会独立补模型与红测；本审查不代写测试。

应覆盖的失败案例：

1. 相同外壳边、内层分别有 `0/4/8dp` 不对称留白的文本/图/卡片：标签整个背景边应一致，glyph 位置可不同。
2. main 为消息宽 clickArea，而 directBranch 是 MATCH_PARENT 行 wrapper：横向不得升到整行边。
3. main 为内层图片，外层皮肤/clip 容器更宽：需要按宿主合同选择正确外壳，不能因为 main 已存在就忽略。
4. 主背景与无关辅助字段在水平方向不同、辅助字段显隐变化：不得改变横向边；低处引用仍应决定纵向底部。
5. 自己/对方 × LTR/RTL × 不对称左右 margin × 非零 parent padding × 多层 ancestor 位移；断言最终 label.left/right，而非仅 margin。
6. 长模板宽于行、宽于短气泡；限宽后对齐侧 edge 保持，左右 padding 已包含在实际测量中；真实 TextView 单行/省略号行为仍需 Android 验证。
7. main 初始零尺寸、父树里隐藏旧 view、main 祖先 GONE/INVISIBLE、异步媒体换尺寸、头像隐藏、payload 复用；不得先以内部标题落位再跳到背景，旧回调不得修复另一条消息。
8. 中间祖先移动而 main 本地 bounds 与最外 branch 均不变；新水平坐标应被重算。
9. drawable 的内容 padding 与透明/箭头 inset 不相等；不能以扣 `view.paddingRight` 代替真实背景外缘。原本正确文本的 edge 必须保留。
10. 使用用户现有非默认左 `4dp`/右 `6dp`；文字外框包含 tail、媒体外框紧贴主体，即使候选列表各只有一项，也必须检验最终视觉 reference。统一换成 body 边再减原 margin 会令原本文字回退；从 margin 本身计算反向补偿则会让设置失效，两者都需防止。

本次只做源码、APK 指令及显式模型审查，没有运行 Gradle、签名、联网、微信/ART 或读取用户数据。真实 8.0.78/80 holder/XML 家族由另一代理独立核对；本审查给出的容器选择条件需与其证据合并，不能把参考 APK 的方法名或这份结构建议当成跨版本设备验证。

## 最终生产 diff 复核

已按主代理冻结的当前差异只读复核 [MessageDetailsLayout.kt](../app/src/main/java/dev/yoo/hooks/items/yooextra/MessageDetailsLayout.kt) 与 [YooExtraFeature.kt](../app/src/main/java/dev/yoo/hooks/items/yooextra/YooExtraFeature.kt)，并核对 [回归模型](../scripts/run_wx309_message_time_tests.py) 与 [新增用例](../scripts/tests/wx309_message_time/MessageBottomRegression.kt) 的差异。结论：未发现剩余明确阻断，可进入主代理的最终 ABI 检查与构建；此结论不代替该检查或设备运行结果。

- 生产已显式传递完整 vertical content、单 horizontal main 和可选 column；纵向保持最低完整分支，横向取有效列交界并保留用户物理左右设置。
- column 必须正宽高、祖先可见、在同一插入 parent 内；最低共同祖先下的 main/mask 分支须分离、方向吻合且垂直重叠。列失效时回到单 main，不再 union 辅助字段的水平边。
- 坐标转换、parent padding扣除、标签包含自身 padding 的整体测量、有限预绘制重试、全祖先 layout观察与解绑清理符合前述方案。没有恢复头像 padding补偿，也没有引入消息类型 tail常量。
- 首次复核发现的两处缺口已回读确认修正：候选评分前过滤整条祖先链的 VISIBLE；clickArea 恢复完整 hasMessageSizedBounds 验收，零尺寸 clickArea 不再绕过判定后被长期当作整行 main。明确非 clickArea 主内容的零尺寸仍由 Layout 等待。
- 新模型会把 LayoutParams 应用为 label真实 bounds，并把标签 padding纳入测量；新增结构变体、非对称4/6、RTL、原生间距、辅助字段、祖先移动与隐藏/零尺寸回退均直接检查 label.left/right。15个消息名称仍是合成结构 fixture，不等于15种真实微信运行测试。

本代理没有重复运行主代理正在执行的完整测试/ABI或构建。已执行 git diff --check，无空白错误；git status/diff --stat 中生产与测试改动均属主代理，本代理仍仅修改本文及独占研究目录。

## 本机取证索引

以下是审查工作区中的只读输入/有限输出路径，不随源码包复制。正文已保留关键 SHA-256、公式、尺寸与 PC，源码包阅读无需这些本机文件；索引保留给本机复核。路径相对审查工作区 `E:\deepseek\Wx-enh`。

```text
R1: .dev-tools/research/wx311-types/backgrounds-78.txt#L74
R2: .dev-tools/research/wx311-types/backgrounds-80.txt#L74
R3: .dev-tools/research/wx311-types/row-layouts-78.txt#L2525
R4: .dev-tools/research/wx311-types/row-layouts-78.txt#L2983
R5: .dev-tools/research/wx311-types/row-layouts-80.txt#L3013
R6: .dev-tools/research/wx311-types/key-facts.txt#L32
R7: .dev-tools/research/wx311-types/key-facts.txt#L89
R8: .dev-tools/research/wx311-types/resources-78.json#L682
R9: .dev-tools/research/wx311-types/row-layouts-78.txt#L1459
R10: .dev-tools/research/wx311-types/resources-78.json#L9819
R11: .dev-tools/research/wx311-types/types-78.json#L1844
R12: Hchat_6.2.2.apk
R13: .dev-tools/research/wx311-alignment/alignment_reference.py
R14: .dev-tools/research/wx311-alignment/reference-horizontal-opcodes.txt
R15: .dev-tools/research/wx308/message-time-622-decompiled/b02.java#L103
R16: .dev-tools/research/wx308/message-time-622-decompiled/x02.java#L2195
```
