# YooStorage 纯 JVM 边界回归

运行：

```bash
set -o pipefail
python3 scripts/run_yoo_storage_tests.py 2>&1 \
  | tee /root/workspace/toolchain/yoo-140-storage-tests.log
```

- 编译真实 `app/src/main/java/dev/yoo/preferences/YooStorage.kt` 与真实 `LegacyNames.java`。
- 复用 `run_notice_fix_tests.cached/local_test_jar`；依赖只取本地缓存或显式 jar 参数。
- 12 条 JUnit 测试；suite 要求 annotated = discovered = run、skipped = 0。
- Android Context/SharedPreferences、FastKV Builder/Editor 和 HLog 为边界 fixture。
- fixture 仅保存传入的路径、名称、typed 值与 Editor 操作；迁移名称映射、合并、完成标记、错误处理均由真实 Kotlin 源码执行。
- 使用 JUnit 新建临时目录。fixture 的 `.kva/.kvb/.kvc` 是文件存在性测试标记，内容刻意不是 FastKV 二进制格式；验证旧源文件字节保持原样，不验证原生 KV 格式、崩溃一致性或 Android 实机沙箱。
- 覆盖正确旧 root/prefs 名称、8 个 key/6 种 SharedPreferences 类型、空值边界、新值优先、commit 成功标记、失败日志、删除后 reopen、current 写路径、applicationContext 与宿主/模块 dataDir 隔离，以及旧 all、editor 调用和源文件保持原样。

## commit 失败故障边界

`FastKV.Store.failNextCommitAfterMemory` 先更新内存，再返回 `false`，持久 snapshot 和文件保持原样。SharedPreferences 的失败 commit 可以表现为内存已变而磁盘未成功。

`commitFailureLogsAndDoesNotExposeCompletedMigration` 因此同时检查日志、内存完成标记与持久完成标记。只对 `commit()` 返回值执行 `check(...)` 而在 catch 中仅记日志，会留下内存 `MIGRATED=true`；此测试用于显式检出该状态。fixture 不替真实导入实现任何补偿。生产策略需在失败时清除完成标记，或采取等价的、可验证成功的完成状态处理。
