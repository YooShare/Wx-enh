# 微信「客服消息」候选列表静态证据（8.0.78 / 8.0.80）

本记录支撑共用发送对象选择器追加原生客服子会话。结论来自用户指定的两个真实 APK，只做静态读取，没有读取设备、聊天数据库、账号资料、凭据或用户截图中的个人信息，没有运行 APK 类或访问其中的网络地址。列表接入与消息送达是两项验证；本记录不将候选可见、勾选或保存等同于发送验收。

## 输入与方法

| 微信 | versionCode | APK SHA-256 |
| --- | --- | --- |
| 8.0.78 | 3180 | `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba` |
| 8.0.80 | 3220 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` |

包名均为 `com.tencent.mm`。APK 字节哈希由 Python 只读核验；版本来自本机缓存 aapt2 的 `dump badging`。aapt2 报出的 SVG 资源引用警告不影响上述包元数据读取。字节码使用项目 [DEX 解析器](../scripts/apk_evidence/dex.py) 的指令边界、code_item offset 和原始 insns 哈希校验；JADX 1.5.5 只对指定 DEX 中的目标类/方法反编译，反编译控制流与原始指令交叉核对。DexClub 在本会话没有可调用入口，已按本轮授权使用缓存工具。

临时静态研究保存在仓库外独占目录。可复核的精简机器索引为 selected-evidence.json（本机取证路径`../../.dev-tools/research/kefu-test-host/selected-evidence.json`，不随源码包附带），包含 DEX 哈希、每条原始指令、方法 offset 与 insns SHA-256；selected-pcs.txt（本机取证路径`../../.dev-tools/research/kefu-test-host/selected-pcs.txt`，不随源码包附带） 提供关键 PC。PC 单位是 16 位 DEX code unit，从 `insns[0]` 计数；指令的 DEX 文件偏移为 `code_off + 16 + PC * 2`。没有横向检查其它微信版本，不外推为全版本支持。

## 原生页面、会话与标识

两个版本的原生聚合页面都是：

- `com.tencent.mm.ui.conversation.OpenImKefuServiceConversationUI`。
- 内部列表 Fragment：`OpenImKefuServiceConversationUI$OpenImKefuServiceConversationFmUI`。
- 8.0.78 适配器：`com.tencent.mm.ui.conversation.o8`；8.0.80：`com.tencent.mm.ui.conversation.w8`。

列表 Fragment 从 Intent 的 `Contact_User` 取得父会话，交给适配器；适配器 `q()` 均在 PC 15 调用原生会话存储 `s(6, null, parentUsername, -1)`。客服会话逻辑另有独立的 `d()` 方法以字面量 `opencustomerservicemsg` 在 PC 17/19 调用同一查询，因此父聚合名有原生调用链证据。

- 聚合入口 username：`opencustomerservicemsg`。它表示文件夹入口，不是发送 talker。
- 真实客服子会话：用户名以 **`@kefu.openim`** 结尾。78 的 `com.tencent.mm.storage.y3.s4(String)`、80 的 `com.tencent.mm.storage.z3.p4(String)` 均为 `username != null && username.endsWith("@kefu.openim")`，字符串在 PC 2。
- 普通企业微信 `@openim`、小程序客服聚合 `appbrandcustomerservicemsg`、公众号以及昵称中包含「客服」都不是此集合的判据。不能按显示名或可见标题推测客服身份。
- 模块可以比原生后缀判断更严格，要求 `@kefu.openim` 前存在非空本地部分，并显式排除聚合名。保存与发送参数应保留真实子会话 username，不能把模块分组标识或聚合名写入目标配置。

## 原生查询：主库 rconversation 的当前子会话

78 为 `com.tencent.mm.storage.l4.s(int,List,String,int)`；80 为 `com.tencent.mm.storage.m4.s(int,List,String,int)`。两者先构造 `parentRef` 条件，再调用联系人过滤器 `a(false,6)`，最后排序。过滤器 case 6 返回由 `m("rconversation.username", new String[]{"@kefu.openim"}, empty)` 生成的后缀条件。

将原生字符串拼接正规化后的查询是：

```sql
SELECT *
FROM rconversation
WHERE parentRef = 'opencustomerservicemsg'
  AND (1 != 1 OR rconversation.username LIKE '%@kefu.openim')
