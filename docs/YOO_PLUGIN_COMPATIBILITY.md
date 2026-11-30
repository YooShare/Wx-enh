# Yoo / Hchat 旧脚本插件兼容修复记录

> 1.4.3/Code13兼容成果已交付；1.4.4继续修正用户实测暴露的动态Adapter继承接口遗漏及匿名类super父类记录。新增12项Adapter合同与原321项JUnit均通过；具体修复、协议移除和设备验收范围见 `YOO_144_ADAPTER.md`。此前各版APK保持原样，仍不把离线合同当作任意插件的全体真机验收。

## 2.0.2 配置持久化补充

2.0.2（Code20）修复有JVM时StringBuilder/StringBuffer误用不完整Rust替代对象、JNI字符串UTF-8/modified UTF-8混用及精确反射重载优先级；对唯一安全的大小写旧data目录提供逐引擎File构造兼容，保留pluginId、pluginDir与host所有者，不修改原插件／搬移／合并用户配置。真实解释器合成配置闭环16场景47项断言及独立路径47项通过，既有34+10+12项重新通过；完整language测试缺失corpus导致1项失败的边界保留。实现与设备未验证范围见[2.0.2说明](YOO_202_RELEASE.md)。

## 目标

本记录针对从旧项目迁入 `dev.yoo.wx8078` 后出现的脚本加载错误，例如：

```text
java.lang.NoSuchMethodException: java.lang.String.getAbsolutePath/0
private final String JAVA_PATH = pluginDir.getAbsolutePath();
```

修复范围是插件运行边界和迁移层，不读取、修改或执行用户插件文件，不启动真实微信。

## 已实现

### 1. 目录变量保持双契约

- `pluginDir`、`cacheDir`、`scriptDir` 仍然注入为字符串，保持旧 WA/Hchat 脚本的字符串拼接和 `length` 等行为。
- `pluginDirFile`、`cacheDirFile`、`scriptDirFile` 保持真实 `java.io.File`。
- 插件解释器启用逐引擎兼容开关：绝对路径字符串找不到自身成员时，受控交给 `File` 接收器；字符串自身已有方法优先，普通/raw `BshEngine` 不全局修改 `String`。
- 提供明确的 `*Path` 字符串别名。

### 2. 类名和快照边界

- 源码 token 预处理仍跳过字符串、字符和注释。
- `h.Hchat.*`、`dev.wxenh.*`、明确自有重命名类及其数组/嵌套形式，在解释器和已知反射入口做精确映射。
- 旧 `__hchat_*` 与新 `__yoo_*` 宿主保留变量双向绑定；用户普通变量不做全局替换。
- 生成旧 AST 子类时使用 JVM 解析后的真实 binary owner，避免旧 FQN 作为生成类父类描述符。
- 嵌套类名中的 `$` 不被字符串模板预处理误当作变量插值。

### 3. 经典 Xposed API

只映射当前模块真正提供的五个经典 owner：

- `XC_MethodHook`
- `XC_MethodReplacement`
- `XposedBridge`
- `XposedHelpers`
- `callbacks.XCallback`

包括已存在的嵌套类；未知 `de.robv.android.xposed.*` 类型不伪造。`XposedHelpers.findClass`、类名反射和加载器类名查找都经过同一精确映射边界。

### 4. 预编译 DEX/JAR/APK

`LegacyPluginDexCompat` 只处理加载副本，不改原文件：

- 重定位已知外部 API 的 type reference、父类、接口、字段、方法参数/返回值、数组、注解和真实指令引用；普通字符串常量、资源和 SO entry 原样保留。
- 多 DEX、重复类、损坏 checksum、路径穿越、ZIP 结构异常、大小/数量越界拒绝。
- 插件自身声明旧模块命名空间或经典 API 类时拒绝重定位，避免破坏 JNI、自校验或类身份。
- `LegacyPluginDexCache` 使用源 SHA-256、兼容 schema、目标 API 和输出内容哈希建立私有缓存；临时文件写入、完整回读、只读、原子发布。
- 原始 DEX/JAR/APK 文件始终保留，不能把“副本重定位”写成“原插件已被修改”。

## 离线验证结果

以下均为临时合成夹具或真实生产源码的离线检查，不是设备实测：

- 原有 Yoo namespace：23 项，全部通过。
- 经典 Xposed namespace：24 项，全部通过。
- 真实 Rust BeanShell/JVM 边界：原有 24 项 + 扩展 10 项，共 34 项，全部通过；覆盖目录变量、旧 AST 继承/重载、旧 import、反射/嵌套/数组类名、匿名 Consumer、真实生产 Hook 门面、281 个实际模板方法和 12 个实际回调 wrapper。
- DEX 结构化重定位：10 项，全部通过。
- 私有 DEX 缓存：6 项，全部通过。
- Rust `bsh-rs` lib/JNI：12 项通过；`bsh-jvm` classfile 参数分发：3 项通过。

这些测试没有证明：

- ART/Xposed 在真实设备上的 Hook 分发；
- 任意第三方 Xposed 方法、未知 WA 扩展或私有 JNI 符号；
- 用户现有 DEX 的自校验、native `FindClass`、签名检查和服务器依赖；
- 真实微信页面、数据库或用户插件任务行为。

本轮已修复并验证上述公共运行契约，不等于“任意历史插件100%兼容”已经成立。未列出的私有API、不同历史解释器格式、JNI或二进制协议，仍需取得对应插件与原运行环境后逐项验收；不能用这一批离线通过代替全体插件实测。
