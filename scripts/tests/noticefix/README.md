# 撤回提示的离线 JVM 消息语义回归

入口：`python scripts/run_notice_fix_tests.py`。使用真实 JUnit4/Hamcrest，不提供测试引擎替身，不联网或执行 Gradle。

同一次编译直接使用生产 `WeChatLocalMessageApi.kt`、`WeChatMessageTypes.kt`、`RecallNoticeDelivery.kt`、`LocalMessageBinding.java` 与 `WeChatHostProfile.java`。JUnit4 原样执行 `WeChatLocalMessageApiTest` 的 14 项和 `RecallNoticeDeliveryTest` 的 8 项；本轮没有修改测试源或删减语义断言。suite 统计实际 `@Test` 数量，任何 assumption、ignore 或运行数量不符均使进程失败。

覆盖原有时间归一化、精确毫秒位置、原生 setter 顺序、status=6、flag 原值 `|8`、真实 rowId 返回、失败因果链、每个 setter 失败先于服务获取、服务/存储缺失、账号切换、server-ID 行身份核验和防重复插入。`g9.U3` 是本夹具绑定的 server-ID 入口；同签名 `O3` 继续作为独立计数的 msgSeq 诱饵。

夹具边界：

- `DexFinder` 构造时预建带时钟/不带时钟的完整不可变绑定，表示后台定位已完成；真实 API 回调只消费已发布绑定。旧控制字段 `clockEnabled`、`bindingsEnabled` 只选择预建快照，无扫描或宿主业务调用。
- 此 classpath 仅供应 8.0.80 的 `f9` 消息 / `g9` 存储。旧测试把 profile 控制字段改为 null 时，夹具撤销其已发布的已知快照，表示没有新的有效定位结果；这不是生产版本门。未知 profile 持有完整动态合同的正向行为，由 `run_wxenh_local_binding_tests.py` 编译真实 API 独立执行。
- `gp3.c4` 继承空 marker `eq0.a`，registry 返回 marker 类型，以满足真实结构合同。可注入 Object 状态保留错误服务回归，错误对象在 registry 返回处抛异常并由真实 API 记录；这不证明真实宿主服务 ABI 或账户状态。
- 宿主消息、存储、clock、registry 和 marker 均为 Java 夹具，不模拟完整 ORM、ART、原生通知或数据库持久化。生产 locator/DexKit/缓存没有在此套件内执行；完整绑定定位另由新增套件覆盖。
- `KavaReflector` 以标准反射保留 InvocationTargetException/cause 链；`HLog` 收集真实 API 产生的错误对象。

runner 优先复用外层 `.dev-tools/gradle-user-home` 的现有 Kotlin compiler/transitive/stdlib，缺少 Maven compiler artifact 时可使用同一缓存已有的 Gradle wrapper 内 compiler jar；不启动 Gradle。可通过 `--gradle-cache` 指定其它已有缓存。真实 JUnit4/Hamcrest 优先显式参数，其次环境变量，再外层 `.dev-tools/test-libs`，最后已有 Maven 缓存：

```sh
python scripts/run_notice_fix_tests.py \
  --junit-jar /已有路径/junit-4.13.2.jar \
  --hamcrest-jar /已有路径/hamcrest-core-1.3.jar
```

也支持 `JUNIT_JAR`、`HAMCREST_JAR`、`JAVA` 和 `JAVAC`。生成 class 只写本测试目录内的 `TemporaryDirectory` 并清理；不读取 APK、签名、真实微信数据库或主构建 class 产物。