ORDER BY flag DESC, conversationTime DESC;
```

关键 PC：

| 环节 | 78 | 80 |
| --- | --- | --- |
| 会话查询起始字符串 | l4.s PC 2 | m4.s PC 2 |
| `parentRef = '` | l4.s PC 34 | m4.s PC 33 |
| `a(false, filterType)` 调用 | l4.s PC 51 | m4.s PC 51 |
| filter 静态初始化的 `@kefu.openim` | b41.d2.<clinit> PC 191 | w41.e2.<clinit> PC 191 |
| `LIKE '%@kefu.openim'` | b41.d2.m PC 234 | w41.e2.m PC 234 |
| 读取父名 `opencustomerservicemsg` | k81.a1.d PC 17 | f91.a1.d PC 17 |

原生该查询**没有额外的 `status`、`type`、`attrflag` 或专表 `kefuType` 删除/归档过滤**；`list=null` 无额外排除名单，`limit=-1` 无数量限制。最小候选范围就是该 parentRef 下仍存在的真实客服会话行；不能只遍历全部客服联系人记录，否则会把已无会话的资料也列入。删除会话、清空 parentRef 后，记录自然不再属于该范围。本次未对设备上各种删除、归档或灰度状态做运行时验收。

模块只需投影 username 和展示字段；无需照搬原生 `SELECT *`，也无需读取 `content`、`digest` 或其它消息内容。参数绑定可用 `parentRef=? AND username LIKE ?`，再用严格后缀分类器校验最终 ID。

## 联系人资料在 OpenIMKefuContact，同一账号主库

客服独立资料表的真实名称是 **`OpenIMKefuContact`**。不是按名称猜测 `openimcontact` 或某个 Ecs 表。

- 78：`i81.l.ej()` 在 PC 20 读取 `gp0.j1.x().f`，PC 22 `new k81.r0(mainDb)`；客服存储构造将表名 `OpenIMKefuContact` 传给通用存储基类。
- 80：`d91.l.Hj()` 在 PC 20 读取 `zp0.j1.x().f`，PC 22 `new f91.r0(mainDb)`；同样的客服表名。
- Messenger Foundation 的普通联系人、会话存储也由同一个 `j1.x().f` 句柄构造。因此这是账号主库中的表，不能为它猜一个独立数据库路径。CoreStorage 同时提供 `MicroMsg.db` / `EnMicroMsg.db` 路径方法；读取器应沿现有已取得的主库 wrapper 工作，不自行打开文件。
- 78 的 `k81.r0.n1(String)`、80 的 `f91.r0.E1(String)` 真实查询均为 `SELECT *, rowid FROM OpenIMKefuContact WHERE username = ...`。

建表元数据、Cursor 读取和 ContentValues 写回三方一致：

| 字段 | 持久类型/用途 | 最小列表需要 |
| --- | --- | --- |
| `username` | TEXT PRIMARY KEY，真实客服用户名 | 是 |
| `nickname` | TEXT，客服昵称 | 是 |
| `smallHeadImg` | TEXT，小头像地址 | 是，优先 |
| `bigHeadImg` | TEXT，大头像地址 | 可作回退 |
| `type` | LONG，原生联系人状态 | 不作为此次会话列表筛选 |
| `kefuType` | INTEGER，客服业务类型 | 不作为此次会话列表筛选 |
| `nicknamePyInit` / `nicknamePyQuanPin` | TEXT，拼音资料 | 此次不需要 |
| `openImAppId` / `openImDescWordingId` | TEXT，原生组织/描述资料 | 此次不需要 |

还有来源、更新时间、票据、业务 URL、工具等原生字段；它们不参与最小名单读取，不能把名称相似当作发送所需凭据。只读取经过运行时 `PRAGMA table_info(...)` 确认存在的展示列；表或列缺失时跳过对应补充资料，不能把 SQL 失败静默当作确实无客服会话。

78 的 `im.t8.initAutoDBInfo` 在 PC 342 包含完整建表列定义，80 的 `lm.u8.initAutoDBInfo` 在 PC 349；Cursor 到字段映射在两个版本中 `nickname` 为 PC 59，`bigHeadImg` 为 PC 85，`smallHeadImg` 为 PC 111。两个版本这些列表字段及其含义一致，混淆类/存储 getter 名称发生变化。

