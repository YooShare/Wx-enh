# Wx-enh 工作区新增功能记录

本文记录 2.0.6 / Code 24 新增功能、目标样本静态证据与离线测试范围。静态和 JVM 测试不证明 ART Hook、真实微信 UI/数据库/服务端发布行为通过；APK 构建与签名结果另见 [2.0.6 说明](YOO_206_RELEASE.md)。

## 产品与数据边界

- 新增功能沿用现有 `dev.yoo.*` 包和 UI/配置体系；新增 feature ID 与配置项使用 `block_typing_report`、`call_media_limit`、`emoji_save`、`profile_id` 及 `Yoo_*` 配置文件名。没有引入上游产品旧品牌命名。
- 四项布尔开关默认关闭；定时任务总开关沿用已有 `Yoo_scheduled_task_config / scheduled_task_enable`，默认关闭。现有聊天目标、内容、通道、重复、多时刻及发送支撑路径保留。
- 任务 JSON 只新增对已有遗留 `targetType=1`、`momentsType=0..4` 字段的正向读取/写出。缺省 `targetType` 继续按历史格式解释为聊天；未知 discriminator 仍跳过，不自动改成聊天或文本。
- 实际运行依然受精确微信宿主门约束：8.0.78/3180、8.0.80/3220；错配与其它版本失败关闭。

## 新增功能

1. **拦截正在输入上报**：只在用户开启开关时短路聊天组件的 `(int) -> void` 本机发送入口；不拦截接收输入状态、文本发送、其它请求。Hook 通过两个同方法字符串锚点定位并验证完整 owner/签名，缓存按微信版本/运行时身份隔离。
2. **移除通话媒体限制**：只在用户开启时改写本地 `DeviceOccupy`/聊天语音播放提示检查结果，并以线程作用域限制事件结果改写；不 Hook `AudioManager` 或播放器，不改变 Android 麦克风/相机权限，也不解除服务器限制。
3. **保存表情**：聊天单消息长按菜单只针对当前 type 47 原生消息显示保存入口；复用微信本地表情查询、解码和 WXAM→GIF 转换 API，后台写入 `Android/media/<微信包名>/Yoo/Emoji`，按文件头保存 GIF/PNG/JPEG/WebP。不会主动下载尚未缓存的表情，不改原消息或发送链路。
4. **定时任务含朋友圈**：任务目标可选聊天或朋友圈；朋友圈支持纯文字、文字+图片、文字+视频、纯图片、纯视频，图片最多 9 张，使用系统文档选择器。重复单次/每天/每周、多计划、超时补发、重启恢复、执行中状态、立即执行和结果计数复用同一调度器；每次成功调用朋友圈发布 API 计为一个目标，聊天的双发送通道与间隔不变；该计数反映现有本地发布 API 的返回/提交结果，不等同于服务端最终发布成功。目标 DEX 静态报告也包含 `UploadPackHelper` 的 `setContentDes`、`addImageMediaObjByPath`、`addSightObjectByPath`、`produceSightByPath`、`commit sns info ret %d` 与 `getSnsUploadManager/checkPostInUI` 锚点。朋友圈调用现有 `WeChatSnsApi` 高层发布入口。该 API 没有独立可见范围参数；模块不伪造范围控制，界面明确提示“本任务不单独设置范围”。朋友圈上传管理器采用既有 helper 默认值，默认可见范围的具体取值及服务端结果未由本地源码静态证明，须由用户设备确认。
5. **资料页显示 ID**：好友和群聊页分别以 `ContactInfoUI`、`ChatroomInfoUI` 的既有加载/Preference 路径插入可复制 ID。好友只读取目标样本证实的 `Contact_User`，群聊只读取 `RoomInfo_Id`；未取得可验证 ID 时不显示，不扫描无关 extras，也不查询其它用户数据。

主设置主页继续使用同一套搜索、卡片、开关和 Miuix 详情页，按聊天与消息、朋友圈、工具与扩展、通话与媒体、资料页分组；现有功能的开关 ID、回调及产品入口未改。

## 目标 APK 静态证据

本轮仅扫描经 SHA-256 确认的本地目标 APK DEX；取证解析器遵守指令边界，不执行 APK。简要可复核报告位于 `../toolchain/wxenh-five/`：`host-78-v2.txt`、`host-80-v2.txt`、`host-78-v2-extra.txt`、`host-80-v2-extra.txt`、`host-78-v3.txt`、`host-80-v3.txt`、`host-78-v3-extra.txt`、`host-80-v3-extra.txt`。

| 版本 | SHA-256 | 已静态看到的特征 |
| --- | --- | --- |
| 8.0.78 / 3180 | `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba` | 输入上报唯一锚点方法 `com.tencent.mm.ui.chatting.component.cn#u0(int):void`；`DeviceOccupy` 与 `VoipCheckIsDeviceUsingEvent` 检查调用；单消息菜单创建/点击锚点；`EmojiInfo`、`IEmojiInfo`、`EmotionContentProvider`、`EmojiFileEncryptMgr` 与 native `nativeWxamToGif(byte[])`；两类资料页及目标 extras 文本。 |
| 8.0.80 / 3220 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` | 输入上报唯一锚点方法 `com.tencent.mm.ui.chatting.component.nn#u0(int):void`；`DeviceOccupy` 与 `VoipCheckIsDeviceUsingEvent` 检查调用；单消息菜单创建/点击锚点；表情查询、解码器与 `nativeWxamToGif(byte[])`；两类资料页及目标 extras 文本。 |

方法名以各目标 DEX 的混淆结果为静态描述，不作为跨版本常量。线上真实方法安装、回调对象、当前会话中的菜单消息及设置页渲染仍须在 ART/LSPosed 设备验收。朋友圈上传 API 本体与 UI 范围并非此次宿主 DEX 工具可证明的服务器默认行为。

## 验证边界

- 离线定向测试只覆盖具体 production 模型/策略、UI 目录、功能装配和样本静态证据；不代表 Gradle 整合构建、R8、APK 签名、Hook 安装成功或设备可用。
- 本次不运行真实微信、执行用户插件、创建发布任务、上传朋友圈、发送消息或读取真实账号/聊天数据。
- 默认发布可见范围、图片/视频上传状态、Android 精确调度器实际唤醒与异常恢复依然需要微信 8.0.78/8.0.80 设备验收。
