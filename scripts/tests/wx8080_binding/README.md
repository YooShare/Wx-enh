# WX 8.0.78 / 8.0.80 离线 profile 与发布调用结构测试

入口：`python scripts/run_wx8080_binding_tests.py`。

直接编译当前生产 `WeChatHostProfile.java`、`HostLoadPolicy.java` 和 `YooHostScope.java`；从当前 `DexFinder.java` 原样提取 `resolveLocalMessageApi()`、`isLocalMessageInsertMethod(Method)`、`isLocalMessageCreateTimeMethod(Method)`、`hasLocalMessageApi()`，从当前 `YooModule.java` 原样提取保留的 `isSupportedHostVersion(String,long)`。

本旧套件使用**明确的 locator / 七成员 binding / capability preflight / 缓存保存边界**：只验证 finder 调用、校验、发布完整绑定、同步原七字段和重复调用结构。它不编译真实 `LocalMessageBinding` / `WxEnhLocalMessageLocator`。真实完整合同、字段语义/dirty 标记、调用边、唯一候选、描述符缓存和真实 Kotlin API 由 `python scripts/run_wxenh_local_binding_tests.py` 直接编译和执行；不能把本套件的最小七字段夹具当作该完整合同。

仍保留并执行的回归：

- 78/3180 和 80/3220 的完整精确 profile 映射；name/code 错配及未知/null 不产生已知 profile。
- 保留公开的已知合同查询；实际模块入口独立采用 `HostLoadPolicy`。有效未知宿主允许加载，再按各能力合同决定可用性；包名、64 位、精确进程集合和版本元数据继续受检。
- 两版原七字段签名、无参消息构造、实例单消息 long 插入、静态 registry、service 实现关系、h2 storage getter、clock 及逐项空值/错误 constructor。
- 全局 snapshot complete 和旧七字段不足以伪造 READY；只有 locator 返回已校验绑定才发布、同步、保存，已发布绑定避免重复查找/保存。
- 两版隔离 ClassLoader、交叉版本拒绝；wrong-return、static/instance 颠倒和 abstract 负向夹具。

`wx8078/`、`wx8080/` 是隔离编译的最小 Java 形状夹具。两版 `com.tencent.mm.storage.f9` 含义不同；不同 loader 提供不同定义。registry 的 Object 返回值只属于旧边界，不证明真实 service marker ABI。`support/` 标准反射与计数仅访问夹具，不执行微信代码。

本套件不覆盖真实 APK/DexKit/ART/Tinker、账户服务返回、UI 通知或数据库持久化。无 Gradle、Android SDK、JUnit、网络、APK 或签名访问。生成 harness、负向夹具和 class 只写本测试目录内的 `TemporaryDirectory` 并清理；结果只打印实际执行断言计数，任一失败以非零状态退出。
