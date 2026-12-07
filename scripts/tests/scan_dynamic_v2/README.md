# 扫码动态合同 v2 离线回归

[测试入口](../../run_scan_dynamic_v2_tests.py) 编译真实完整定位器、结构合同、来源策略、扫码功能和默认设置；[合成边界](support_sources.py) 只提供 Android、Kava、DexKit 元数据、缓存、调度、Hook 和存储依赖。[用例](ScanDynamicV2Suite.kt) 不复制生产选择或改写算法。

```powershell
python -B scripts/run_scan_dynamic_v2_tests.py --gradle-user-home E:\deepseek\Wx-enh\.dev-tools\gradle-user-home
```

使用现有 JDK/Kotlin 编译器；不运行 Gradle，不下载，不构建 APK。生成文件限定在外层 `.dev-tools/research/unknown-v2/scan-tests-*`；每次生成路径都会验证父目录和前缀，并在结束后清理。`--java-home` 和 `--gradle-user-home` 可指定现有离线工具目录，显式参数优先于环境。

本轮 **21 个用例、209 条断言 PASS**。另用项目实际依赖的 idle DexKit AAR 排除所有合成 DexKit 类，再编译完整生产定位器和扫码功能，ABI 编译 PASS。

| 覆盖 | 断言边界 |
| --- | --- |
| 80/81 与改名结构 | 16 参数主入口、12 参数同 owner wrapper、实例 `(I)I` mapper、原型逐项配对 |
| 15 与错误结构 | 未证 15 主体/移位 15/假 15 caller/错误原始类型/静态或 native 主体均拒绝 |
| 元数据 | 业务双锚点和完整角色日志精确匹配，wrapper/mapper 调用边必须存在 |
| 唯一性 | 零/多候选拒绝，同一方法重复元数据去重，失败后证据恢复可重试 |
| 缓存 | v1 不复用，v2 暖缓存不搜索，错误描述符清除，传入 runtime identity/补丁/loader 变化重建，无指纹不持久化 |
| 来源策略 | `(1,34)` 与既有 `(4,37)` 只改 `[3]/[4]`，保留其余参数身份、幂等、相机与其他场景放行 |
| 真实扫码功能 | 默认关闭、实时开关、仅 Hook 原生主入口、重复 DexReady 不重复安装、空句柄重试、失败关闭 |

两份真实 APK 都没有观察到 15 参数 QBar 主入口；此处对 15 的测试是**拒绝未证布局**，不是声称验证了某个 15 参数业务入口。实际 12→16 映射、角色日志、源转换指令及样本 SHA-256 见 [字节码证据](../../../docs/SCAN_DYNAMIC_V2_EVIDENCE.md)。

合成 wrapper 执行只检查与观察结果一致的测试转发。它不执行微信代码，不证明 ART、相机、真实图片解码、Hook 安装或服务端行为。缓存核心与 runtime identity 在这里是边界替身；实际实现需结合共享缓存隔离回归结果评估。
