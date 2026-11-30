# Wx-enh 2.0.0：新增微信 8.0.80 适配

## 版本身份与支持范围

- 应用显示名 **Wx-enh**；默认版本名 **2.0.0**，`versionCode=18`。
- 安装包名 **`dev.yoo.wxenh`**，不包含微信版本号；同一个模块包同时支持微信 **8.0.78（3180）和8.0.80（3220）**，不拆分为专版。
- 只接受这两个精确 name/code 配对；其它版本、未知版本或交叉错配失败关闭，不尝试另一版本的混淆接口。
- 仍为 ARM64、libxposed API102，作用域仅 `com.tencent.mm`。主进程与五个精确 AppBrand 进程的分工不变。
- `dev.yoo.*` 自有 namespace、公开脚本 API、JNI、十项功能、稳定功能 ID 和原有设置保留，不恢复未注册的旧聊天输入栏、表情收藏、Agent、在线市场或终端入口。

唯一的 **`Wx-enh-2.0.0.apk`** 已完成本地 Release/R8 构建和结构、包身份、签名检查。首次构建曾因签名变量未提供而在配置阶段停止；原 keystore 文件仍存在，未覆盖。按用户授权另行生成 RSA-3072 证书，并将私钥留在源码目录外的权限受限位置，通过 `HCAT_KEYSTORE_FILE` 指定；私钥和密码未进入 APK、源码、日志或聊天。新证书与旧证书不同；虽然新 applicationId 本来不是旧包覆盖安装，后续 `dev.yoo.wxenh` 更新仍须继续使用本次新密钥。真实微信及具体用户插件的设备验收尚未完成。

## 按微信版本选择原生绑定

新增纯 Java `WeChatHostProfile`，集中保存已由各自 APK 验证的差异。入口 `YooModule` 与初始化协调器 `HostRuntime` 共用支持门，`DexFinder` 和相关功能选择同一宿主 profile。

| 原生能力 | 微信 8.0.78（3180） | 微信 8.0.80（3220） |
| --- | --- | --- |
| 消息 / 存储类型 | `storage.e9` / `storage.f9` | `storage.f9` / `storage.g9` |
| 消息服务 | `gp0.j1.v(tn3.c4.class)` / `h2.lj()` | `zp0.j1.v(gp3.c4.class)` / `h2.Oj()` |
| 插入 / 按服务器 ID 查询 | `f9.yb(e9)` / `f9.O3` | `g9.Zb(f9)` / `g9.U3` |
| setter / flag getter | `k1/u1/t1/b1/e1` / `r0()` | `j1/t1/s1/a1/d1` / `s0()` |
| 聊天完整 / 局部绑定 | `k.E0(vv5.s0,int)` / `WxRecyclerAdapter.F0` | `k.C0(qw5.s0,int)` / `WxRecyclerAdapter.D0` |
| 消息 item getter | `getItem` → `X0` | `getItem` → `W0` |
| 原生引用 | `ChatFooter.V1(String,long,p95.i)` | `ChatFooter.I1(String,long,ga5.i)` |
| SNS Flutter gate | `hi4.b.c()` | `aj4.b.c()` |
| QBar / 版本类型参数 | `v74.v` / `f74.d` / `pc5.kc0` | `r84.v` / `b84.d` / `gd5.tc0` |

8.0.80 中 `g9.O3` 虽与原 getter 同签名，实际已按 `msgSeq` 查询；因此不能只改消息类名后继续调用 O3。两版保留插入正 row ID 确认、原生 setter/dirty 标记、逐次解析账号服务、失败留待重试，以及 talker/server ID/正本地 ID 的行身份核验。

聊天完整与 payload 局部绑定都需处理；继承的 RecyclerAdapter 入口只对目标聊天 adapter 实例生效。缓存恢复检查 owner、方法名、完整参数/返回类型与非 static/abstract；安装部分失败回滚句柄，销毁解除并复位。移除未经当前样本支持的列表字段遍历与输入框 `m.j()` 猜测；复用共享输入对象能力检查，不恢复无证 `U0(true)`。

两个 APK 的评论节点（78 的 `pc5.uf6` / 80 的 `gd5.mg6`）经序列化和原生 caller 分别核对，都使用 h 正文、i 创建时间、m 32 位评论 ID、r 64 位评论 ID。共享算法只使用这些已证字段并严格区分 Int/Long，不把其它数值字段猜成 ID 或时间。原 SQL 范围、合并、计数、删除保护与标记语义不因适配而扩张。

