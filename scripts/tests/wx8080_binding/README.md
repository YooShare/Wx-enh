# WX 8.0.78 / 8.0.80 离线绑定契约测试

入口：`python3 scripts/run_wx8080_binding_tests.py`。

## 实际生产源码范围

- 直接编译真实 `WeChatHostProfile.java` 和 `YooHostScope.java`。
- 从当前 `DexFinder.java` 用识别注释/字符串的括号提取器提取并原样编译 `resolveLocalMessageApi()`、`isLocalMessageInsertMethod(Method)`、`isLocalMessageCreateTimeMethod(Method)`、`hasLocalMessageApi()`；不复制或改写上述方法算法。
- 从真实 `YooModule.java` 提取并编译 `isSupportedHostVersion(String,long)`，静态检查入口包名常量与 profile 委托。
- 双版本改造已移除旧单版本 `LOCAL_MESSAGE_LOCATOR_VERSION`；测试真实 profile 的两个 locator version 字段，并检查真实 `saveLocalMessageCapability()` 引用活动 profile 的版本。该保存方法和 `ensureSnapshotLoaded()` 在 harness 内仅为计数桩，不测试 SharedPreferences 实际序列化、runtimeKey 或完整缓存恢复。

## 覆盖契约

- 8.0.78/3180 与 8.0.80/3220 的精确 profile 选择、关键映射、错配和未知/null 版本关闭；真实启动版本门一致。
- 主进程与 AppBrand0–4 白名单进程门，不以包名前缀放宽。
- 两版消息/存储、服务/registry、h2 storage getter、clock 的实际 binder 与 validator 方法体。
- `snapshotLoadResult=true` 模拟全量 complete 已命中时仍可修复缺失局部绑定；已标记 resolved 且真实 has 可用时避免重复类加载和 capability 保存。
- 两版交叉 classpath、空/null 绑定、错误类型 constructor 拒绝；精确空参消息构造器通过。
- 两版精确全名下的 wrong-return、static/instance 颠倒、abstract 负向签名；这些变体仅改变临时夹具，不改变被测生产方法。

`wx8078/` 和 `wx8080/` 是隔离编译的最小 Java 形状夹具。两版 `com.tencent.mm.storage.f9` 含义不同，分别装入独立临时 class 输出目录并由不同 ClassLoader 加载。`support/` 的 KavaReflector 使用标准反射并计数，不调用或加载真实微信；registry 的 `Object` 返回值仅为形状边界，不证明真实 `eq0.a` marker ABI/继承关系。

## 验证边界与运行

本 runner **不覆盖 Kotlin SwipeQuote/FakeScanCamera validators**，不证明真实 APK 的 DEX 映射、DexKit、ART 行为、真实微信方法执行、UI 通知、服务返回值 ABI 或数据库持久化；需另行 APK 静态证据和设备验证。成功时仅打印实际运行的断言计数，任一失败均抛异常并使进程非零退出，不静态输出 PASS 数量。

补充入口 `python3 scripts/run_wxenh_binding_validator_tests.py` 会独立抽取并原样编译当前生产的完整行、payload 行、item、quote、QBar 与 SNS router 六个 Kotlin validator，实际反射临时 Java 方法并执行接受/拒绝判断；含两个宿主 profile、static/abstract/错误返回、逐参数错误与未知宿主等负向场景。真实 `WeChatHostProfile.java` 直接编译，Context/DexFinder 仅为提供 profile 的最小边界。这只证明六个函数的声明校验，不代表完整 feature、缓存生命周期、HookRegistry、ART 或页面行为通过。

不需要 JUnit、Android SDK 或联网；使用本地 `javac`/`java`，不运行 Gradle。可用 `JAVA`、`JAVAC` 环境变量指定已有命令包装器。生成的 harness、负向夹具和 class 只写临时目录，结束后由 `TemporaryDirectory` 清理。交付本脚本的子代理没有执行测试、构建或 shell；测试由父侧按上述命令执行。
