# 3.1.1 消息时间横向基准：微信 8.0.78 / 8.0.80 静态证据

本文记录只读 APK 结构取证。结论是：`getMainContainerView()`、`clickArea`、holder 的其它 View 字段并没有跨类型统一的横向语义；标准聊天行中可共用的基准是**原生头像 MaskLayout 与消息内容列的交界**。保持现有文字定位和用户左右边距时，应在该交界的实时坐标上应用配置。纵向仍需覆盖完整内容及引用、附属卡片，不能把横向单锚点等同于纵向只看一个 View。

本轮没有打开微信、设备、数据库或聊天，没有执行 APK 类，没有把用户截图、聊天文字、个人 ID 或头像写入证据。这里的布局推导不是手机行为验收；隐藏头像、灰度动态布局和未闭合的具体子类型均保留边界。

## 样本、基线和方法

- 源码读取基线：`5a6ebe1b25129d6bc686df0980aab6065d85181e`，3.1.0 / Code49，开始时工作树干净。
- 微信 8.0.78 APK SHA-256：`41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba`。
- 微信 8.0.80 APK SHA-256：`024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152`。
- 两份 APK 均以只读方式读取并重新核对哈希；没有修改输入目录或输入 APK。
- DEX 使用项目既有的[只读指令边界解析器](../scripts/apk_evidence/dex.py)，只解析类声明、方法、字段、常量和指令；资源使用本机 `aapt2 dump resources` 与独立二进制 XML / PNG metadata 解析。没有运行 Gradle、下载、签名或 GitHub 操作。
- 指定的本轮范围是 78 / 80；其它微信版本没有在本轮重新验证。

最终有限结构证据：78 JSON（本机取证路径`../../.dev-tools/research/wx311-types/wx311-types-78-evidence.json`，不随源码包附带）、80 JSON（本机取证路径`../../.dev-tools/research/wx311-types/wx311-types-80-evidence.json`，不随源码包附带）。每版记录所有 32 个实际 `getMainContainerView()` 声明（包含基类）、82 / 83 个 holder 声明、139 个实际构造 holder 的方法，以及相关行布局与 include 链（227 / 229 个资源文件，包含内部组件，数量不等于消息类型数）。方法记录含 DEX 文件、`code_off`、指令区 SHA-256、指令 PC；XML 记录打包文件 SHA-256 与 chunk offset。完整 APK 字符串或聊天数据不属于这些最终结构证据。

便于复核的摘要：关键签名与资源事实（本机取证路径`../../.dev-tools/research/wx311-types/key-facts.txt`，不随源码包附带）、78 holder 覆盖清单（本机取证路径`../../.dev-tools/research/wx311-types/coverage-78.txt`，不随源码包附带）、80 holder 覆盖清单（本机取证路径`../../.dev-tools/research/wx311-types/coverage-80.txt`，不随源码包附带）、78 XML 骨架（本机取证路径`../../.dev-tools/research/wx311-types/row-layouts-78.txt`，不随源码包附带）、80 XML 骨架（本机取证路径`../../.dev-tools/research/wx311-types/row-layouts-80.txt`，不随源码包附带）。混淆名仅作为这两份 APK 中已证对象的定位证据，不建议把覆盖清单直接转为运行时类型枚举。

## 基类合同与主容器差异

两版 holder 基类都是 `Lcom/tencent/mm/ui/chatting/viewitems/h0;`。其 `getMainContainerView()Landroid/view/View;` 只有两条指令：`iget-object clickArea`，随后 `return-object`。`create(View)` 中真实赋值如下；资源 entry 名同名不表示资源整数跨版本稳定。

| 字段 | 8.0.78 资源 ID | 8.0.80 资源 ID | 直接用途 |
|---|---|---|---|
| `timeTV` | `0x7f0a10b0`，`id/br1` | `0x7f0a10b2`，`id/br1` | 原生时间 TextView |
| `avatarIV` | `0x7f0a0f5c`，`id/bk1` | `0x7f0a0f63`，`id/bk1` | 头像 ImageView |
| `avatarMask` | `0x7f0a0f5f`，`id/bk4` | `0x7f0a0f66`，`id/bk4` | 头像外部 MaskLayout |
| 默认 `clickArea` | `0x7f0a0f6d`，`id/bkg` | `0x7f0a0f74`，`id/bkg` | 各类可覆盖、可不存在的点击 View |

实际返回对象至少有这些不同层级：

