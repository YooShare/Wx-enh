# Wx-enh / Yoo 1.4.6

版本名：`1.4.6-yoo-wx8078-api102`；内部安装序号17。应用ID `dev.yoo.wx8078`，显示名Wx-enh，保持原证书。版本名不加请求来源后缀；内部序号只为覆盖安装使用。

## 基线和范围

本版基于已交付的1.4.5/Code15源码归档。开始移植前，1412份项目文件已逐字节与该归档对齐；之后生产实现只替换 `QQMusicClient.kt` 的QQ网络请求及版本元数据。

默认指令仍为 **点歌**。设置、消费去重门、Runtime、卡片/语音发送、歌手/头像/AppID、好友群开关、异步脚本回调、群列表批量查询、Adapter、原生顶栏与协议移除保持1.4.5。39份朋友圈生产源保持用户实测正常的1.4.1；全部native沿用1.4.5，不重编Rust。

基线源码SHA-256：`53da1f412cd0eaedd1b05ff89c0641a10daafdb0f86f74ae13ef1fe4099960f8`。

## QQ请求来源与精确合同

只读采用用户提供的点歌ZIP中的QQ分支，不引入网易/酷狗等其它音源，也不执行用户插件、读取其配置名单或日志。源ZIP SHA-256：`f9f7b2752cb380e39a569bc2ac11a42bef84aaf07ea1e531c5fcb13f1f62e244`。

1. 搜索：GET `http://u.y.qq.com/cgi-bin/musicu.fcg`，`data=`后直接拼脚本JSONObject序列化结果，由OkHttp完成URL canonicalization，不再额外做form编码。comm的ct/cv/uin与grp/num_per_page/page_num/query/search_type均保持脚本String类型和值；不自加搜索UA/Referer。
2. PPURL：POST同musicu端点，Lite comm完整保留ct、cv、tmeAppID、OpenUDID、uid；Obtain的songid按脚本optString→32位Integer转换，need_ppurl为Boolean true。
3. 歌词：保留脚本歌词端点、format=json、nobase64=1与原mid拼接，使用完整Windows Chrome/92 UA及 `https://y.qq.com/` Referer。头部同源用HashMap构造，不换成搜索请求头。
4. 临时Vkey：ppurl不是空串即走 `CgiGetTempVkey`，不把空白当空串；无comm，guid固定 `Yun`，songlist.mediamid固定 `Yun`，tempVkey与songMID来自本次歌曲；读取 `request.data.data.Yun.purl`，不混用小写或其它对象。
5. 普通Vkey：仅ppurl空串时走 `UrlGetVkey`，同Lite comm、guid固定 `Yun`、真实songmid及 `M500<media_mid>.mp3`。flowurl为空串失败，否则严格按原分支拼 `http://sjy.stream.qqmusic.qq.com/` 前缀，不用aqqmusic主机、不将绝对值另作透传。
6. musicu POST无自订UA/Referer；String body按脚本 `application/json` 创建，OkHttp实际body Content-Type会补充UTF-8 charset。connect/call/read保持脚本30秒，write使用客户端默认值。

执行顺序为搜索→Obtain→歌词→临时/普通单分支，没有额外请求、失败重试或自动切换其它音源。固定GUID是按用户要求复制的脚本参数，不宣称它保证服务端并发隔离。

## 模块边界与验证

保留模块原有HTTP200检查、1MiB响应上限、响应关闭、JSON读取和最终HTTP(S)地址格式保护；这部分是本地安全边界，不声称复制了原插件所有异常/发送行为。结果模型及错误回复保持1.4.5，既有泛化文字不是对版权或服务端策略的判定。

既有22项音乐JUnit按新合同更新预期，另5项源派生测试只抽取原ZIP四个纯JSONObject构造方法、校验过的请求builder及call-site，在临时Java中生成Request；与生产客户端捕获请求比较完整JSON键/类型/值、URL、头、Content-Type及顺序。特殊字符仅核对与源脚本相同的OkHttp URL构造结果，不承诺原脚本能把任意`& + #`歌名完整往返。并发测试仅证明本地参数/响应未共享，不假造服务端按GUID关联模型。

已实跑348个不同JUnit并通过：保留/按新请求合同更新预期的343项，加上源派生5项（独立runner实际运行、0跳过）。另11组Runtime、11组群列表、4组协议移除和既有生命周期/现代桥/身份/日志/UI/顶栏合同通过。全部使用当前源码编译，未用旧app/build中的class；1069份生产/测试输入在构建前冻结。

源派生oracle未在普通Gradle中装入时会明确标记前提不足，独立runner必须实际运行5项且0跳过才通过；本次计数使用独立runner实跑结果，不以默认assumption跳过充数。正式Release/R8及原证书v2签名已通过；最终DEX按R8映射核对固定Yun、两个原分支、完整歌词头、sjy前缀和默认点歌。全部native与Code15逐字节相同，原选定45类1207个API成员及六个兼容入口保留；raw差异检查原样记录并精确分类，不宣称任意旧二进制ABI不变。归档内容与当前源码逐字节核对，实际交付哈希另记验证文本。

## 构建标识

- 版本：1.4.6-yoo-wx8078-api102；内部安装序号17。
- APK大小：4,351,549 bytes。
- APK SHA-256：`c1c6d305830ce3901abfa0e08f97c2ab04d3474457202f94075ebc2ab680d10f`。
- 证书SHA-256：`e5de4d79389ff7d27bfad011dfeb3093e3ac1975cdd3b8587cfbbbe4948fde29`。
- 解释器SHA-256：`b3a298e58f07beb69a26ed095f2d2ff4a78de18be297355716a47a2a52455d54`。

## 设备验收边界

没有运行真实微信/WA/原脚本、读取聊天数据库、联网调用音乐服务或发送消息。本版按原请求合同移植并做离线验证，不等于已证明QQ线上可用、搜索码含义或真实双端共存成功。请覆盖安装、彻底重启微信后以原默认指令验收；所有外发日志仍需检查脱敏。
