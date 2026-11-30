# 微信 8.0.80（3220）适配静态证据

## 样本与范围

本记录只针对用户本次指定的 APK，不把同版本号的其它 APK 或旧 8.0.78 证据当作本次验证。

| 项目 | 核对结果 |
| --- | --- |
| 包名 / 版本 | `com.tencent.mm` / `8.0.80` / `3220` |
| 文件长度 | 286,320,088 字节 |
| APK SHA-256 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` |
| Native ABI | 仅 `arm64-v8a` |
| DEX | 18 个；各 DEX 的头部 SHA-1、Adler32 与逐文件 SHA-256 均独立核对 |
| APK v2 证书指纹 | `0fe4ff85c215918396dadc7cd8ce6963339af33d37751a56e54c7206b63a3c7c` |
| Application | `com.tencent.mm.app.Application`，继承 `TinkerApplication` |

证书指纹来自本地 APK 的 v2 证书元数据提取，**不冒充腾讯官方来源认证或完整签名验证**。本文是 APK 静态检查，不是微信数据、ART 或真机交互验收。`LEGACY_CHAT_INPUT_RESTORE.md` 的旧 8.0.80 样本 SHA-256 为 `c35a05…e52f5`，与本样本不同。

可复现检查：

```sh
python3 scripts/verify_wx8080_target.py \
  --apk '/实际位置/微信_8.0.80.apk' \
  --report '/新的输出位置/wx8080-check.json'
```

脚本只读取 APK，使用仓库内的标准库 DEX 解析器；不联网、不执行 Android 字节码、不使用 Gradle、不读取微信数据库。检查固定样本身份、具体声明、调用边、字段写入和业务字符串，不以方法签名相同推断业务相同。基础报告见 [static-bindings.json](../evidence/wx8080/static-bindings.json)。

## 入口与进程

- 同一个 Wx-enh 2.0.0 通过 `WeChatHostProfile` 支持两个精确版本对：`8.0.78 / 3180` 与 `8.0.80 / 3220`。`YooModule` 与 `HostRuntime` 共用支持门，name/code 不匹配或其它版本跳过；并继续校验包名、64 位、精确进程、首包及 `ApplicationInfo` 身份。本文后续类名描述本次 8.0.80 分支，不代表删除 8.0.78 分支。
- 目标 Manifest 声明主进程与 `:appbrand0`–`:appbrand4`，沿用精确允许集合；没有放宽到所有 `appbrand*`，`:push`、`:tools` 和其它进程仍不进入增强功能。
- `com.tencent.mm.app.Application` 没有另行覆盖 `onCreate()`；真实实现来自 `com.tencent.tinker.loader.app.TinkerApplication.onCreate()`（classes14.dex，`0x7f9284`）。现有递归寻找具体生命周期 owner 的方式保留，AppBrand 仍只走已启用本地插件 bootstrap。

## 本地系统消息：不能平移旧混淆名

原生根 `zx3.l.a(String,String,String):void`，classes3.dex，code `0x873488`，同方法包含 `will insert sysmsg from:`、`content null, cannot to insert sysmsg!`、`failed to insert sysmsg`、`sysmsg inserted`。

其实际调用链：

```text
zp0.j1.v(gp3.c4.class): eq0.a
  → cast foundation.h2
  → h2.Oj(): storage.g9
  → new storage.f9()
  → g9.Zb(storage.f9): long
