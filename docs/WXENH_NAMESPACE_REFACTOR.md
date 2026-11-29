# Wx-enh / Yoo 命名空间与迁移边界（1.4.0）

## 当前身份

用户明确要求更换安装包名和自有源码/API命名空间。本版不再沿用1.3.x的旧包二进制身份：

| 项目 | 1.3.x | 1.4.0 |
| --- | --- | --- |
| 应用ID | `h.Hchat.wx8078` | `dev.yoo.wx8078` |
| Android namespace | `h.Hchat` | `dev.yoo` |
| 自有公共API | `h.Hchat.hooks.api.*` | `dev.yoo.hooks.api.*` |
| 配置根 | `Hchat8078` | `Yoo8078` |
| 插件目录 | `Hchat/脚本插件` | `Yoo/脚本插件` |
| Native crash库 | `libhchat_crash.so` | `libyoo_crash.so` |
| crash JNI导出 | `Java_h_Hchat_crash_NativeCrashBridge_nativeInstall` | `Java_dev_yoo_crash_NativeCrashBridge_nativeInstall` |

产品装配、微信8.0.78专用功能和UI实现仍在已有 `dev.wxenh.*`，它们本身没有Hchat名称，不为改名再做无关迁移。第三方 `me.yun.*`、`bshrs.*`、`me.hd.wauxv.*`、`com.highcapable.*` 和微信目标类保持真实全名。

## 安装与签名

同一证书不代表不同applicationId可覆盖安装。1.4.0为新应用身份；应停用旧模块，启用新包并选择微信作用域，然后重启微信。不要同时启用新旧模块。旧包私有目录的Android权限不会因同签名自动开放给新包。

## 配置与插件文件

`YooStorage` 使用宿主Context。微信内运行时，配置通常仍在微信dataDir中，新根为 `Yoo8078`。仅在同一宿主目录可读取旧根时，用FastKV旧文件名读取受支持的SharedPreferences值，写入新名的缺失键；新值优先，旧源不执行edit，不复制单个原始KV文件。完成标记与值提交，失败报告并撤除内存完成标记。模块独立Context和微信Context的数据目录仍然隔离。

`LegacyPluginDirectory` 在加载解释器前承接可访问的旧插件树。只复制缺失文件，保留同名新内容和全部旧源；使用进程锁/FileLock、排他创建、字节核验、符号链接/路径边界检查与故障清理。插件源码、配置和资源内容不作磁盘文本替换。运行时在已有插件加载时不再迁移目录；每媒体根每进程仅尝试一次。迁移失败的旧源保留，可在处理冲突后重启再尝试。

配置备份新导出使用 `YooConfigBackup`；导入同时识别旧格式并映射旧配置文件名。插件ZIP新导出使用Yoo manifest/format；旧manifest与format仍可读取。

## 脚本/API与JNI

新插件应导入：

```java
import dev.yoo.hooks.api.model.WeChatMessage;
import dev.yoo.hooks.api.core.WeChatApis;
```

真实预处理器在解释/语法校验的统一入口转换旧源码token中的命名空间和明确自有类名，跳过字符串、字符和注释。它不改写磁盘插件文件。字符串反射旧类名、预编译DEX或旧加密AST不能由源码token转换保证兼容，需更新源代码并重新编译。

crash库已从C源码重新构建，Java包、SONAME、加载器库名和JNI导出同步；不是对旧SO字符串直接改写。Rust/DexKit/Silk三个第三方核心库继续按原文件字节核对。

## 构建验证与历史证据

- `app/compat/public-api-1.1.0.map` 是不可变历史签名基线。
- `scripts/generate_yoo_public_mapping.py` 从它生成独立 `public-api-yoo-1.4.0.map`，只转换自有owner和类型描述符；ProGuard引用新映射。
- `scripts/verify_yoo_abi.py` 对比真实旧/新APK，按迁名后的owner、参数/返回/字段类型与static/instance身份检查原45类、1,322成员。它拒绝空库存和新包残留旧owner；严格库存沿用历史三个例外，其余原始差异保留。
- `scripts/verify_yoo_declared_api.py` 单独审计优化器差异，只有精确mapping条目标明为`$r8$lambda`且实际DEX具备ACC_SYNTHETIC/非bridge标志时才分类。严格比较的92个名称差异均属于这些包装方法；45类、1,207个非包装成员全部匹配。它不是把任意短名字或synthetic成员通配忽略，`$default`、`access$`和真实bridge成员仍检查。
- 该结果是“迁名后的声明契约保留”，不是旧二进制ABI兼容声明。
- 历史验证脚本、1.3.x交付记录、真实上游URL和许可保留原名。旧名称也保留在明确的legacy导入常量及其测试样本中，不把这些读边界混同于当前安装身份。

源码迁移工具先备份、再检查目标冲突及源字节；迁移后的业务源码与最终APK另行回读。所有功能、构建、签名与设备验收结果以1.4.0交付报告为准；改名不代表性能提升，也不代表真实设备行为已自动验证。
