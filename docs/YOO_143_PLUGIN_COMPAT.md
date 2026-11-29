# Wx-enh / Yoo 1.4.3：Hchat旧插件兼容补强

版本：`1.4.3-yoo-wx8078-api102`，Code 13，`dev.yoo.wx8078`，微信8.0.78（3180）ARM64 / libxposed API102。

## 用户问题

从 Hchat 迁入的插件执行 `pluginDir.getAbsolutePath()` 时，旧运行时注入的是字符串路径，因此在 BeanShell 报 `String.getAbsolutePath()` 不存在。插件源文件没有被改写，也没有运行用户提供的 Bot 插件来“定点修”。

## 改动范围

- 保留字符串变量 `pluginDir/cacheDir/scriptDir` 和全部原字符串方法；保留对应 `*File` 真正File对象。仅 Yoo 插件解释器开启逐引擎兼容：绝对路径字符串调用其自身没有的File属性/方法时才委派给 `java.io.File`。普通裸 `BshEngine` 不受影响。
- 旧 `h.Hchat.*` / `dev.wxenh.*` 和明确已迁名自有类在解析、旧AST继承及限定反射入口精确映射；源码/快照原字节不做全局文本替换，保留旧字符串数据。`__hchat_*` 宿主内部保留变量与当前名称双向绑定。
- 已知经典 Xposed 五类 owner（hook、replacement、bridge、helpers、callback及其嵌套类）精确迁入模块现有兼容门面，覆盖经典导入、类名反射和Hook句柄。本功能没有无限扩充并不存在的经典 Xposed 方法。
- 对可验证的预编译 DEX/JAR/APK 类型引用，用 dexlib 结构重写私有加载副本，不改插件原件或资源/普通字符串/SO；未识别结构、模块旧命名空间类定义、重复/损坏归档均拒绝，而非猜测兼容。`loadDex` 使用内容寻址、Schema/API隔离和只读私有缓存。
- 修复 Rust 生成 Java 子类转发方法参数数组索引错误；修正 JNI 挂起异常时提取 Throwable 的顺序。两项是独立复现到的解释器边界错误。

未动朋友圈、防撤回、顶栏、点歌配置与接口，不更新或运行用户插件，不读取真实微信数据库。

## 验证

- Hchat 基线：Git 提交 `596d8fe8b5297f8dd14b48416111d310e3b75238` 提取的176个脚本/API历史文件只读对照。
- 真实 Rust JNI + 生产解释器/Bridge + 实际 API102兼容门面：**34 JUnit**，旧24项未改，新增10项；覆盖用户报错、String/File双语义、源码与加密旧AST、旧类名反射/数组/嵌套/继承/重载、281个生产bootstrap声明、12个生产回调模板、匿名Consumer、真实Hook facade before/after/replacement/Unhook。真实 Rust `bsh-rs` 12项和 `bsh-jvm` 3项unit tests亦通过。
- 经典Xposed namespace独立24项和原namespace 23项均通过。
- 结构化DEX引用迁移 **10项**、私有加载缓存 **6项**通过；两个测试均为合成字节/临时目录，不代表ART已成功加载任意真实插件。
- 原有247项JUnit（其中已包含23命名空间、34迁移、8本地插件）与新增74项兼容JUnit合计 **321个不同测试**通过；另11组点歌Runtime检查、Rust12+3项、桥接/生命周期/UI/身份/日志检查分别记录，不混入JUnit总数。`git diff --check`通过。
- Android `aarch64-linux-android` release native以Rust1.75、NDK27.2及ARM64 LLD构建；实际APK内库与生成字节一致，ELF AArch64、17项Java JNI与全部动态导出保留，LOAD对齐16KB，不新增外部动态符号。除Rust库外其它native与Code12相同。
- 正式Release/R8构建和v2同证书签名核验通过；753份冻结输入与最终源码一致。39份朋友圈生产源仍与用户实测正常的1.4.1逐字节相同，顶栏和点歌生产代码与Code12不变。
- 原API的45类、1207成员完整保留；当前库存46类，新增5个兼容成员已精确列出。不可变raw检查器仍记录FAIL（新增入口、R8包装器与预期Rust字节变化），原始结果不覆盖；额外精确差异检查通过，不宣称任意旧二进制ABI稳定。

## 最终安装包

- 版本：1.4.3 / Code13，APK大小4,357,957 bytes。
- APK SHA-256：`cc5821a9f7c36a3c6a02f96abc827e48a801941dad9bd43b58f3bb7ea490891b`。
- v2证书SHA-256：`e5de4d79389ff7d27bfad011dfeb3093e3ac1975cdd3b8587cfbbbe4948fde29`，与Code12相同。
- 本次1.4.3仅为旧插件兼容修复；不包含已撤销版本的SNS实验改动。

## 明确边界

单机离线测试没有在微信 ART/Xposed上运行，也没有执行任何真实插件；所以不能声称“任意插件所有调用在真机100%兼容”。无法通用保证包含以下内容的旧插件：DEX/JAR的Java反射类名字符串、自定义JNI `FindClass` / 硬编码签名、插件自校验或签名校验、未纳入兼容清单的外部Xposed helper、插件自带/互相冲突的module类定义，以及第三方库/服务器行为。这类插件需用各自实际文件和需求单独验收。未知旧模块类定义会被明确拒绝，避免加载错误父类或破坏JNI二进制契约。

设备验收时请先停用旧实例，再启用1.4.3并选择微信作用域；使用插件副本验证 `pluginDir.getAbsolutePath()`、普通字符串操作、旧Hook回调/Unhook以及各插件自有DEX/JNI行为。不要同时启用不同 applicationId 的旧模块。