- 普通文本：78 `to` / 80 `yo` 返回 `MMNeat7extView` 字段 `b`，对应 `id/bkl`，其背景本身包含气泡箭头。
- 图片：78 `kn5/m7` / 80 `ao5/n7` 返回 `ChattingImgMvvmView.getMainContentIv()`，继续取得内部 ImageView。它不是整行，也不是包含来源标识的外层列。
- 语音：78 `mq` / 80 `rq` 返回 `FrameLayout` 字段 `o`。不能将其同文本的 View padding 解释为同一个视觉矩形。
- 大表情：78 `kn5/c7` / 80 `ao5/d7` 返回 `ChattingEmojiMvvmView`；另一 appmsg 表情家族返回 `RTChattingEmojiView`。
- 引用消息：78 `kb` / 80 `lb` 的 main 返回主 `MMNeat7extView`，但 `clickArea` 在初始化中另赋 `id/lgx`；引用及附属内容不能因 main 已命中而丢掉纵向边界。
- 音乐卡片：78 `bf` / 80 `cf` 继承基类 main，但初始化在 PC `0x0f` 把 `clickArea` 改成 `id/bpl`，即 `RoundCornerRelativeLayout` 圆角卡片外框。内部 `RelativeLayout` 是 `id/bpm`，不是本次赋给 `clickArea` 的对象。
- 券卡家族：实际存在返回 `convertView` 的 override；另有 5 个返回 `null` 的 override。这直接否定“方法存在就一定返回消息大小容器”的前提。

默认 `clickArea=id/bkg` 在普通文本和主图行 XML 中可以不存在。因此“总优先 clickArea”不能单独统一文本、主图和音乐；“把 main 一律升到 timeTV 父层的直接孩子”也不可行。实际反例是 78 `layout/vs`：行根 → `LinearLayout id/bjy width=match_parent` → 定宽 `clickArea id/bkg`。直接分支是整列宽，卡片本体不是。

## 文字、图片、音乐的真实布局对照

以下是原生行结构的横向骨架；省略的控件包括昵称、发送状态、进度及来源标识。`style/ek` 的实际属性是水平 `LinearLayout`、宽度 `match_parent`、高度 `wrap_content`、`paddingStart=paddingEnd=6dp`。`style/el` / `style/em` 没有左右 padding：二者均 top / bottom margin 为 6dp；`el` 另有 `layout_marginEnd=6dp`，`em` 另有 `layout_marginStart=6dp`。这些是内容列远离头像一侧的 margin。

| 家族 / 方向 | 8.0.78 行资源 | 8.0.80 行资源 | 靠头像一侧的真实结构 |
|---|---|---|---|
| 普通文字接收 | `layout/ul` / `r/p/ul.xml` | 同 entry / 同打包路径 | 行先放 `include tx` 头像，再放 `style/el` 文本列；`id/bkl` 的左外边与 mask 右外边相接 |
| 普通文字发出 | `layout/w7` / `r/p/w7.xml` | 同 entry / 同打包路径 | 行最后放 `include tz` 头像；`style/em` 文本列靠右的主文本外边与 mask 左外边相接 |
| 图片接收 | `layout/e22` / `r/p/e22.xml` | `layout/e24` / `r/p/e24.xml` | wrap_content 内容列内，`ChattingImgMvvmView` 自带 `layout_marginLeft=5dp` |
| 图片发出 | `layout/e2h` / `r/p/e2h.xml` | `layout/e2k` / `r/p/e2k.xml` | 主图所在内层横排有 `layout_marginRight=5dp`；main 又下钻到内部 ImageView |
| 音乐接收 | `layout/vi` / `r/p/vi.xml` | 同 entry / 同打包路径 | 行头像后面的内容列内，包裹圆角卡片的垂直容器有 `layout_marginStart=@dimen/bn=6dp` |
| 音乐发出 | `layout/x3` / `r/p/x3.xml` | 同 entry / 同打包路径 | `id/bjy` 内容分支内，圆角卡片 wrapper 有 `layout_marginEnd=@dimen/bn=6dp`；卡片本体定宽 |

这些 XML 说明，文本 main 外框、图片内部 View、音乐紧框卡片即使处在同一原生内容列，靠头像侧也有不同的内部起止位置。横向 union 多个 holder 字段会进一步受昵称、来源、包裹层、引用与内部 padding 影响；它是结构不稳定来源，不能单凭源码把它认定为截图的唯一成因。

