# Wx-enh 4.0.5 / Code67

## 变更

- [修复] QQ 点歌搜索替换为光遇琴谱 `1.0.0 / 100` APK 中已验证的 QQ Music Desktop HTTPS POST 接口。
- [优化] 搜索请求改为 `https://u6.y.qq.com/cgi-bin/musicu.fcg?_webcgikey=DoSearchForQQMusicDesktop`，请求体使用 `comm + req_0`，字段包含 `format/inCharset/outCharset/notice/platform/needNewCode/ct/cv` 和 `remoteplace/search_type/query/page_num/num_per_page`。
- [保留] 响应按 root code、`req_0.code`、`req_0.data.body.song.list` 逐层校验；搜索结果继续读取 id/mid/file.media_mid/interval/singer/album，保持后续 Obtain、临时 Vkey、普通 Vkey、歌词、卡片和语音链路。
- [修复] 搜索请求不再发送 UIN；播放凭证和中兴只读状态仍使用原账号配置，不实现自动领取或刷时长。
- [优化] 本地插件开关移除“正在切换……”过渡提示和字幕变化；后台串行启停、pending 防重复操作、失败回读、Toast 和实际开关状态接线保持。

## 证据与边界

目标 APK：`光遇琴谱_1.0.0(100).apk`，包名 `io.github.skycanto`，版本 `1.0.0 / 100`。DexSQL 静态证据确认搜索方法构造上述请求并以 POST 发送；结果列表上限按模块设置收敛到 1–20 首，默认 10 首。

本次只替换 QQ 搜索请求形状，不发送真实 QQ 请求；真实接口可用性、账号服务、微信卡片/语音送达和真机 UI 仍未验证。插件开关离线回归为 33 个用例、497 项断言；DexSQL 证据不等同于生产服务端合同或设备验收。
