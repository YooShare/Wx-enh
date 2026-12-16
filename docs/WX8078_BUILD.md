# 微信 8.0.78 / libxposed API102 专版

> 历史 1.0.x 构建和 QQ 请求实现记录，不适用于当前 4.0.3。QQ 请求现以 [YOO_403_RELEASE.md](YOO_403_RELEASE.md) 为准。

## 1.0.1 撤回提示更新

版本号提升为 `1.0.1-wx8078-api102 (2)`，沿用同一包名、签名证书与 `Hchat8078/` 配置目录，可直接覆盖 1.0.0。

本次修复仅涉及本地系统提示的真实插入链、能力局部缓存和防撤回提示状态：

- 移除过时 `x` 插入方法定位、Unsafe listener 构造、猜测 setter 和 void 调用后固定返回 `1` 的假成功。
- 直接使用 APK 确认的消息服务与 `f9.yb(e9):long` 插入，按原生 setter 设置 status6、flag8、会话、正文与时间，保留原生数据库通知。
- 撤回提示直接写入原消息存储排序时间 `+1 ms`，不再依赖时间 Hook；原始时间优先由 `O3(session, serverId)` 查询并验证身份。
- 区分原消息服务器 ID、本地 ID 与撤回命令 ID，避免提示落入错误位置。
- 提示只有真实成功才记去重；失败保留重试资格、并发只允许一个在途插入；提示异常在功能内隔离，原消息保护继续生效。
- 仅补齐本地消息能力的版本化缓存，保留其它已有 DexKit 快照和用户配置。

详细逆向证据见 `WECHAT_8078_NOTICE_FIX.md`。新增隔离测试使用真实本地消息 API/提示去重实现与明确的宿主 fixture，不把桩测试当成微信实机验证。

1.0.1 最终签名 APK：`Hchat-WX8.0.78-API102-1.0.1-noticefix.apk`，5,230,301 字节，SHA-256 `91d2cb9dd4f42e2df8b3abfb350d907329f6680d805939a683132266c99ef36f`。Release/R8、主 DEX、现代 API 元数据、ARM64 ABI、v2 签名、与 1.0.0 同证书均已验证。新增 **22 项回归全部执行且通过（跳过0）**；已有 **56 项桥接断言**与 **12 项点歌测试**复跑通过。可用 `python3 scripts/run_notice_fix_tests.py --junit-jar '[JUnit4 jar]' --hamcrest-jar '[Hamcrest jar]'` 离线复跑新增测试。

覆盖安装后强制停止并重新打开微信，保持“防撤回”“显示撤回提示”开启，使用一条新消息触发撤回测试。既往未生成的提示不自动补写。

## 定制范围

- 基线：Hchat-alt-entry，提交 `596d8fe`。
- 模块名称：Hchat 8.0.78 专版。
- 安装包名：`h.Hchat.wx8078`；源码 namespace 保留 `h.Hchat`。
- 唯一宿主：`com.tencent.mm`，`versionName=8.0.78`、`versionCode=3180`，64 位主进程。
- 宿主 APK SHA-256：`41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba`。
- 模块使用真实 `io.github.libxposed:api:102.0.0`；不是把旧版 API82 的最低版本标签改成 102。现代入口为 `h.Hchat.ModernEntry`，元数据在 `META-INF/xposed/`。

注册表只保留设置入口、微信公共 API、聊天防撤回、朋友圈防撤回、QQ 点歌五个内部组件；用户可见功能仅后三项。原项目其它功能、脚本插件、Agent、终端等入口不安装、不在首页列出；保留的共享源码仅服务于原有编译与依赖关系。

## 使用