## 配置、安装与插件

新 applicationId 与 `dev.yoo.wx8078`、`h.Hchat.wx8078` 都不同，**不是覆盖安装**；同一签名也不会使它成为旧包更新。先保留配置备份、停用旧模块，再安装并启用新包、选择微信作用域，避免两个身份同时挂钩。

有意保留宿主 Context 下的 `Yoo8078/` 配置根和媒体根下 `Yoo/脚本插件/`。同一个微信目录中可继续读取已有配置，不因在两组支持版本之间切换另建目录。跨 applicationId 的模块私有目录仍受 Android 沙箱限制，不承诺自动读取；不删除或覆盖用户插件与旧配置。

宿主版本、clientVersion、Tinker、补丁及 APK 时间的缓存身份继续保留；局部消息 locator 另有按 profile 的版本键。旧 descriptor 必须用当前 profile 和 ClassLoader 核验，未知或错误签名不得当成已成功安装。追加 schema 字符串本身不是独立缓存清理保证。

## 证据与可复现检查

- 8.0.78 APK SHA-256：`41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba`。
- 8.0.80 APK SHA-256：`024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152`。
- [8.0.78 原始静态证据](WECHAT_8078_EVIDENCE.md)、[本地提示证据](WECHAT_8078_NOTICE_FIX.md)、[8.0.80 独立样本证据](WECHAT_8080_EVIDENCE.md)。旧 8.0.80 同版本号、不同 SHA 的输入栏记录不能替代本次样本。

```sh
python3 scripts/verify_wxenh_host_targets.py \
  --wx8078-apk '/实际位置/微信_8.0.78.apk' \
  --wx8080-apk '/实际位置/微信_8.0.80.apk' \
  --report '/新的输出位置/dual-targets.json'
```

两只真实目标 APK 的静态绑定脚本各通过 56 项检查、覆盖 15 个方法；实际 `DexFinder` 绑定方法与双宿主 profile 的隔离 JVM 契约通过 228 项断言；六个实际 Kotlin 完整/payload/item/quote/QBar/SNS-router 校验函数另通过 904 项断言；78 与80形状的本地系统消息 API/撤回提示各22项通过；共用朋友圈评论 helper 合同43项通过；另有产品、作用域、插件、手势、点歌、迁移和 modern bridge 等离线检查。上述夹具均不证明 ART、微信 UI/数据库或具体用户插件运行。最终 APK 的包名、versionName/code、API102元数据、ARM64、ZIP/DEX、R8资源压缩、V2签名和证书指纹检查通过；详细结果见随 APK 交付的验证记录。

公开脚本 API 的历史基线为 1.1.0。严格比较器报告 FAIL，未分类的差异不隐去：它找到 0 个缺失公开类、0 个规范化缺失成员，基线经该工具规则归一化后1207/1207成员匹配；原始报表104个缺失项均是1.1.0 R8合成包装方法，另有6个非包装新增项属于当前插件兼容桥接。由于比较器还要求原始新增项全部是 R8 包装，因此对这些有意新增项仍整体失败；这不是一次全项PASS的API审计，也不是旧二进制 ABI 保证。跨 1.1.0 的原生比较亦因 BeanShell Rust 库演进而显示字节差异；最终包内 Rust/JNI、DexKit、Silk、crash 等 native 文件均与已交付1.4.6 APK 字节一致。相关原始及补充分析保留在本地 `toolchain/wxenh-200/`。

离线 JVM 检查使用合成的 Android/微信/反射边界，不运行微信、真实数据库或用户插件；目标 APK 静态检查不执行宿主字节码。最终 APK 的构建、R8和签名结构已核验，但上述边界仍意味着不能替代两版 ART/Xposed 初始化、真实 UI/数据库、插件和消息行为的设备验收。

## 尚需设备验收

分别在两个目标微信版本确认：模块启用与资源加载、Tinker 初始化时序、设置顶栏、私聊/群聊撤回及提示持久化、朋友圈/评论标记与计数、完整/payload 行复用和引用/复读、输入法/键盘重建、扫码来源、定时任务及具体本地插件。未读取真实聊天数据库、发送测试消息或执行用户任务，不声称恢复服务端未缓存或已物理删除的数据。

APK 已在本地生成并待交付；本次没有上传 GitHub、提交源码、创建标签/Release 或触发 GitHub Actions。若用户验收后另行授权同步，须按该次范围操作并回读远端结果。
