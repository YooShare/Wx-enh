# Wx-enh / Yoo 命名空间与迁移边界

## 当前身份与历史基线

最近正式版为3.0.7（Code44），当前未发布[部分兼容改造](WXENH_RUNTIME_COMPATIBILITY.md)仍沿用 `dev.yoo.wxenh` 安装身份和签名，不重新迁名、创建配置目录或改写用户插件。未知版本可尝试加载不等于取得78/80的精确绑定。资源Context与配置路径兼容仍保留pluginId及目录所有权；本次不改命名空间、JNI或用户设置入口。下文2.0.x及更早版本记录是历史基线。

## 2.0.0 安装身份基线

2.0.0（Code 18）建立安装 applicationId `dev.yoo.wxenh`。当前适配范围见[README](../README.md#当前适配范围)；当时未知或名称/Code交叉错配版本整体拒绝；当前未发布策略见上文。Android namespace、自有实现、公开 API 及 JNI 命名保持 `dev.yoo.*`；配置根仍为 `Yoo8078/`，插件仍在宿主媒体根的 `Yoo/脚本插件`。2.0.0 Release APK 当时已完成签名/结构核验，**设备回归尚待完成**；不以旧版测试或签名记录充当本版验证结果，见[2.0.0说明](YOO_200_RELEASE.md)。

旧源码、旧AST和DEX只在列明的解释器/DEX外部引用边界处理，不进行任意全文替换或虚假ClassLoader别名。兼容范围与限制见[插件兼容说明](YOO_PLUGIN_COMPATIBILITY.md)。下列 1.3.x / 1.4.x 身份和验证记录保留为历史，不回写为 2.0.0 的事实。

## 1.4.1 内部命名沿革

1.4.1 将本项目自有生产实现、框架入口、UI/业务辅助类及其测试统一到 `dev.yoo.*`；不改变应用ID、对外脚本API、功能ID、配置basename、设置页显示名、布局或功能回调。核心界面仍显示 **Wx-enh**。公开脚本API仍以 `dev.yoo.hooks.api.*` 为准，历史 `1.4.0` APK/源码及其映射记录不回写。

1.4.1时，框架元数据 `java_init.list` 改为注册 `dev.yoo.runtime.YooModule`，该类直接继承 API102 `XposedModule`；当时微信 `8.0.78（3180）` 版本门、进程门及初始化时序不变。当时微信设置页入口限定8.0.78目标：只通过现代 `SettingItem` / `MainSettingsUI` 动态定位、排序和点击链；移除目标 APK 不存在的旧 `SettingsUI` / Preference 探测分支。现代入口仍显示 `Wx-enh`，仍挂入原设置项链并调用原 Miuix 页面，QuickTerminate 加号菜单独立且保持。

脚本源码预处理器增加精确的旧 `dev.wxenh.*` 到 `dev.yoo.*` 包 token 与已重命名自有符号映射；只作用于解析中的源码token，不改用户文件、字符串、字符或注释。这个读时迁移不承诺旧反射字符串、DEX 或加密 AST 兼容。

## 1.3.x–1.4.1 历史身份

下表记录当时安装包名和自有源码/API命名空间的变化，不代表 2.0.0 继续沿用 `dev.yoo.wx8078` 的安装身份：

| 项目 | 1.3.x | 1.4.0 | 1.4.1 |
| --- | --- | --- | --- |
| 应用ID | `h.Hchat.wx8078` | `dev.yoo.wx8078` | `dev.yoo.wx8078`（可更新1.4.0） |
| Android namespace | `h.Hchat` | `dev.yoo` | `dev.yoo` |
| 自有公共API | `h.Hchat.hooks.api.*` | `dev.yoo.hooks.api.*` | `dev.yoo.hooks.api.*` |
| 自有实现包 | `h.Hchat.*` | `dev.wxenh.*` 与 `dev.yoo.*` | `dev.yoo.*` |
| 框架加载入口 | `h.Hchat.ModernEntry` | `dev.wxenh.runtime.WxEnhModule` | `dev.yoo.runtime.YooModule` |
| 配置根 | `Hchat8078` | `Yoo8078` | `Yoo8078` |
| 插件目录 | `Hchat/脚本插件` | `Yoo/脚本插件` | `Yoo/脚本插件` |
| Native crash库 | `libhchat_crash.so` | `libyoo_crash.so` | `libyoo_crash.so` |
| crash JNI导出 | `Java_h_Hchat_crash_NativeCrashBridge_nativeInstall` | `Java_dev_yoo_crash_NativeCrashBridge_nativeInstall` | `Java_dev_yoo_crash_NativeCrashBridge_nativeInstall` |

第三方 `me.yun.*`、`bshrs.*`、`me.hd.wauxv.*`、`com.highcapable.*`、`org.luckypray.*` 和微信目标类保持真实全名。

## 安装与签名

2.0.0 的 `dev.yoo.wxenh` 与此前 `dev.yoo.wx8078`、更早 `h.Hchat.wx8078` 均是不同 applicationId，**不是覆盖安装**。请先保留备份并在模块框架停用旧包，再安装、启用新包并选择微信作用域，彻底重启微信；不要同时启用不同 applicationId 的旧模块，不要删除配置或用户插件来切换身份。旧包独立私有目录的 Android 权限不会因同签名自动开放给新包。

源码由 `BuildConfig.APPLICATION_ID` 解析模块 Context，框架入口仍注册 `dev.yoo.runtime.YooModule`；安装身份、自有类型名及宿主数据路径分别管理。`LegacyNames` 中更早和上一代 applicationId 只记录历史身份，不提供跨沙箱数据访问权限。

历史1.4.0首次引入 `dev.yoo.wx8078`；1.4.1沿用1.4.0的applicationId和签名，因此当时可覆盖更新1.4.0。保留这段历史说明不代表2.0.0仍可覆盖旧包。

## 配置与插件文件

`YooStorage` 使用宿主Context。微信内运行时，配置通常仍在微信dataDir中，配置根保留为 `Yoo8078`。仅在同一宿主目录可读取旧根时，用FastKV旧文件名读取受支持的SharedPreferences值，写入新名的缺失键；新值优先，旧源不执行edit，不复制单个原始KV文件。完成标记与值提交，失败报告并撤除内存完成标记。模块独立Context和微信Context的数据目录仍然隔离。

`LegacyPluginDirectory` 在加载解释器前承接可访问的旧插件树。只复制缺失文件，保留同名新内容和全部旧源；使用进程锁/FileLock、排他创建、字节核验、符号链接/路径边界检查与故障清理。插件源码、配置和资源内容不作磁盘文本替换。运行时在已有插件加载时不再迁移目录；每媒体根每进程仅尝试一次。迁移失败的旧源保留，可在处理冲突后重启再尝试。

配置备份新导出使用 `YooConfigBackup`；导入同时识别旧格式并映射旧配置文件名。插件ZIP新导出使用Yoo manifest/format；旧manifest与format仍可读取。

## 脚本/API与JNI

新插件应导入：

```java
import dev.yoo.hooks.api.model.WeChatMessage;
import dev.yoo.hooks.api.core.WeChatApis;
```

真实预处理器在解释/语法校验的统一入口转换旧源码token中的命名空间和明确自有类名，跳过字符串、字符和注释。它不改写磁盘插件文件。1.4.3进一步在插件解释器边界对受控绝对路径String/File属性、旧AST类解析、旧保留变量、已知类名反射和五类经典Xposed owner提供兼容；预编译DEX/JAR/APK只对外部已知API类型引用在私有副本中做结构化重定位，不改用户源/原包。模块自有类定义、未知经典类、原生JNI符号、任意反射字符串和未列出的第三方二进制协议仍不能由通用迁名保证兼容。

历史1.4.0的crash库曾从C源码重新构建，Java包、SONAME、加载器库名和JNI导出同步，而非直接改写旧SO字符串。2.0.0不因 applicationId 变化再次改动这些命名；不能把历史Rust/DexKit/Silk或crash库的字节核对记录当成本版最终产物验证。

## 构建验证与历史证据

- `app/compat/public-api-1.1.0.map` 是不可变历史签名基线。
- `scripts/generate_yoo_public_mapping.py` 从它生成独立 `public-api-yoo-1.4.0.map`，只转换自有owner和类型描述符；ProGuard引用新映射。
- `scripts/verify_yoo_abi.py` 对比真实旧/新APK，按迁名后的owner、参数/返回/字段类型与static/instance身份检查原45类、1,322成员。它拒绝空库存和新包残留旧owner；严格库存沿用历史三个例外，其余原始差异保留。
- `scripts/verify_yoo_declared_api.py` 单独审计优化器差异，只有精确mapping条目标明为`$r8$lambda`且实际DEX具备ACC_SYNTHETIC/非bridge标志时才分类。1.4.0严格比较的92个名称差异均属于这些包装方法；当时45类、1,207个非包装成员全部匹配。1.4.1实际库存和逐项结论记录在对应历史交付证据，不能照抄旧构建的优化器方法名。它不是把任意短名字或synthetic成员通配忽略，`$default`、`access$`和真实bridge成员仍检查。
- 该结果是“迁名后的声明契约保留”，不是旧二进制ABI兼容声明。
- 历史验证脚本、1.3.x交付记录、真实上游URL和许可保留原名。旧名称也保留在明确的legacy导入常量及其测试样本中，不把这些读边界混同于当前安装身份。

历史源码迁移工具先备份、再检查目标冲突及源字节；迁移后的业务源码与最终APK分别回读。1.4.x历史验证结论及签名基线保持原样，不回写成2.0.0结果。2.0.0构建、签名和设备验收范围以对应新版记录为准；改名不代表性能提升，APK构建也不代表真实设备行为已验证。