1. 安装本专版 APK，在支持 API102 的框架中启用模块，作用域选择微信。
2. 强制停止并重新打开微信。
3. 打开微信 → 我 → 设置 → **Hchat 8.0.78 专版**。
4. 首次进入沿用上游首次使用确认流程；按页面提示完成后重启微信，再开启需要的功能。
5. QQ 点歌页打开总开关，选择发送音乐卡片和/或歌曲语音。
6. `允许他人点歌的聊天` 使用原 Hchat 好友/群聊多选器，包含搜索、分组与已选项；保存后仅所选会话中的他人指令可触发。自己的指令按原 Hchat 逻辑始终允许。
7. 默认指令为 `点歌 歌名`。在当前聊天输入 `开启点歌` / `关闭点歌` 可快速修改允许名单；指令由发送按钮处理并插入本地提示。

支持的原有设置包括：保留自己撤回、撤回提示模板与时间格式；朋友圈与评论防撤回、保留标记、旧版主页；点歌的自定义触发词、自定义 AppID、拦截自己的指令、点歌人头像/昵称替换、`歌名&显示名` 自定义 singer。功能总开关默认关闭。

配置独立保存在微信私有数据目录下 `Hchat8078/`。音乐下载临时文件使用微信缓存目录，发送后清理。模块没有额外桌面配置 Activity；配置入口位于微信设置内。

## 8.0.78 适配改动

- `ModernEntry` 在首包/主进程/64 位校验后，于 `Application.attach(Context)` 读取真实包版本；仅 `8.0.78 (3180)` 继续初始化。
- `ModuleEntry` 从宿主 `ApplicationInfo.className` 定位实际 `onCreate` 的声明实现；完整生命周期结束后再后台初始化，避免只拦截 `Application` 基类而早于 Tinker 完成初始化。
- 旧 Hook 调用统一迁入模块自有 `h.Hchat.compat.xposed`，桥接到现代 interceptor chain；不加载 `de.robv.android.xposed`。
- Native 库加载优先使用 API102 `getModuleApplicationInfo().sourceDir` 提供的真实模块 APK 路径，避免依赖旧版 ClassLoader 的字符串格式或误选同源模块路径。
- 字符串相同的 Flutter SNS 开关存在内联副本，定位精确收敛到 `hi4.b.c()Z`，避免误 Hook `bk4.d.f/i`。
- AppMsg XML 发送入口收敛到 8.0.78 的 13 参签名，`MsgIdTalker` 使用 `(long,String)` 构造，第十三个 `String` 保持原生 12 参委托入口的默认值 `null`。
- 防撤回主体、消息数据库监听、音乐卡片、语音与联系人选择器复用 Hchat 实现。没有据物理 `delete` 的存在而扩大为全局禁止朋友圈删除。

静态证据与具体调用关系见 `WECHAT_8078_EVIDENCE.md`；现代桥接说明见 `LIBXPOSED_API102.md`。

## QQ 音乐接口

按用户附件移植：

1. GET `DoSearchForQQMusicDesktop`，键 `searchMusic`，保留 `uin`、`grp=1`、`num_per_page=1`，正确 JSON 转义与一次 URL 编码；兼容旧 `req` 响应键。
2. POST `MtLimitFreeSvr.Obtain`。
3. GET 歌词。
4. `ppurl` 非空走 `CgiGetTempVkey`，字段键为小写 `yun`；为空才走 `UrlGetVkey`，相对播放路径以原 `aqqmusic.tc.qq.com` 为基址；绝对 HTTP/HTTPS 播放地址保持原样。

GET 请求头、接口与封面/歌词主机沿用原附件。保留 30 秒超时，严格 HTTP200、1 MiB JSON 响应上限、Response 关闭；正常空列表与请求/解析失败区分处理。音乐卡片仍用 Hchat 的原生媒体 API，并保留设置中的 AppID。

目标 APK 的 manifest 设置 `usesCleartextTraffic=true`，其网络配置资源 `0x7f15005b` 对应 `r/b/b7.xml`，`base-config cleartextTrafficPermitted=true`。本次没有全局修改微信网络安全策略。独立 JVM 中调用实际客户端已通过一次公开歌曲的完整网络链路；这与微信内发卡片/语音是分开的验证层级。