普通联系人与头像是有证据的镜像回退：

- 78 `k81.o0.g` / 80 `f91.o0.g` 保存专表成功后，在 PC 297 将客服实体 `g0.p0()` 转为普通 Contact，再调用普通联系人存储 `s0(contact,true)`。
- `g0.p0()` 在 PC 7/12 取专表 `field_nickname` / `field_username`，写入普通 Contact；`type` 从专表传入，没有把客服强制变为普通好友。
- `o0.f` 在 PC 73/77 读取 `smallHeadImg` / `bigHeadImg`，更新原生 avatar storage；所以现有 `rcontact/img_flag` 路径可以用作资料缺失时的显示回退。

推荐以当前客服会话行作主表，`LEFT JOIN OpenIMKefuContact` 补昵称/头像，必要时再回退现有 `rcontact/img_flag`。资料记录缺失不能丢掉已证真实会话，可用其真实 ID 作最后显示回退。此处是读取器设计建议，不表示真实设备中每一行镜像一定完整。

## 文本发送路径的证据与边界

现有模块文本 API 直接构造 DexFinder 识别出的 `NetSceneSendMsg`。目标版本对应 78 的 `v51.r0` / 80 的 `q61.s0`，都有 `String,String,int,int,long,String` 和 `String,String,int,int,Object,String` 构造。

这两个版本的请求构造器都把传入目标原样设置为 message talker，写入本地消息。`doScene(...)` 都在 PC 25 使用固定 CGI 路径 `/cgi-bin/micromsg-bin/newsendmsg`，不在该方法内按 `@kefu.openim` 分派；路径仅作为 APK 字符串证据，从未访问。

78 原生新文本发送调度 `vu1.l.a(v51.r1)` 会根据 `dy1.n` 提供者的 `m(params)` 选择 sender，没有匹配时使用默认 `dy1.g`。默认 `dy1.g.k` 在 PC 28/64 调用上述两个 `NetSceneSendMsg` 构造。针对该工厂的定点检查找到的六个直接提供者，其匹配用于其它明确后缀集合，没有确认到 `@kefu.openim` 专用提供者。这个静态结果说明现有文本构造能保留客服 talker，也说明不能仅凭「构造接受 String」证明服务端可送达；此次尚未闭合客服聊天输入框到发送调度的完整调用链，也未执行真实发送。

因此本轮可将客服子会话接入共享选择器并保留真实 ID；对文本发送的准确表述是：**静态确认目标可进入现有通用请求，但客服会话中的实际发送、服务端接受及送达仍待用户设备测试**。没有证据证明必须新增专门文本发送路径，也没有证据可以声称现有路径已验收。XML/AppMsg、图片、语音、视频等发送链不在这次扩展取证范围内，不把文本构造的静态结果外推到其它消息类型。

## 方法偏移和完整 insns 哈希

下面的 offset 与 SHA-256 由所列方法的原始 DEX 自动汇总。SHA-256 覆盖 `code_item` 的 `insns` 字节区，不覆盖 try/catch/debug 元数据；APK 和 DEX 哈希另见精简机器索引。