头像也有两种边界。两版 `layout/tx` / `layout/tz` 的根节点都是 `MaskLayout id/bk4`，`style/eg` / `style/eh` 为 52×52dp（`dimen/a2=52dp`）；内部 `ChattingAvatarImageView id/bk1` 的 `style/ef` / `style/ej` 同为 52×52dp，但**自身 `padding=6dp`**。因此共同列边界应取 mask 的 View 外框，不能取头像可见像素边或 `avatarIV` 减去 padding 后的内容框。当前 XML 中二者布局外框相同，不应把这点推广成任意运行期祖先层级都相同。

### 文字箭头与用户非零边距

本轮还直接检查了文字背景的打包资源与 PNG alpha / `npTc`，用于解释同样左右配置在紧框卡片上为何看起来不同；最终建议不依赖资源整数、固定 5dp 或背景补偿。

| 背景 | 8.0.78 ID | 8.0.80 ID | 实际图片与静态几何 |
|---|---|---|---|
| 接收文字 `drawable/mh` | `0x7f0804b5` | `0x7f0804ba` | selector → `bzp.9.png`，xxhdpi 142×120；body 直边 x=15，箭头可到 x=0 |
| 发出文字 `drawable/o_` | `0x7f08053c` | `0x7f080542` | selector → `bzu.9.png`，同尺寸；body 直边右缘 exclusive x=127，箭头可到 exclusive x=142 |

两版 day / night 均同形。两侧差 15 原图 px，在 xxhdpi 为 5dp。`npTc` padding 分别是接收 `[51,36,24,24]`、发出 `[36,51,24,24]`，顺序为 left/right/top/bottom，数值单位是原图 px。PNG 的 padding / div 数值按其序列化大端解释；不能把 offsets 的字节序套到这些数值。

这使“非零左右配置恰好把文字时间背景移到气泡矩形主体附近，而紧框媒体/卡片继续按同样配置内缩”的解释有了宿主结构依据。5dp 箭头与音乐布局 6dp margin 是两个独立事实，不能把用户的 6dp 配置改名为箭头宽度。任意 `View.padding` 内容框也不是气泡矩形主体；文本内距还包含 12 / 17dp 的排版空间。另已读到 `mi` / `ob` 卡片 selector 的 NinePatch 也带箭头，但 padding 对称为 1px，故不能把任意背景的 padding 不对称差当作通用光学边界。

PNG 哈希、alpha 行区间、state selector 与夜间配置保留在78 背景证据（本机取证路径`../../.dev-tools/research/wx311-types/backgrounds-78.json`，不随源码包附带）、80 背景证据（本机取证路径`../../.dev-tools/research/wx311-types/backgrounds-80.json`，不随源码包附带）。未复制用户图片或截图。

## 共用横向基准建议与降级边界

在真实行中，从已证的 `avatarMask`（必要时由已证 `avatarIV` 找到包含它的头像分支）与主内容寻找共同的原生消息行，确认它们属于不同的头像/内容分支，使用实测布局坐标：

- 发出消息：取头像 mask 的**左外边**作为标准消息列靠头像的边；接收消息取 mask 的**右外边**。RTL 时按物理发送侧与实际布局方向处理，不能只把“发出”写死成绝对右边。
- 将该边转换到时间标签所在父容器坐标，再应用用户已保存的 left / right。用户左右参数不被清零、忽略或替换成某个补偿常量。
- 垂直下方锚点仍由完整可见内容的 branch / 引用 / 附属卡片确定；横向列边不代表可以删掉这些纵向参与者。
- 确认 mask / 所选头像分支在当前行内、有正测量尺寸、内容位于其正确一侧，避免取得行外头像或整个聊天列表。普通 XML 的上述等式不为任意主题、折叠布局、宽度为零的槽位或外部模块改动提供保证。
- `GONE`、零宽、失去共同布局行、跨父层级能力无法证实时，退回单一有效主内容锚点。不要退回所有 holder 字段的横向 union，也不要把整行宽 direct branch 当作内容。
- 头像隐藏的真实运行期行为本轮未证明。若 `INVISIBLE` 且仍保留正尺寸，也只能按当前结构与测量能力判断；不能声明所有隐藏头像模式已可用。零宽占位不应在无证据下继续充当标准列边。
- 系统提示、通话/状态行继续服从现有[显示排除规则](../app/src/main/java/dev/yoo/hooks/items/yooextra/MessageDetailsVisibility.kt)，不因发现 holder 或 main 而恢复显示。