## 本地构建

本次环境：ARM64 Ubuntu/proot、JDK21、Gradle9.7.1、AGP9.4.1、Kotlin2.4.20、compileSdk/targetSdk37、minSdk27。Release 保持 R8 与资源压缩。

Google Maven 下载的 Linux aapt2 是 x86_64，本次在 ARM64 机器上用 ARM64 原生 aapt2，通过命令行传入，不把本机路径写入通用 Gradle 配置。

SDK 路径放在未纳入源码交付的 `local.properties`；签名文件也留在本地。使用当前工作区构建时先设置以下环境变量（值来自自己的本地签名配置）：

```sh
export ANDROID_HOME=/root/android-sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_DATA=/data ANDROID_ROOT=/system
export HCAT_STORE_PASSWORD='[签名库密码]'
export HCAT_KEY_ALIAS='[证书别名]'
export HCAT_KEY_PASSWORD='[证书密码]'
export HCAT_APK_NAME=Hchat-WX8.0.78-API102-release.apk
sh ./gradlew :app:assembleRelease \
  --no-daemon --no-watch-fs --max-workers=1 -x lintVitalAnalyzeRelease \
  '-Dorg.gradle.jvmargs=-Xmx3072m -XX:MaxMetaspaceSize=768m -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -Dfile.encoding=UTF-8' \
  -Pandroid.aapt2FromMavenOverride='[ARM64 aapt2绝对路径]'
```

上游签名配置从 `app/keystore/。。.jks` 读取本地证书。源码归档排除签名库、密码、`local.properties`、Gradle缓存和构建输出。

## 1.0.0 签名产物（历史记录）

- 文件名：`Hchat-WX8.0.78-API102-release.apk`。
- 大小：5,232,053 字节。
- SHA-256：`dbb140b9cdca57eb28e9a7afec7f4a16922f267877091de48f38a56a8e60118b`。
- Release 构建（R8 与资源压缩开启）完成；最终产物包含主 `classes.dex`，共 5,955 个类定义。
- APK v2 签名校验通过，RSA2048；证书 SHA-256 为 `e5de4d79389ff7d27bfad011dfeb3093e3ac1975cdd3b8587cfbbbe4948fde29`。
- 检查通过：ZIP CRC、主 DEX、现代入口与核心类、API102 元数据、微信单一作用域、ARM64 ABI、旧 API 引用清除、API 类库 compileOnly 边界。
- 首轮 Gradle 客户端断连后曾产生缺少主 DEX 的中间打包结果；该结果未交付。重新运行 R8/打包后主 DEX 与最终签名均已复核。

## 已执行的隔离回归

- 用真实 API102 `classes.jar` 编译并运行现代桥接契约：**56 项断言通过**。
- 直接编译真实 `QQMusicClient.kt` 与 JUnit4 测试：**12 项测试通过**。
- 测试覆盖优先级、before/after、参数/结果/异常、递归、原始调用、卸载快照，以及搜索/Obtain/歌词/临时和普通Vkey、特殊字符编码、错误码、HTTP状态、超限响应与资源关闭。
- QQ 实际网络烟测：公开歌曲“晴天”搜索与播放地址链路成功，返回歌手周杰伦、歌词1388字符和有效封面字段；实际播放主机由接口返回。
- 目标 APK 17 个 DEX 的静态解析和校验通过；具体证据单独存档。

隔离 JVM 契约测试不覆盖 Android ART 的真实 Hook 安装、微信登录态、实际聊天/朋友圈同步、音乐卡片/语音发出和设置页渲染；这些项目列为安装启用后的真机回归项。本次不访问实际聊天数据库，也不代用户发送聊天消息。

回归命令：

```sh
python3 scripts/run_modern_bridge_tests.py --api-jar '[API102 classes.jar]'
python3 scripts/run_qq_music_tests.py
# 明确需要实时接口烟测时：
python3 scripts/run_qq_music_tests.py --live
```
