# WX 8.0.78 / 8.0.80 离线绑定契约测试

入口：`python3 scripts/run_wx8080_binding_tests.py`。

## 实际生产源码范围

- 直接编译真实 `WeChatHostProfile.java`、`WeChatHostCompatibility.java` 和 `YooHostScope.java`。
- 从当前 `DexFinder.java` 用识别注释/字符串的括号提取器提取并原样编译 `resolveLocalMessageApi()`、`isLocalMessageInsertMethod(Method)`、`isLocalMessageCreateTimeMethod(Method)`、`hasLocalMessageApi()`；不复制或改写上述方法算法。
- 从真实 `YooModule.java` 提取并编译 `isSupportedHostVersion(String,long)`，静态检查入口包名常量与独立加载策略委托，不能将Profile不可用等同于模块不加载。
- 双版本改造已移除旧单版本 `LOCAL_MESSAGE_LOCATOR_VERSION`；测试真实 profile 的两个 locator version 字段，并检查真实 `saveLocalMessageCapability()` 引用活动 profile 的版本。该保存方法和 `ensureSnapshotLoaded()` 在 harness 内仅为计数桩，不测试 SharedPreferences 实际序列化、runtimeKey 或完整缓存恢复。

## 覆盖契约

- 8.0.78/3180 与 8.0.80/3220 的精确 profile 选择、关键映射、错配/未知/null不能得到Profile；实际加载门则独立接受有效未知版本与正Code，不将其冒充已验证宿主。空版本或非正Code仍拒绝。
- 主进程与 AppBrand0–4 白名单进程门，不以包名前缀放宽。
- 两版消息/存储、服务/registry、h2 storage getter、clock 的实际 binder 与 validator 方法体。
- `snapshotLoadResult=true` 模拟全量 complete 已命中时仍可修复缺失局部绑定；已标记 resolved 且真实 has 可用时避免重复类加载和 capability 保存。
- 两版交叉 classpath、空/null 绑定、错误类型 constructor 拒绝；精确空参消息构造器通过。
- 两版精确全名下的 wrong-return、static/instance 颠倒、abstract 负向签名；这些变体仅改变临时夹具，不改变被测生产方法。

`wx8078/` 和 `wx8080/` 是隔离编译的最小 Java 形状夹具。两版 `com.tencent.mm.storage.f9` 含义不同，分别装入独立临时 class 输出目录并由不同 ClassLoader 加载。`support/` 的 KavaReflector 使用标准反射并计数，不调用或加载真实微信；registry 的 `Object` 返回值仅为形状边界，不证明真实 `eq0.a` marker ABI/继承关系。

## 验证边界与运行

本 runner **不覆盖 Kotlin SwipeQuote/FakeScanCamera validators**，不证明真实 APK 的 DEX 映射、DexKit、ART 行为、真实微信方法执行、UI 通知、服务返回值 ABI 或数据库持久化；需另行 APK 静态证据和设备验证。成功时仅打印实际运行的断言计数，任一失败均抛异常并使进程非零退出，不静态输出 PASS 数量。

补充入口 `python3 scripts/run_wxenh_binding_validator_tests.py` 独立抽取并原样编译完整行、payload行、item、quote、QBar与SNS router六个主validator及其动态结构helpers和SNS raw-buffer守卫（共20个方法体），直接编译真实`WeChatHostProfile.java`。保留78/80逐参数、static/abstract/错误返回和跨Profile拒绝，增加改名动态结构、消息字段缺失/静态、View歧义、Nullable有/无和唯一候选消歧正反例。Context/DexFinder、KavaReflector只提供JVM元数据边界，**不执行真实DexKit字符串搜索、调用/字段边或完整locator**；不代表缓存生命周期、ART或页面行为通过。

`python3 scripts/run_future_host_compat_tests.py` 另直接编译实际加载策略、描述符缓存和Feature/Manager，覆盖独立schema升级、宿主失效、部分列表拒绝和逐功能失败关闭。内存prefs与DexMethod显式注册表不证明Android持久化或真实DexKit解析，scheduler只是计数边界；未执行实际有限重试。

不需要 JUnit、Android SDK 或联网；使用本地 `javac`/`java`，不运行 Gradle。可用 `JAVA`、`JAVAC` 环境变量指定已有命令包装器。生成的 harness、负向夹具和 class 只写临时目录，结束后由 `TemporaryDirectory` 清理。交付本脚本的子代理没有执行测试、构建或 shell；测试由父侧按上述命令执行。
