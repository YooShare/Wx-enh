# 微信 8.0.81（3240）适配静态证据

## 精确样本与可复现检查

| 项目 | 本次样本 |
| --- | --- |
| 包名 / versionName / versionCode | `com.tencent.mm` / `8.0.81` / `3240` |
| 文件长度 | 296,719,379 字节 |
| SHA-256 | `60d653e1ab015a9f7a186771fcde6f9dfaccb20ef0de7f38bc7a917d157d83db` |
| DEX / Native ABI | 18 个 DEX；仅 `arm64-v8a` |

旧研究中 `8.0.81 / 3220` 的 SHA-256 为 `4b79d12f6ef12b396d3ba766553563f5010d8886057f37de01abc615f6a36b7a`，与本次样本不同。本页所有混淆名、偏移和指令均来自上表样本。版本名相同不能作为移用旧证据的依据。

```sh
python3 scripts/verify_wx8081_target.py \
  --apk '/实际位置/weixin8081android3240_0x28005130_arm64.apk' \
  --report '/新的输出位置/wx8081-check.json'
```

验证器使用标准库和仓库 DEX 解析器，逐 DEX 读取，核查完整 APK SHA-256/长度、18 个 DEX 的头部 SHA-1/Adler32/尺寸/字节序、ARM64、具体方法声明、业务字符串、调用边、字段写入、ORM dirty 标记、少量寄存器指令和 wire 字段。已有报告路径会在扫描前拒绝；不覆盖旧报告。本轮最终报告通过 929 项检查，覆盖 109 个具体方法、24 个类及 3 条继承链；另验证了错误 APK 身份拒绝、旧报告拒绝覆盖和流式 SHA-256。

可审查断言位于 [contracts.json](../evidence/wx8081/contracts.json)，实测结果位于 [static-bindings-3240.json](../evidence/wx8081/static-bindings-3240.json)。报告不携带 APK、解包源码、聊天数据或完整 DEX。Finder 的完整同对象参数证书另由生产 `FinderCgiDexEvidenceReader` 的离线 JVM 用例验证，Python 报告只核查其关键原生指令与路径。

## 必须更新的精确 profile

`WeChatHostProfile` 应增加独立 `8.0.81 / 3240` 分支，保留既有版本，不将 `8.0.81 / 3220` 或其它 name/code 组合映射到该分支。

| 合同 | 本次精确绑定与证据 |
| --- | --- |
| 消息 / 存储 | `storage.i9` / `storage.j9`；`i9 → oz0.q3 → tm.d8` |
| 服务 / 注册 | `gt3.c4`，实现为 `messenger.foundation.h2.hk():j9`；`jr0.i1.v(Class):or0.a` |
| 插入 / 时钟 | `j9.Dc(i9):long`；`o61.ba.p(String,long):long` |
| server ID 查询 | `j9.S3(String,long):i9`；含 `getBySvrId`、`msgSvrId=?` |
| 旗标 / 基本 setter | `w0()` / `d1(int)`；isSend=`i1`，talker=`r1`，status=`q1`，content=`Y0`，createTime=`a1` |
| 完整 / payload 行绑定 | `adapter.k.E0(p16.s0,int):void` / `WxRecyclerAdapter.F0(p16.s0,int,List):void` |
| 行消息 | `k.getItem(int):Object → k.Y0(int):storage.i9` |
| 引用 | `ChatFooter.v2(String,long,af5.i):void` |
| SNS Flutter gate | `hn4.b.c():boolean`，单例 `hn4.b.a` |
| QBar | handler=`xc4.v`，callback=`ic4.d`，result=`ci5.cd0` |

本地系统消息根 `e24.l.a(String,String,String):void`（classes10.dex，`0x657df8`）同体具有四条 sysmsg 业务日志，实际调用注册、存储、插入和时钟。`tm.d8` 各 setter 都写对应 `field_*` 和 dirty 标记；`i9.Y0/q1` 仍调用原生 superclass 实现，不能改成字段直写。`j9.R3(String,long)` 是带 `getByMsgSeq` 的序号查询，不可替代 `S3`。

`tm.d8.G:String` 为 LVBuffer 中的 msgSource；`convertTo/parseBuff` 的原生编码/逆读与 `j9.Ma` 读取相互印证。schema 含 `lvbuffer`，不能据名称假设有独立 `msgSource` 列。当前时钟增加缓存和 `Math.max` 行为，仍使用原生方法。具体数据库和 LVBuffer 编码研究单独保存；本验证器只收与绑定相关的最小断言。

## 行刷新、引用、扫码与设置

