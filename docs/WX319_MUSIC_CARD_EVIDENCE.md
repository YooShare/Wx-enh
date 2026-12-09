# Wx-enh 3.1.9 / Code59 音乐卡片证据与验证边界

## 目的

正式版将已在独立测试版验证可点下一首的 QQ 点歌卡片切换到微信 SDK type=76 `WXMusicVideoObject`，并修复“聊天卡片有封面、打开播放器页却没有专辑/头像封面”。本记录只把真实微信 DEX 中已核实的发送字段桥接到模块，不构造 `musicShareItem.mid`、不猜字段或协议值。

## 样本

| 微信 | APK 字节数 | SHA-256 |
| --- | ---: | --- |
| 8.0.78 / 3180 | 280,614,450 | `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba` |
| 8.0.80 / 3220 | 286,320,088 | `024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152` |

8.0.78 APK 静态定义范围详见 [WECHAT_8078_EVIDENCE.md](WECHAT_8078_EVIDENCE.md#7-音乐卡片及-raw-appmsg)；8.0.80 样本身份详见 [WECHAT_8080_EVIDENCE.md](WECHAT_8080_EVIDENCE.md#样本与范围)。可用 [静态合同检查脚本](../scripts/verify_wx319_music_card.py) 按精确 SHA-256 对两个 APK 复核字段、AppMsgLogic 类型重载和 `<songalbumurl>` 写入链；脚本不执行微信代码。

## 封面为何丢失

两版 SDK 都声明 `WXMusicVideoObject.hdAlbumThumbFilePath` 和 `hdAlbumThumbFileHash`，`serialize(Bundle)` 将其写入 `_wxmusicvideoobject_hdAlbumThumbFilePath` / `_wxmusicvideoobject_hdAlbumThumbFileHash`。对应 AppMsgLogic type=76 分支用有效的本地高清封面文件路径生成 `WXMediaMessage.thumbData`。所以它们解释卡片/附件层缩略图数据，不是播放器读取的专辑 URL。

实际音乐元数据桥有两个分支：

1. type=3 `WXMusicObject.songAlbumUrl` 由 AppMsgLogic 填到音乐元数据 DTO 的 `b` 字段，DTO serializer 再输出 `<songalbumurl>`。
2. type=76 `WXMusicVideoObject` 本身无 `songAlbumUrl` 字段。AppMsgLogic 从额外 AppInfo 参数 `c:String` 取 album URL，填入同一 DTO 的 `b` 字段，再由同一 serializer 输出 `<songalbumurl>`。微信音乐 storage / image loader 读取 `songAlbumUrl` 来取专辑图。

因此原 type=76 测试版 XML 有 `cdnthumburl` 和聊天外层封面，却没有 `<songalbumurl>`；原因是发送时走了六参 AppMsgLogic，只传 `thumbData`，没有 URL 元数据。正式 type=3 路径曾传 `songAlbumUrl`，所以没有这个内页封面问题。

原生 QQ 音乐还可能额外包含 `<musicShareItem><mvCoverUrl>...` 和不透明 `mid`。本修复不伪造/复制这些字段，也不声称生成完整的原生 QQ 扩展；它只恢复两版微信均已证实会被 type=76 播放器读取的标准 `<songalbumurl>` 元数据路径。

## 实现的动态适配

- QQ 点歌仍用原有 `QQMusicClient` 搜索、歌词与 Vkey/Obtain 请求；卡片 `musicDataUrl` 仍是模块请求得到的当前播放 URL。
- 通过微信 host ClassLoader 加载经两个样本确认的 AppInfo 类，并按类型、顺序、静态修饰符和返回类型在当前 AppMsgLogic owner 上查找 9 参数重载；不硬编码 8.0.78 的 `E` 或 8.0.80 的 `G` 混淆方法名。
- AppInfo `c:String` 按两版 DEX 字节码中“读 c → 写音乐 DTO 的 `b` → 序列化 `<songalbumurl>`”这一数据流使用。路由以 `Method` 身份缓存；微信 classloader / owner 变化会重新定位。
- 若类型、顺序、返回值或唯一性检查不满足，非空封面 URL 的 type=76 发送失败关闭，不退回已知缺少内页封面字段的六参路径。
- 继续把同一个 `albumUrl` 传给缩略图加载并作为 type=76 album URL 元数据；开关选头像时两处都使用头像 URL，未开启时使用 QQ 专辑封面 URL。

## 验证边界

DEX 静态证据确认 8.0.78、8.0.80 两套入口均包含该字段映射，回归测试覆盖 type-76 实际参数、头像 URL 与缩略图字节非空；这不是手机 ART/Xposed/消息服务器送达测试，也不证明每个其它微信版本都具有同一重载。正式版保留 R8 与资源压缩。目标设备上仍需确认 8.0.78、8.0.80 的接收方聊天缩略图及打开音乐页封面；未做真机截屏/网络/版权验证。
