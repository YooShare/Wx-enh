# Wx-enh 3.2.1 / Code61

本版从正式发布的 v3.2.0 源码提交 `5f1df6862bc511a47548afaa3ec90fb47ce5cf8c` 继续开发：保持 v3.1.8 功能基线中的 type=3 默认发送，仅将用户主动开启时的 type=76 路径更新为 v3.1.9 已验证的专辑封面 URL 元数据发送实现。不移动或改写既有标签、Release 或附件。

- [修复] type=76 音乐视频消息通过 AppMsgLogic 的专辑 URL 元数据入口发送，所选封面 URL 随消息传入 `<songalbumurl>` 元数据；路由不可唯一确认时失败关闭，不退回缺少该元数据的普通 type=76 发送路径。
- [保留] type=3 仍为默认模式，继续调用原 `shareMusicWithMetadata` 和 `songDetail` URL；type=76 仍须在设置中手动开启，并使用 `playsong` URL。
- [保留] 头像封面选项开启时，将选定头像 URL 同时用作音乐视频 album URL 与缩略图来源；关闭时两处使用 QQ 歌曲封面。歌曲请求、歌词、播放 URL、歌手、时长、默认 AppID、卡片/语音发送开关保持。
- [优化] 移除 QQ 点歌功能副标题中“可同时发送并切换……”描述；设置项说明改为“开启后使用 type=76切歌模式”。

## 路由实现

type=76 路径通过 host ClassLoader 加载 AppInfo 类型，并在当前 AppMsgLogic owner 上按参数数量、参数顺序及类型、`static` 修饰和 `int` 返回值唯一匹配 9 参数重载。匹配结果按 base `Method` 身份缓存。AppInfo `c:String` 写入所选专辑 URL 后调用该重载，以使该 URL 经微信音乐元数据对象写入 `<songalbumurl>`。缺少或存在歧义时关闭该 type=76 发送，不静默降级到旧的六参路径。type=3 分支及默认关闭设置不改。

v3.1.9 的微信 8.0.78/8.0.80 静态字段/调用路径证据及边界见[音乐卡片证据](WX319_MUSIC_CARD_EVIDENCE.md)。该静态证据不是本版设备运行、消息服务器送达或所有微信版本兼容性的证明。

## 验证与边界

本节应与随包验证 JSON/TXT、SHA-256SUMS 及正式 Release 附件一并阅读；实测项目、签名/产物标识和未覆盖范围以最终验证记录为准。当前未声称完成真实微信设备上的 type=76 封面或送达验收。
