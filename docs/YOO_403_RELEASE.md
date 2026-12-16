# Wx-enh 4.0.3 / Code65

## 变更

- [优化] QQ 音乐搜索按《QQ音乐点歌_完整请求结构文档.md》改为 Desktop `searchMusic` 请求，并移除 smartbox/歌曲详情备用搜索。
- [优化] QQ 点歌保留 Obtain 临时凭证、`CgiGetTempVkey` 与普通 `UrlGetVkey` 两种播放地址分支；仅服务器成功返回空 ppurl 时走普通 Vkey，Obtain/临时 Vkey 请求失败不改走另一分支；调用顺序为搜索 → Obtain/Vkey → 歌词。
- [新增] QQ 点歌增加普通文本/XML 列表选歌，可设置返回长度，默认 10 首；候选状态按账号、会话、发送者隔离并在 3 分钟后过期。
- [新增] QQ 点歌增加 UIN、UID、GUID、OpenUDID 设置，默认值沿用用户提供的请求文档；UID、UIN 和播放参数只在用户主动点歌或点击状态查询时发送给 QQ 音乐。
- [新增] 增加中兴 `ztelite` 只读账号状态/剩余时长查询；未实现 `HandselVipListenTime`、循环领取、随机设备号或绕过单设备次数限制。
- [保留] type=3 仍为默认卡片，type=76 仍为可选；type=76 继续使用 3.2.1 修复过的 `shareMusicVideoWithAlbumUrl` 专辑 URL 元数据路由。头像封面模式仍将所选头像 URL 同时作为 album URL 和缩略图来源，不回退到缺少 `<songalbumurl>` 的旧路由。
- [说明] 账号状态查询仅在用户点击查询时发出；status JSONP 调用不调用领取接口。真实账号/API 在线返回、QQ 服务兼容性、卡片/语音送达和真机 UI 尚未验证。

## 参考与采用边界

请求字段和普通 Vkey `flowurl` 前缀以用户指定的 Markdown 请求结构文档为准；`main_331_fixed.java` 仅用于对照列表/XML 结构，不照搬其中与 Markdown 冲突的默认账号、传输字段或错误处理差异。封面仍使用既有 `https://y.gtimg.cn` URL，避免覆盖旧版封面 HTTPS 和 type=76 `<songalbumurl>` 修复。历史 HTML 中的中兴状态接口只用于只读查询；小米分支和自动刷时长领取流程不纳入模块。

默认账号参数是用户确认允许公开的请求文档示例值。HTTP Desktop 搜索会将查询词和 UIN 发送给腾讯，设置页已提示该行为。日志不输出完整请求 URL、账号 UIN/UID、临时凭证或播放地址。

## 当前验证边界

- QQMusicClient 与 SongMatcher：`python -B scripts/run_qq_music_tests.py`，29 项离线测试、跳过 0。
- QQMusicOrderRuntime：`python -B scripts/run_qq_music_runtime_tests.py`，18 个合成运行时用例。
- 上述测试不发送真实 QQ 音乐请求，不验证目标账号状态，不验证临时凭证能否在生产服务端兑换；也不代表微信设备上的音乐卡片、XML 列表或歌曲语音实际送达。
- 需要完成构建及发布前，再补入最终 APK、源码归档、SHA-256、签名和远端 Release 回读结果；没有实际执行时不得声称发布已完成。