这一方案的依据是实际行列关系，不是按音乐或图片类型补几个 dp。它能避免文本 arrow outer、媒体 tight rect、卡片 wrapper padding 三种语义混用；具体实现与测试由生产修改部分另行记录。

## 容器家族覆盖与缺项

“已覆盖”指两份指定 APK 中已读到所列 holder / getter / 工厂 / XML 关系，不表示所有消息数据变体或手机行为均已验证。下面相同名称的布局资源也逐版读取；绝不把 78 的整数资源 ID 复制成 80 合同。

| 家族 | 8.0.78 / 8.0.80 已证结构 | 覆盖与限制 |
|---|---|---|
| 普通文字 | `to` / `yo` main=MMNeat7extView；`ul,w7`，另保留相关文字布局分支 | 双方向共同列直接闭合；旧文字 `n5/o5`、`vt/xc` 也保留 |
| appmsg 文字、接龙 | `ae/be`、`ba/ca` 分别有实际 main override；`vg/x1`、`v9/wt` | 文字主 View 与来源/附属 View 不同层级，禁止横向字段 union |
| 主图片 | `kn5/m7` / `ao5/n7` main 下钻 ImageView；78 `e22/e2h`，80 `e24/e2k` | 双方向行与 5dp 内层 margin 直接闭合；来源标识应只参与完整高度 |
| appmsg 图片 | `va/wa` 继承 clickArea；`v_/wu` | 与主图片不是相同 holder / getter 家族 |
| 语音 | `mq/rq` main=FrameLayout `o`；`vv/xe` | 主语音与译文/来源可为多分支，纵向需保留完整内容 |
| 视频 | `kn5/fb` / `ao5/zb` 持有 ChattingVideoMvvmView；78 `e23/e2i`，80 `e25/e2l` | 主容器走基类 clickArea 家族；不能套图片的内部 getter |
| 大表情 | `kn5/c7` / `ao5/d7` main=ChattingEmojiMvvmView；78 `e21/e2g`，80 `e23/e2j` | 原生 row 有头像列；appmsg 表情另为 `s6/t6` → RTChattingEmojiView、`ut/wd` |
| 骰子 / 猜拳 | 已读 emoji 组件及 ChattingEmojiView 构造中的 `setGameUseCover` 支持 | 未在本轮独立闭合每种游戏消息到 holder 的全部路由及结果/动画状态，不能称这两个子类型手机验收通过 |
| 引用 / 回复 | `kb/lb` main 是主文本，clickArea 另设 `id/lgx`；`vc/wx` | 引用/译文等不能因 main 命中而丢掉纵向 branch |
| 文件 | `kn5/i1` / `ao5/j1` 为 ChattingFileMvvmView；`kn5/c3` / `ao5/d3` 为 ChattingNewFileMvvmView | 两个实际并存家族及双方向 XML 均保留；View 自有 5dp padding 与 row 列边不同 |
| 链接及通用 appmsg | `w1/x1`，基类 clickArea；78 `e1z/e2e`，80 `e21/e2h` | 通用 appmsg 容器已闭合；其中每一种 appmsg subtype 的数据分派、灰度皮肤没有逐项宣称已验 |
| 音乐 | `bf/cf`；clickArea 重设为圆角 `id/bpl`；`vi/x3` | 真正 tight card，wrapper start/end margin 6dp；不是标准带尾文本气泡 |
| 定位 | ChattingLocationCardMvvmView 的真实 `c(Context)` inflate 方法及布局已保留；另 `gb/hb` 为位置共享 `vb/ww` | 位置共享双向行闭合；独立定位组件到全部 generic MVVM holder 路由未在本轮全部闭合 |
| 名片 | ChattingContactCardMvvmView 的真实组件方法已保留；OpenIM 客服名片 `cn/hn`、`vq/x_` 已闭合 | 普通/企业等全部名片变体的 generic MVVM 路由不应由类名猜测；无闭合分支保持缺项 |
| 红包 | `b4/c4` 真实 C2C origin 字符串、main override、`uo/w_`；另 C2CNew `w4/x4`、`uq/wb` | 包含不同卡片容器家族；红包样式/领取状态全部手机行为未验证 |
| 转账 / 亲属卡 | `id/jd` 的 Remittance origin、`vf/x0`；HoneyPay `n4/o4`、`up/wa` | 继承 clickArea，不等于文字 main 层级；服务端状态与全部卡片变体未验证 |
| 视频号/直播/订单等 | FinderFeed、FinderLiveFeed、FinderOrder、LiveTheme、ShareLive 等实际工厂和 getter 已保留 | 大量使用同一头像/内容列或内部卡片；FinderProduct getter 已读，但工厂到行资源未闭合，明确缺项 |
| 动态小程序、客服卡、通知模板 | `xf/yf` 的 WxaDynamic、DyeingTemplate、Biz、Ecs 等实际声明与工厂保留 | 个别是特殊宽行、模板或动态内容；只按运行时结构能力选择列，不强行恢复系统提示 |
| 无法确定语义的其它 holder | 已保存全部 82/83 个实际 holder 的父类、getter 来源、赋值 PC 与布局关系 | 不根据混淆名为它们编造消息类型；完整清单用于覆盖审查，不转为臆测类型表 |