- 完整 binder `k.E0` 在 classes10.dex，`0x541e58`，同时含 `MicroMsg.ChattingDataAdapterV3`、`_onBindViewHolder[`、`holder`、`itemView`、`msgInfo`，并调用基类完整 binder。payload `WxRecyclerAdapter.F0` 在 classes11.dex，`0x50ce70`，直接调用 `p16.r.h` converter，没有经完整 binder，因此两种刷新入口均需保留。holder 继承链为 `p16.s0 → p16.r0 → androidx.recyclerview.widget.k3`。
- 引用 `ChatFooter.v2`（classes2.dex，`0x553e38`）含 `invalid quote msg id:%s`，调用原生 `pz0.i0.k2(String,long):i9` 后构造引用模型。`component.pc.s0()`（classes10.dex，`0x56ac94`）pc115 将 v5 置零，pc116 调 `v2`，证明普通引用第三个 `af5.i` 参数可为 null。输入接口为 `getToSendEt():lz5.i`。
- QBar 完整入口为 `xc4.v.g(Activity,String,int,int,int,String,int,int,ic4.d,scanner.view.s,Bundle,boolean,int,boolean,ScanIdentifyReportInfo,ci5.cd0):void`（classes15.dex，`0x7a2528`）。精确双锚点仍为 `MicroMsg.QBarStringHandler` / `key_offline_scan_show_tips`。
- QBar 日志装箱寄存器证明零起索引 2/3/4 分别为 scanUIScene/source/getA8KeyScene；12 参 wrapper `h`（`0x7a3d28`）把 scanUIScene 置 0，用 `z(source)` 生成 A8Key scene，保留 source 并把 report/result 置 null。`z(int)` 映射 1→34、0→4、3→42、其它→30。现有动态角色规则可匹配，无需按混淆名改业务索引。
- `MainSettingsUI → BaseSettingPrefUI → BaseSettingUI → BaseMvvmActivity → VASActivity → VASActivityJava → MMActivity`；继承的 concrete 生命周期和三参 `addTextOptionMenu` 均存在。`ContactInfoUI`、`ChatroomInfoUI` 的 `initView`、二参 `onPreferenceTreeClick`、`Contact_User` / `RoomInfo_Id` 业务 key 均存在。顶栏、资料入口绑定静态合同可继续使用。

## 既有功能的动态合同

| 能力 | 本次匹配与语义证据 |
| --- | --- |
| 输入状态上报拦截 | `chatting.component.po.t0(int):void`，classes10.dex `0x56c7fc`；精确 `MicroMsg.SignallingComponent` / `[doDirectSend] mChattingContext is null!`，调用 typing 网络请求和队列 |
| 通话媒体占用 | `br.b` 上 E/F/e/f/h/i/x/y 八个静态 boolean guard，加 x/y 调用的原始 `J():boolean`，共九个；不是按 boolean 签名任取 |
| 引用媒体 event 保护 | `viewitems.zq.g(sp5.d,i9,MsgQuoteItem):boolean`，classes15.dex `0x50bcdc`；原生构造 `VoipCheckIsDeviceUsingEvent`，继承 `IEvent.e():boolean`，结果 `g:qm.f10` 具有 a/b/c 三个 boolean 及 d:String |
| 游戏表情 | sender=`feature.emoji.b0.ok(String,EmojiInfo,i9,MsgIdTalker,af5.d,int):void`；manager=`db2.h.X(Context,String,String,MsgIdTalker,int):boolean`；同签名 task=`db2.h.Z` |
| 表情原生 lookup / task | `storage.o5.f():o5 → o5.c():um5.l → um5.l.d3(String):EmojiInfo`；manager 同时进入 task/legacy；`feature.emoji.zb` 构造将传入 `IEmojiInfo` 写 b 字段，task 有失败回退业务日志 |
| 表情数据副本 | `EmojiInfo(IEmojiInfo)` 存在，继承 `tm.w2` 的 12 个现用 typed ORM 字段存在；保留原记录 size/groupId/其它元数据，不按零 size 排除内置表情 |
| 状态词长度 | `textstatus.ui.n6.afterTextChanged(Editable)`，classes15.dex `0x3f3588`；owner d 指向 V2 activity，读取唯一 final int `J1`、MMEditText C、EditText L1；`J1` 构造赋 10；同 owner `ma2.m.a/b` 执行计数/截取 |
| 表情大小 | `cs.b0.a():int`，classes11.dex `0x5478b0`；精确 `CustomEmojiMaxSize` key，不能把仅带 `getCustomEmojiMaxSize: %s` 的日志方法当同一候选 |

这些结论是对当前定位条件与 APK 字节码的静态匹配。它们不表示已在 ART 安装 Hook，或已验证对应 UI 行为。

## 朋友圈 wire 语义

`SnsInfo.getTimeLine/setTimeLine` 分别从 `field_content` 解析 `TimeLineObject`、序列化后写回。`TimeLineObject.op` 把 `ContentDesc:String` 写为 tag 5。`SnsObject` 是另一个根，不能因其 tag 5 同号就交给正文 String 改写器。

