# Finder 通用动态 CGI v2 离线验证

运行前先设置本机环境变量 `WECHAT_APK_8080` 和 `WECHAT_APK_8081`，分别指向[证据文档](../../../docs/FINDER_DYNAMIC_V2_EVIDENCE.md)所列 SHA 对应的只读 8.0.80、8.0.81 APK 绝对路径；路径不写入测试用例。PowerShell 示例：

```powershell
$env:WECHAT_APK_8080 = '本机8.0.80样本的绝对路径.apk'
$env:WECHAT_APK_8081 = '本机8.0.81样本的绝对路径.apk'
python -B scripts/run_finder_dynamic_v2_tests.py --verify-apks
```

直接编译完整生产 FinderDetailContract、WxEnhFinderDetailLocator、FinderCgiDexEvidenceReader 和 FinderFeedDetailResolver。Android、DexKit metadata、reflection/hook/network 的测试边界只在外层研究目录生成，微信类始终不加载。旧共享 runner 仅作为已有边界源只读导入，没有复制生产实现。

夹具提供两套改名请求、callback、dispatch、根 CGI 类以及 inert DEX，验证这些行为：

- URI、构造业务字符串、逐槽类型角色、原生三参 caller、callback 父调用和 framework route 必须共同成立。
- 错误 mask、feed ID 输入寄存器、scene、getIdScene、context、dispatch receiver 和无法理解的分支全部拒绝。
- 零/多候选、callback 缺边、dispatch 缺边/根业务锚缺失，以及错误缓存都不会保存成功合同。
- 成功缓存命中不再查 DexKit、不再读取 DEX；runtime/client/patch 或 ClassLoader 改变重建。v1/v2 schema 不共用。
- 实际加载的重复 patch/base、坏 patch、缺方法 patch、不可读/in-memory DEX 不会回落到旧 base 正证据。
- 完整 Resolver 正确发送动态 dispatch，处理同步/异步 callback、错误/错 feed 响应、Hook handle 失败重试与安装代次；保留已知 78/80 快路和未知 URI 四参 legacy 路。
- `--verify-apks` 对指定的 80/81 APK 完整校验 SHA/字节，再直接用同一生产 reader 验证目标 caller 的36个 DEX 参数 word 和同 allocation dispatch。只改内存副本一位真实 mask 时必须拒绝。

最后独立编译生产源码到项目 bundled 真实 DexKit ABI，合成 stub 编译不替代 ABI 验证。最终 81 个断言通过，真实 DexKit 编译 PASS。临时生成物全部位于外层 `.dev-tools/research/unknown-v2/finder-tests/run-*/`；无需 Gradle、下载、签名、凭据或真实请求。

方法定义、调用和默认位图取证见 [Finder证据](../../../docs/FINDER_DYNAMIC_V2_EVIDENCE.md)。此套件不证明 ART hook、真机生命周期或服务端请求成功。
