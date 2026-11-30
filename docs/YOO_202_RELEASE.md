# Wx-enh 2.0.2：WA风格插件配置持久化兼容

版本为 **2.0.2 / Code 20**，包名仍为 `dev.yoo.wxenh`，沿用2.0.0/2.0.1签名。当前适配范围见[README](../README.md#当前适配范围)；ARM64/API102要求、宿主精确版本门、菜单功能范围、视频号调度和消息接口保持不变。

## 现象和证据

用户提供只读Bot归档，反馈两版微信中的配置弹窗修改API、Key、人设、开关后无法保存，亦无法读取data。归档仅静态检查；未运行完整Bot、未调用其接口、未公开或复制其data配置值。

原插件的三参数get/put方法自行使用`java.io.File`、UTF-8 reader/writer和JSONObject存JSON，不是模块二参数`config.prop`API。Read使用StringBuilder按行拼接后调用`substring(1)`；get/put又以空catch忽略异常。设置页的嵌套点击→Runnable最终调用这些方法。

### 已复现的解释器缺陷

1. **Java宿主仍使用不完整Rust builder替代对象。** 原替代对象缺少`substring`，真实Rust/JNI最小合成探针能建文件，却在读取时抛`No such method: substring() on StringBuilder`。本版在有JVM时构造真实Java StringBuilder/StringBuffer，保留完整方法、UTF-16索引、CharSequence、真实类身份及fluent返回；无JVM模式继续使用原Rust替代对象。
2. **JNI字符串把标准UTF-8当作modified UTF-8。** 合成Emoji用例暴露长度／回传损坏风险，旧路径还删除NUL。本版bsh-jvm使用NewString/GetStringChars/GetStringLength的UTF-16边界，与已有bsh-rs入口保持同类语义，验证中文、补充平面字符、换行和NUL的配置往返。
3. **反射精确类型不优先于Object。** 桌面org.json夹具包含JSONObject(String)/JSONObject(Object)，旧桥会将JSON文本错误当bean而得到空字段。本版让实际Class精确匹配优于可赋值父类。该负例在桌面夹具中确定复现；没有把它冒充为已验证的Android JSONObject构造器表或本机Bot独立根因。

不把未证明的闭包丢失、回调ABI或存储权限猜测改成大范围修复。嵌套有类型listener→被捕获Runnable→多字段JSON合并→新解释器读取已用真实生产桥与Rust JNI验证。

## 旧data路径兼容

归档实际为`Bot/data/bot/...`，运行时公开pluginId来自实际插件文件夹名`Bot`。在区分大小写的文件系统中，直接拼`data/Bot`不会读取`data/bot`；该差异独立于builder问题。公开ID不能为迁就目录而全局小写，否则会破坏菜单、Hook、重载、缓存及生命周期所有者。

本版新增逐引擎`PluginDataPathCompat`，在Environment绑定时检查data目录元数据：

- pluginId、pluginDir、所有者身份、插件源文件与已有data文件不改；不复制、移动、重命名或合并JSON。
- 只有唯一安全、大小写同名的旧data直接子目录，并且精确目录缺失或真正为空时，才在本引擎的`java.io.File`构造边界重定向该根及其后代。
- 支持File(String)、File(String,String)、File(File,String)，其它路径／签名不动。原Bot恰先构造File再交给输入输出流，因此覆盖其已确认路径。
- 两处都有数据返回CONFLICT，不猜哪份更新；多个候选返回AMBIGUOUS；符号链接／越界／检查异常返回UNSAFE。初次绑定时模块以HLog记录未启用状态，不输出配置值。冲突不等于已自动修好旧数据，需用户选择权威目录。
- 别名逐引擎保存并复查目录身份、精确目录新内容、子路径符号链接及`..`。原始/raw引擎不注册映射，全局Java IO不改。

这是兼容映射，不是IO沙箱；不承诺阻止恶意并发文件系统竞态。直接FileInputStream(String)、URI、第三方IO库或不经过上述File构造的路径不在自动别名范围。Android文件系统不支持必要属性时失败关闭，需设备验收，不应静默声称已兼容。

## 实际离线验证

- 真实生产Java桥／RustScriptInterpreter／Environment／预处理器和真实Rust JNI，提取生产Runtime的六个二参配置wrapper：16个合成场景、47项断言通过。包括嵌套有类型点击与Runnable保存、API／Key／人设的虚构值、开关与数值、多字段合并、关闭后新解释器读取、既有合成JSON、Unicode／NUL、两参／三参重载隔离、实际builder类、非法索引及旧data路径完整读改存闭环。
- 独立编译真实PluginDataPathCompat：47项断言通过，覆盖三种构造、精确目录／唯一别名／冲突／歧义、链接、遍历拒绝、无磁盘写入等。
- 既有真实Rust JNI运行时34项、延迟回调10项、Adapter12项，以及源码／进程守卫通过；接线后已重新执行，不以接线前结果代替。
- Rust库级单测3+12+10项通过。完整language集运行23项，其中22项通过，原modern_syntax_corpus因仓库缺少tests/corpus文件报ENOENT；保留失败记录，未删除用例或把全套标成PASS。无JVM builder等已有用例通过。
- Android ARM64解释器库已离线重建，ELF64/AArch64、16KB LOAD对齐、JNI导出集合与2.0.1一致、系统依赖集合不变且均可由NDK API28解析。只替换libbsh_rs.so，其余native保留。

不加载／执行用户Bot，不发消息、不读真实聊天数据库、不调用用户API；Java宿主夹具不是Android ART、LSPosed或微信UI验收。两版微信共享这一解释器修复，但尚未在两版设备中打开真实弹窗验收。不能保证任意未知WA扩展、第三方JNI或恶意插件均兼容。

## 构建和安装边界

用户已明确允许本次本地离线Release/R8构建2.0.2/Code20。最终Manifest、签名、哈希、公开声明和打包结果以随APK交付的验证记录为准，不把2.0.1旧APK当作本次产物。

最终离线Release/R8已构建并验签通过：2.0.2/Code20、`dev.yoo.wxenh`、4,356,901字节，APK SHA-256为`18f71e3cdb17843ba4dad363ef475ad534284cf1c22a4e0995ad31c6a6e9457c`。与2.0.1同证书，788份冻结构建输入一致，修复后native字节已进入APK，实际DEX四处接线检查通过。选定2.0.1的1215项声明保留、历史1207项保留；严格历史比较仍FAIL，不抹去native演进或把它称任意二进制ABI保证。

JNI字符串回传使用Rust字符串模型；本次没有扩展成可保留任意孤立UTF-16代理项的Java char模型，不把完整字符串的Emoji往返测试误称为全部char语义验证。

同包同签名覆盖升级，保留微信和插件数据；升级后彻底停止并重开微信，在设置里修改一项无敏感性的开关保存、关闭再开并重启验证。若出现CONFLICT等诊断，先备份并确认哪份data权威，勿擅自删除或合并。

未经本次另行授权不登录GitHub、不推送、不建标签／Release、不触发Actions；先交付APK，再单独询问远端同步。