`SnsObject.CommentUserList` 的 Dalvik generic Signature 为 `LinkedList<ci5.dk6>`。`dk6` 直接继承 `protobuf.f`，具有可用无参构造、final op 和 21 个 public mutable 字段，符合现有评论 DTO 合同的结构界限。

| tag | 精确字段 | 语义支持 |
| --- | --- | --- |
| 1 | d:String | 评论用户名 wire 槽 |
| 4 | g:int | 评论 type 槽 |
| 5 | h:String | 正文；`q2.m(dk6)` 的 `hasNormalContent` 实际读取 h |
| 6 | i:int | 创建时间 wire 槽 |
| 7 | m:int | CommentId；`r2.J():long` 的 `getCommentId` 读取 |
| 12 | r:long | CommentId2；同一原生 getter 的另一分支读取 |

表中 tag 由 `dk6.op` 的实际 writer(tag,field-register) 证明；不按同类型字段排列猜测。现有动态 wire 布局可以匹配本次样本。真实 DB 记录、删除合并、计数同步和评论呈现仍需设备验证。

## Finder 动态 CGI 合同

- 唯一 URI 构造 owner 为 `tk2.h4`（classes4.dex，`0x835b38`），34 个逻辑参数，含 `/cgi-bin/micromsg-bin/findergetcommentdetail` 和现有七组构造业务锚点；七个附加 DTO 均继承 `protobuf.e`。
- 层级 `tk2.h4 → ha3.s → ha3.n → ja3.c → modelbase.i`。回调 `tk2.h4.F(int,int,String,protobuf.f,modelbase.o1):void`（`0x836638`）带 onCgiBack/feedId/FinderFeedCgi 日志并调用父类 F；框架路径 `ha3.n.k(五参) → ha3.n.C(五参+boolean) → ha3.n.F(五参)`，满足现有桥接路线约束。
- dispatch `tk2.h4.l():g56.g`（classes4.dex，`0x835a04`）调用父类 dispatch；根 `modelbase.i.l()` 含 `RunCgi NetSceneQueue not ready!`。
- 原生 caller `com.tencent.mm.plugin.a8.Bm(long,String,int):eg6.l`（classes12.dex，`0x2b24a4`）。pc59 把分配对象 v38 传给 v1，pc138 `invoke-direct/range {v1..v37}` 构造 h4，pc141 `invoke-virtual/range {v38}` 调其 `l()`，是同一对象。
- 参数前六项为 `(feedId, nonce, scene, 2, "", true)`；其余为 0/null，逻辑槽 13 为 null。pc134 `const/16 v36,-8256` 对应逻辑槽 32 的 default mask；保留 `-8256`，不按构造参数总数自行重算。

动态合同及关键原生参数证据与本次样本一致。生产 Reader 的完整寄存器证书仍需通过其真实 DEX 回归；运行时 patch/base 双重定义、不可读的 loader DEX 或其它证据不足情形按现有规则关闭详情补全。

## 公共发送、type 3 / type 76

- `pluginsdk.model.app.k0` 的媒体链为 `H(6参) → I(9参) → J(14参) → L(12参) → M(13参)`；XML 链为 `N → O → P → Q(12参) → R(14参)`。Q 的完整参数合同与既有 `isSendXmlAppMsgMethod` 相符，旧混淆名变化不要求重写发送策略。M/R 都走原生 `storage.i9` 构造、内容和状态 setter。
- `k0.z(oz0.r,WXMediaMessage,String,app.a):String`（classes11.dex `0x417580`）读取 `app.a.c:String` 并写 `ui.tools.i0.b:String`；`i0.c(...)`（`0x427c10`）把 b 写入 `<songalbumurl>`，另有 `<musicShareItem>` 路径。`app.a.c` 是字段，不是方法名。
- `WXMusicObject.type()` 返回 3，`WXMusicVideoObject.type()` 返回 76；两种 SDK 对象的 serialize/unserialize 键均存在。样本支持这些构造与 wire 路径，不等于已验证消息实际发出或服务器接受。
- 发送按钮 `chatting.r2.onClick(View)`、两种 `i81.s0` 六参文本构造、`modelbase.t1` 网络队列与 `modelbase.o1` 基类的静态定位证据由公共审计提供；不据类名签名推断完整业务成功。

## 验证边界

本次未联网、未用 DexClub、未执行 APK、未读取真实微信数据库、未发送消息。静态验证器覆盖此文列出的绑定、字段和调用事实，不能代替十八项功能逐项真机验收。仍需设备核对 ART/Tinker 与 ClassLoader、模块加载、配置开关/卸载、账号切换、本地提示持久化、全量/payload 刷新、输入法与引用、扫码、设置顶栏、资料页、游戏表情两条发送路由、状态输入、朋友圈计数/评论和 Finder/音乐卡片的服务端结果。其它微信版本必须使用各自样本证据，不能继承本页的兼容结论。