## 直接签名、偏移与哈希

`code_sha256` 的范围是 DEX `code_item` 的指令区字节，不包含整个 APK；`code_off` 是对应 DEX 内绝对偏移。下表方法均为 `getMainContainerView()Landroid/view/View;`，类名必须与版本成对使用。完整签名和指令见关键事实（本机取证路径`../../.dev-tools/research/wx311-types/key-facts.txt`，不随源码包附带）及两份最终 JSON。

| 版本 / 类 | DEX | code_off | 指令区 SHA-256 |
|---|---|---|---|
| 78 `viewitems/h0` | classes11.dex | `0x4856d0` | `0ae3e4a75deeb1b7513276b1260c63ecfe2104780bb0b2857faad0415bf4fdc5` |
| 80 `viewitems/h0` | classes11.dex | `0x42ad40` | `3a5f46abbd76c6630f261a97b1f6c877201955e0af1552dfe804c0507b80c2b7` |
| 78 `viewitems/to` | classes12.dex | `0x4d28e4` | `c23207a176088e8f12d14cf940cde5f1ffee8879c9b19b62e0d591e8ba7e860f` |
| 80 `viewitems/yo` | classes11.dex | `0x48c840` | `f0806e13bf1f12dcd583e8e30b64d32fe70fc889e78c6eefddd65cf982821841` |
| 78 `kn5/m7` | classes12.dex | `0x6a6704` | `80a474807e5f7c574cf09899c4a72f5cb06a9f65d380a2a066b9c157eb046560` |
| 80 `ao5/n7` | classes11.dex | `0x1df648` | `d1aa9d3a1330e61e14e4be021f670307453051364f2d17edb2e13873eede5477` |
| 78 `viewitems/mq` | classes12.dex | `0x4a978c` | `259d46f7b21ee82f80a14bdd0b9a50db13dbc61b0ebbcce375509045293963e7` |
| 80 `viewitems/rq` | classes11.dex | `0x46f290` | `ca6985323911fd9983cf8d964eab69cbadc1bacba205c4540a0098ae60a5d8d9` |
| 78 `kn5/c7` | classes12.dex | `0x699994` | `ca0d1c23f2a9a5ca6568c433d138d3d8dbba55e2d5fbffc254adac95fc623978` |
| 80 `ao5/d7` | classes11.dex | `0x1d26ec` | `bebf3e9d77273d215fdf4865d1d81a802256f278b50df2b088fcb607aa0927d9` |

基类 `create(Landroid/view/View;)V`：78 为 classes11.dex `0x485788` / `b585e1c85acc2abc83da6983d13b1df20a356138756dca28d60caf57be0dd2f2`，80 为 classes11.dex `0x42adf8` / `badc26106a58936cb36810466ecdd5056f25f6df517032814b1bd4b15497863e`。其 avatarMask 赋值 PC 都是 `0x3e`。

音乐 `a(Landroid/view/View;Z)Lcom/tencent/mm/ui/chatting/viewitems/h0;`：78 `bf` 在 classes12.dex `0x47e050` / `a54fd177c3e4b34414066f744f33d6e353ea40aa08d227bdbcd4906d2dff9826`；80 `cf` 在 classes11.dex `0x4172c4` / `5fc524db1be052481d72fdefa9ed8a78d7286ad7c8923f277f49ae8b185c3bca`。两版 PC `0x0f` 的 iput-object 直接证明 clickArea 重设为圆角外框。

本轮仅取证并保存本文，不修改生产或测试实现。静态结论、生产实现检查、合成布局验证和真实手机验收应分别报告；尤其不能把上表覆盖数量写成“所有类型手机验证通过”。
