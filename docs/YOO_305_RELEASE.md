# Wx-enh 3.0.5 / Code 38：v3.0.4 基线最小修复重发

## 基线与范围

本包从原始 `v3.0.4`（`c65d7600bf99e3981d0bff20c484dde2d65fca64`，Code33）独立工作树构建。版本名保持 **3.0.5**，安装序号升至 **38**，高于先前本地 Code34–37；应用 ID、签名及宿主支持范围不变。

生产逻辑仅修改 `third_party/beanshell-rust/crates/bsh-runtime/src/builtins/mod.rs` 的一行：把 `getBytes` 加入已有 JVM 字符串方法委派集合。重建 `app/src/main/jniLibs/arm64-v8a/libbsh_rs.so` 使修复进入 APK。无 JVM fallback、通用 Java Bridge、反射选择器与数组转换实现不改。

全部生产 Java/Kotlin、资源、原生库（Rust 引擎除外）、脚本接口、XML sender/resolver/cache、模块和插件日志、定时任务代码与 v3.0.4 字节及路径集合一致。**不携入原 GitHub v3.0.5 / Code34 或本地 Code35–37 的 XML wrapper、缓存修复、诊断日志或其它生产修改**。版本/文档、独立针对性回归及验证器的版本预期为必要配套变更。

## 根因

AI 助手在 `os.write(jsonBody.toString().getBytes("UTF-8"))` 写请求体。原解释器内建 `getBytes` 返回 `component=None` 的脚本数组，跨 JNI 变成 `Object[]`，不能作为 Java `OutputStream.write(byte[])` 的参数。JVM 委派让 Java String 返回真正 `byte[]`，并保留 charset 重载和异常语义，不修改用户插件或请求业务逻辑。

## 验证口径

- 对同一合成测试，原始 v3.0.4 host 库在 `JVM byte[] type` 断言预期失败；单行修复后的 host 库通过 14 项断言。
- 覆盖中文、Emoji、NUL、空串、默认编码、编码名、Charset 对象、非法编码异常、Object/byte[] 重载选择及普通/引用式 JSON 请求体写入；全部在内存字节流中执行，不联网。
- 复用 v3.0.4 原有插件兼容、数组回归和源码范围检查；原有生产 Java/Kotlin 未修改。
- ARM64 引擎通过项目离线构建脚本的 ELF/JNI/16KB LOAD 对齐检查；最终 APK 的包版本、API102、scope、ARM64-only、V2 签名与内嵌库一致性逐项核对。
- 实际测试数量、最终 APK/native SHA-256、冻结路径审计和远端回读结果以随包 validation JSON/TXT、SHA256SUMS 为准。

先前本地 Code37 的普通/引用 `/ai` 已由用户报告成功，但该包包含其它排障改动，**不能将其整体实测结果挪用于本次严格 v3.0.4 最小修复包**。本包仍须用户安装、彻底重启微信后重测；不承诺定时任务 XML 发送，也未独立检验真实数据库写入、服务端内部送达或其他未测版本。

## 构建与发布

新鲜源码中的 Rust 内嵌 Java 类由本基线源文件生成（不复制本机旧版本 class）：

```sh
javac -encoding UTF-8 --release 17 \
  -d third_party/beanshell-rust/crates/bsh-jvm/java-classes \
  third_party/beanshell-rust/crates/bsh-jvm/java/bshrs/Bridge.java \
  third_party/beanshell-rust/crates/bsh-jvm/java/bshrs/Native.java
```

随后按 `docs/RUST_SCRIPT_ENGINE.md` 的 `scripts/build_rust_bsh.py` 使用原有仓库外共享 target 构建；APK 按 `docs/WX8078_BUILD.md` 的 ARM64 AAPT2、低内存 Gradle Release/R8 和原本机签名配置打包。签名、密码、本机配置和构建缓存不入 Git/源码 ZIP。

用户明确授权：原 GitHub v3.0.5 可覆盖则替换，否则发 3.0.6。本次预检原发布 `immutable=false` 且维护权限可用，故选择 3.0.5 / Code38 重发。发布时更新标签到本次精简源码提交，替换 APK/源码 ZIP/验证附件与 SHA 清单，并下载回读核验；不触发 Actions、不改变仓库可见性、不强推 main 历史。