| 版本 | DEX | 方法描述符 | code_item offset | insns SHA-256 |
| --- | --- | --- | --- | --- |
| 78 | classes8.dex | `Lb41/d2;-><clinit>()V` | `0x1fbbd0` | `f1bb667883f944b1250d9392e0799cce193d008bb70eb93c06095f912729dc31` |
| 78 | classes8.dex | `Lb41/d2;->a(ZI)Ljava/lang/String;` | `0x1faa94` | `1a3f6c80a53ddf1f42c2f42153891deae8b5e8f948de63f91bfe1fa1f6e2a30f` |
| 78 | classes8.dex | `Lb41/d2;->m(Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;)Ljava/lang/String;` | `0x1fad88` | `5a6f0f98e7aca44f8a06f5e1559d38798f62ade87bb95091a32a8b0f8c624134` |
| 78 | classes8.dex | `Lb41/d2;->r([Ljava/lang/String;)Ljava/lang/String;` | `0x1fb184` | `382ab5dfb240e334fe06e486c554e90f63b04e482fbd404b19a1797da79db125` |
| 78 | classes8.dex | `Lcom/tencent/mm/plugin/messenger/foundation/h2;->cj()Lcom/tencent/mm/storage/j4;` | `0x334f4c` | `dfe9024331c8f6034707faea232ac0492599405090045e754da35df5dd922702` |
| 78 | classes8.dex | `Lcom/tencent/mm/plugin/messenger/foundation/h2;->ej()Lcom/tencent/mm/storage/l4;` | `0x334fb4` | `0b5c6bca6f73773c38b7941a5296fc63bc115ccdbe5eb16413e66847aacaca66` |
| 78 | classes8.dex | `Lcom/tencent/mm/storage/l4;->s(ILjava/util/List;Ljava/lang/String;I)Landroid/database/Cursor;` | `0x4bb1e0` | `f646b043e7e97cdc7bbcf1a5b6bd7c2dd2ae99a451234757fb364c7e0d2037db` |
| 78 | classes8.dex | `Lcom/tencent/mm/storage/y3;->s4(Ljava/lang/String;)Z` | `0x4c22c4` | `bf32bc1e3f3cb0ee5d5eec236fb3037223e12600d15c627189cff0f0c9bff53e` |
| 78 | classes11.dex | `Lcom/tencent/mm/ui/conversation/o8;->q()V` | `0x4b3b34` | `8ff03d559d0cb07f56bd0971f03b9e1c80e1d6938ff365e55a522cb96c33e4ab` |
| 78 | classes12.dex | `Ldy1/g;->k(Lv51/r1;)Lv51/m1;` | `0x566c1c` | `f5d53577b26d35b207eed87ab771ff37c5f2b1619c705333eaeae2258fb258ee` |
| 78 | classes11.dex | `Lgp0/b0;->f()Ljava/lang/String;` | `0x5afe74` | `a893802702a0829b1d5950fcdf6bd67fbceef59cb5384e258af61ff74a1842c9` |
| 78 | classes11.dex | `Lgp0/b0;->g()Ljava/lang/String;` | `0x5afeb0` | `6c1325af39fe23697cbe312a7fe5fb7a4d56f7f7dc4b996c4b6b5e17458fea2b` |
| 78 | classes3.dex | `Li81/l;->ej()Lk81/r0;` | `0x4cc09c` | `f5d7291db8664bab1d8ba86d4bb32e58e577b90f26fd46905e558676ac9f5670` |
| 78 | classes8.dex | `Lim/t8;->convertFrom(Landroid/content/ContentValues;Z)V` | `0x5fe9f0` | `9ff6c7312dd95bd23be21152b391961b1037d5346e1f72e4a837819cb4a84465` |
| 78 | classes8.dex | `Lim/t8;->convertFrom(Landroid/database/Cursor;)V` | `0x5fedb8` | `377290c6688332c114ebdb2387502d42f07c30a5578d0dedf3fefefc2be31191` |
| 78 | classes8.dex | `Lim/t8;->convertTo()Landroid/content/ContentValues;` | `0x5fdf64` | `4a9032fa17d2686d56d033107a0dc4096849f337df2eb1aa8df7e29f2da60504` |
| 78 | classes8.dex | `Lim/t8;->initAutoDBInfo(Ljava/lang/Class;)Lqf5/e0;` | `0x5fe4a8` | `0204464912dd5d87db2872fffb25f186fff31683f0a318e3ad26e2503ebae12c` |
| 78 | classes8.dex | `Lk81/a1;->d()Lcom/tencent/mm/storage/k4;` | `0x62b1f4` | `96993d47721ca794670c41c6b0f190e1f545428aa79318af6f5a8ff03d7e9321` |
| 78 | classes8.dex | `Lk81/g0;->p0()Lcom/tencent/mm/storage/y3;` | `0x62b684` | `a7febe7aa0605d9e958dd6ec11b43fe967431d142802a6e46c5e103384e9f864` |
| 78 | classes8.dex | `Lk81/o0;->f(Lk81/g0;)V` | `0x62c518` | `0a59d9031fcd235d8ff139d5f606a6a3e72c391ec4b0c3b6fd558d37dfe3572e` |
| 78 | classes8.dex | `Lk81/o0;->g(Lk81/g0;)Z` | `0x62bd60` | `e0e89db9eb6148050cd7430a20753f513bfb86e7c5dd66fda6dfe3e41536dbce` |
| 78 | classes8.dex | `Lk81/r0;-><init>(Lqf5/k0;)V` | `0x62c9f8` | `44a508dd29366cd18f03237547e80e59ec21a14c104e8d423f7020aecddef7fd` |
| 78 | classes8.dex | `Lk81/r0;->n1(Ljava/lang/String;)Lk81/g0;` | `0x62c90c` | `d901d2a6849c7d65632487669f753bf2675c6ee27354138f4a2647247a49e197` |
| 78 | classes12.dex | `Lv51/r0;-><init>(Ljava/lang/String;Ljava/lang/String;IIJLjava/lang/String;)V` | `0x8bf758` | `bdad31400697772e2246e88aa170cb93ec89d8e548c2b5d7d593956b40286472` |
| 78 | classes12.dex | `Lv51/r0;-><init>(Ljava/lang/String;Ljava/lang/String;IILjava/lang/Object;Ljava/lang/String;)V` | `0x8bf204` | `7dab210e919d7f7fe3d94ed5e7cadd5a073c55b5afca166c4e42ff13c493ff62` |
| 78 | classes12.dex | `Lv51/r0;->doScene(Lcom/tencent/mm/network/s;Lcom/tencent/mm/modelbase/u0;)I` | `0x8bee00` | `8b4c4c2d73ab23ee9f19360f3f394b2abba246ba9a6ee4520d7cc1b40a624a69` |
| 78 | classes12.dex | `Lvu1/l;->a(Lv51/r1;)Lv51/m1;` | `0x8dea74` | `ba8fbdc2204136048739c668561030a7b29a3c638e229e46faa4cf4fcb55cbe5` |
| 80 | classes11.dex | `Lcom/tencent/mm/plugin/messenger/foundation/h2;->Fj()Lcom/tencent/mm/storage/k4;` | `0x2a0194` | `b35318ce896711efbc228c176b4080366987be3a7af3d34a406fb8f888e16928` |
| 80 | classes11.dex | `Lcom/tencent/mm/plugin/messenger/foundation/h2;->Hj()Lcom/tencent/mm/storage/m4;` | `0x2a01fc` | `9c6ca83f5bbf5a5f44b6c2b8b914b193b67f6ddd086f9df02799d49123efaa7a` |
| 80 | classes11.dex | `Lcom/tencent/mm/storage/m4;->s(ILjava/util/List;Ljava/lang/String;I)Landroid/database/Cursor;` | `0x3578ec` | `5175370da2e2bf48d2c0b85fd843be26c4e054014977166442b68bcf19df75e2` |
| 80 | classes11.dex | `Lcom/tencent/mm/storage/z3;->p4(Ljava/lang/String;)Z` | `0x3635d8` | `f74199ea6a47d8bb008dd8e847307b2ea9c2c92fda4d47e806c1fd977e214685` |
| 80 | classes11.dex | `Lcom/tencent/mm/ui/conversation/w8;->q()V` | `0x4cf190` | `4b891ae267ba87dcda2c62c07ea6a91962c5328d6325bc5d7b2c175568c5f082` |
| 80 | classes3.dex | `Ld91/l;->Hj()Lf91/r0;` | `0x3f9808` | `2a1572713f06aca56c95bc883d6e0e6a682aa3bf0e5b6b12326104f3c6b435a9` |
| 80 | classes11.dex | `Lf91/a1;->d()Lcom/tencent/mm/storage/l4;` | `0x601b88` | `85387dca7f81dbf6c175c13461c47b26ac3d08d3eac8a087c16b8b47a4c33cdd` |
| 80 | classes11.dex | `Lf91/g0;->p0()Lcom/tencent/mm/storage/z3;` | `0x602058` | `10dd4e960787eeec0d8355cf6484b9952c9bd9504b19dc80228df0f4059f9647` |
| 80 | classes11.dex | `Lf91/o0;->f(Lf91/g0;)V` | `0x602eec` | `7684a21745d00fa5917cb7d9c79256af4c14eefd1309cd56d56021a58115c069` |
| 80 | classes11.dex | `Lf91/o0;->g(Lf91/g0;)Z` | `0x602734` | `13813f490d78241a4f8460a049ce080103d33739629977324f587155fa4f7d8a` |
| 80 | classes11.dex | `Lf91/r0;-><init>(Lgg5/k0;)V` | `0x6033cc` | `6b74657cc7274f20b249f946a351417d22fbd835db3ba579cbdffd8ceddac84e` |
| 80 | classes11.dex | `Lf91/r0;->E1(Ljava/lang/String;)Lf91/g0;` | `0x6032e0` | `4f8e3bb120b3ed9fab6e35cfa31be6a8c1927e1e8be31fb1d27ca178b8f0336b` |
| 80 | classes11.dex | `Llm/u8;->convertFrom(Landroid/content/ContentValues;Z)V` | `0x741150` | `137fa9c68bd66502de24c44848f526c7b13a55c681f86b2fcd1dfc17395dcd5b` |
| 80 | classes11.dex | `Llm/u8;->convertFrom(Landroid/database/Cursor;)V` | `0x741524` | `ce6735b3fe4c59569cd4efd7f74e0318132dad229d1e03a5077b9710d973ae95` |
| 80 | classes11.dex | `Llm/u8;->convertTo()Landroid/content/ContentValues;` | `0x7406a4` | `cbed4e19826bf8d7b91d99a403adca1a0da52a1e36d6a8c2f96c137e7cb8bec1` |
| 80 | classes11.dex | `Llm/u8;->initAutoDBInfo(Ljava/lang/Class;)Lgg5/e0;` | `0x740a04` | `ab5b8e9f1a8f2f0774cdf7bde71604bfe74f915e7a07a37d1c0166ec5226cf68` |
| 80 | classes11.dex | `Lq61/s0;-><init>(Ljava/lang/String;Ljava/lang/String;IIJLjava/lang/String;)V` | `0x7cb260` | `bf9ade50157a3b353c43ca52228094a8c3102f6e218f7b28639465bac9ffde56` |
| 80 | classes11.dex | `Lq61/s0;-><init>(Ljava/lang/String;Ljava/lang/String;IILjava/lang/Object;Ljava/lang/String;)V` | `0x7cad10` | `670324337e1e02d3d2628fd12b398be6dca94db0151f7c337018f416eadce367` |
| 80 | classes11.dex | `Lq61/s0;->doScene(Lcom/tencent/mm/network/s;Lcom/tencent/mm/modelbase/u0;)I` | `0x7ca910` | `2de53f533d71ed65977781e816e5cb77ff35c26fcb9dcddfb3d8a76b80680996` |
| 80 | classes11.dex | `Lw41/e2;-><clinit>()V` | `0x85f060` | `946d6233e95e9fa2cf3fd7f6b2269b6b3e8828fd1dba97dee899f11aee8f90cf` |
| 80 | classes11.dex | `Lw41/e2;->a(ZI)Ljava/lang/String;` | `0x85e19c` | `20b6787cf4be3aba432c44d8923db4bf7a793fff633602b87880f46e389bba17` |
| 80 | classes11.dex | `Lw41/e2;->m(Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;)Ljava/lang/String;` | `0x85e490` | `72c4010de7fa44983fab37b00c1162a11299a616fe206a31f759a386f42e4f0d` |
| 80 | classes11.dex | `Lw41/e2;->r([Ljava/lang/String;)Ljava/lang/String;` | `0x85e88c` | `41a525a56277c3638a863b7572884d2e2382224fbdc9f71e0dba8419e840f9e6` |

## 验证边界

- 已验证：上述两份真实 APK 的字节身份、包版本、原生页面/适配器链、父会话标识、后缀判断、原生 SQL、同一主库句柄、专表展示字段与原生镜像行为。
- 未验证：设备上真实账户候选数量、资料完整度、灰度/热更新变化、UI 实机表现、文本或其它消息类型送达。静态元数据不是设备样本。
- 输入 APK 与 Own 目录仅执行获准的静态读取，未写入；未运行 Gradle、签名、上传或网络发布。研究辅助文件只写入获准的独占研究目录，本研究在仓库中只新增本证据文档。