```

`gp3.c4` 继承 `eq0.a`，`foundation.h2` 实现 `gp3.c4`。`Oj()`（classes11.dex，`0x2a00f4`）返回其当前消息存储；`Zb()`（classes15.dex，`0x41a920`）调用原生 `a(message,false,true)`，返回真实插入结果。模块不保留账号相关存储实例，不直接 SQL 插入，也不把 void 包装方法当成功确认。

本次 setter 由根调用与 `lm.d8` 字段写入交叉确认：

| 原生方法 | 字段 / 模块使用 |
| --- | --- |
| `j1(int)` | `field_isSend`，设为 0 |
| `t1(String)` | `field_talker` |
| `s1(int)` | `field_status`，设为 6；`storage.f9` 覆盖实现仍走原生逻辑 |
| `a1(String)` | `field_content`；保留 `storage.f9` 的原生覆盖实现 |
| `d1(long)` | `field_createTime` |
| `setType(int)` | `field_type`，系统消息 10000 |
| `s0():int` / `f1(int)` | 读 / 写 `field_flag`，保留原值并 `| 8` |

这些 setter 同时设置对应 ORM dirty 标记，不改成字段直写。普通本地消息可调用 `w41.ba.o(String,long):long`；精确撤回提示仍直接写原消息排序时间加 1ms，不装全局时间 Hook。

### 同签名的 U3 / O3 语义不同

- `g9.U3(String,long):f9`：classes15.dex，code `0x4166b4`，日志 `getBySvrId`，原生查询条件 `msgSvrId=?`。
- `g9.O3(String,long):f9`：同 DEX，code `0x4165a8`，日志 `getByMsgSeq`，查询条件 `AND msgSeq=?`。
- 原生撤回入口 `w41.u.c(...)`（classes11.dex，`0x86ad10`）实际调用 `U3`。因此模块按服务器 ID 查询必须使用 **U3，不是 O3**，并继续核验返回行的 talker、server ID、正本地 ID 与原始排序时间。

局部定位器使用独立版本键 `wx8080-native-notice-1`，使已完成的全局快照不能掩盖本能力失配。

## 聊天手势与输入框

| 能力 | 本样本已确认的入口 |
| --- | --- |
| 完整行绑定 | `com.tencent.mm.ui.chatting.adapter.k.C0(qw5.s0,int):void`，classes11.dex，`0x380114` |
| 获取消息 | `k.getItem(int):Object`（`0x37fe4c`）委托 `k.W0(int):storage.f9`（`0x37fbb8`） |
| 原生引用 | `ChatFooter.I1(String,long,ga5.i):void`，classes4.dex，`0x4555a8` |
| 输入栏挂载 | `ChatFooter.onAttachedToWindow():void`，classes4.dex，`0x45fb5c` |
| 输入接口 | `ChatFooter.getToSendEt():nu5.i`；接口提供 getText/clearComposingText/getHint/setHint 等能力 |

完整绑定方法同体含 `MicroMsg.ChattingDataAdapterV3`、`_onBindViewHolder[`、`holder`、`itemView`、`msgInfo`。引用方法有 `invalid quote msg id`，原生 `component.ob.t0()` 调用点明确给第三个 `ga5.i` 参数传 null，因此保留普通引用的 null 语义。

`nu5.i.j()` 返回 boolean，不是 View；不再使用旧 `m.j()` 获取输入视图，也移除目标类不存在的 `U0(boolean)`。保留能力检查的共享输入对象定位、`setToSendTextColor`、`setMode` 和引用区域显示操作。新签名缓存恢复时检查具体 owner、参数、返回值及非 static/abstract，运行于 8.0.78 时仍按其独立 profile 使用 `E0/vv5.s0`、`V1/p95.i`、`X0`；不把它们用于 8.0.80。

局部行绑定 `WxRecyclerAdapter.D0(qw5.s0,int,List):void`（classes2.dex，`0x601c80`）直接调用 converter，不委托完整 `C0`。适配需同时处理完整/局部行刷新，并把继承入口限定到目标聊天 adapter 实例，不能把所有 RecyclerAdapter 都当聊天消息。

## 扫码与设置

- QBar 为 `r84.v.g(Activity,String,int,int,int,String,int,int,b84.d,scanner.view.s,Bundle,boolean,int,boolean,ScanIdentifyReportInfo,gd5.tc0):void`，classes15.dex，`0x699078`。同体精确双锚点仍为 `MicroMsg.QBarStringHandler` 和 `key_offline_scan_show_tips`。
- 原生日志参数与寄存器流确认：零起索引 2 是 scanUIScene，3 是 source，4 是 getA8KeyScene。保留既有 source/scene 变换；缓存与定位均核对完整 16 参数及类型，不扩大到其它扫码方法。
- `MainSettingsUI` 仍通过 `BaseSettingPrefUI` / `BaseSettingUI` / `BaseMvvmActivity` 继承 Activity 生命周期。`MMActivity.addTextOptionMenu(int,String,MenuItem.OnMenuItemClickListener)` 仍为可执行三参实例方法，classes15.dex，`0x42b5e4`。保留原生顶栏同 id 替换/恢复方式，不恢复旧设置列表/provider 分支。
- `ADInfo(String)` 构造存在于 classes6.dex，`0x377af0`。这只证明绑定入口存在，不证明所有广告路径均覆盖或设备实际去广告效果。

## 朋友圈内容与评论

- Flutter SNS gate 是 `aj4.b.c():boolean`，classes6.dex，`0x1e5218`，同体具有 `enableFlutterSNSPage` 和 `com.tencent.mm.plugin.sns.router.SnsRouter`。同包运行在 8.0.78 时精确选择已证 `hi4.b.c()`；不把它用于 8.0.80。
- `SnsInfo.getTimeLine()`（`0x3b1f2c`）将 `field_content` 解析为 `TimeLineObject`；`setTimeLine()`（`0x3b32f8`）序列化后写回该字段。`TimeLineObject.op` 将 `ContentDesc` 写为 protobuf String 字段 #5，故现有内容标记字段号 5 保留。
- **不要混淆根类型**：`field_attrBuf` 中的 `SnsObject` 的字段 #5 是 ObjectDesc 子消息，不是正文 String，不能交给上述文本改写器。
- `SnsObject.CommentUserList` 元素实际解析为 `gd5.mg6`，两个 count 字段存在。序列化及原生 caller 确认 d=username、h=正文、i=int 创建时间、m=int CommentId、r=long CommentId2。`q2.m` 的 `hasNormalContent` 读取 h 并检查长度；`q2.t` 把原生 action 的文本字段写入 h。
- `r2.J()` 的 `getCommentId` 和 `q2.l` 日志确认 m/r 为两种评论身份；其它同类数字字段不能据类型猜成 ID 或创建时间。当前版本仅使用 h/i/m/r，并严格区分 Int/Long，防止无关 int 旗标被转成 long 评论 ID。
- 本次保持原有 SQL 范围、删除保护条件、计数/合并/标记策略和配置。不因为绑定适配就宣称能够恢复物理删除或服务端未缓存数据。

## 缓存与验证边界

运行时缓存身份前七段包含宿主包、版本名/code、clientVersion、Tinker、补丁和 APK 时间。8.0.78→8.0.80 自然触发身份变化；所有 descriptor 仍在当前 ClassLoader 下重新解析。当前 `DexCacheIdentity.sameRuntime` 比较前七段，**仅修改追加 schema 后缀不是独立失效保证**；不能据此宣称每次 loader 变化都会清全缓存。

基础静态报告已通过 145 项检查、34 个目标方法、18 DEX。离线 JVM 回归与目标绑定测试结果单独记录在 [2.0.0 说明](YOO_200_RELEASE.md)；两者都不能代替真机测试。

目标静态检查期间没有运行宿主业务。之后单一 Release APK 已完成本地构建及签名/结构检查；本说明中的 APK 逆向证据不代表已在微信执行功能。未读取真实聊天/朋友圈数据库、未发送消息、未执行用户脚本。ART/Tinker 初始化、账户切换、撤回提示持久化、朋友圈评论实际呈现、手势/输入法、扫码、资源加载和具体插件仍须在两个支持版本设备逐项验收。8.0.78 APK 亦已按原 SHA-256 `41f7dc…c1ba` 重核并补取局部绑定与评论字段证据；除 8.0.78/3180 和 8.0.80/3220 这两个版本对，不对其它版本宣称兼容。
