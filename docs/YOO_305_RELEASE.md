# Wx-enh 3.0.5 / Code39：可用版清理临时测试日志

## 基线与改动

Code39 以用户已实机确认普通与引用 `/ai` 均可返回卡片的 **Code37** 源码树为基线。仅移除诊断期间新增的临时日志及仅供诊断的参数/分类，保留有效功能和原错误行为；versionName 保持 **3.0.5**，versionCode 提升至 **39**，签名与 Code37 相同，可覆盖安装。

清理范围：

- `ScriptMessageHook`、`ScriptPluginRuntime` 恢复到 Code37 诊断前实现；消息监听、方向、去重、异步队列、目标插件快照、解释器锁和 `onHandleMsg` set/eval/unset 均不变。
- `ScriptWaBridge.sendXmlMsg` 删除 5 处 `logAiDiagnostic` 调用和诊断 helper；保留 Code37 的空参数检查、sender lookup、`catch(Throwable) -> false` 语义以及 `sender.sendXml` 调用。
- 源码验证器改为确认三处生产源码不含临时诊断标记；原 Code37 XML sender/resolver/cache 合同检查保留。
- **冻结不改**：DexFinder XML 10/12 wrapper 定位、`k0` fallback、locator cache v2；WeChatMessageApi parser 和参数组装；Rust `String.getBytes` JVM 委派与 byte[] fallback；`libbsh_rs.so` 及其它 native；定时任务实现。

## Code37 基线与差异审计

用户已验证的原始 Code37 树及 APK SHA-256（`e62313387e9525bf8ef6e950922d0eb5e76ae4a89739e2473f7d02474cd0c261`）保存在 `/root/workspace/toolchain/wxenh-code37-cleanlogs-v305/`。该 Code37 树是后续 Code34 仓库 HEAD 之上的本地源码快照；**不把 Code34 的提交误称为 Code37 提交**。Code39 工作区从该逐文件快照恢复，再只清理已核对的诊断增量。

## 验证与边界

- Code37 focused wrapper、Rust/JNI host、无网络 AI 插件回放和源码合同是已通过的基线结果；Code39 仍须执行定向测试和最终源码合同。
- Release/R8 后核对 versionName/code、API102、微信 scope、ARM64、V2 证书及 Code37 一致；APK 内所有 native 应与已实测 Code37 包字节一致。
- 用户已确认 Code37 实机普通和引用 `/ai` 成功。Code39 只去除测试临时日志，仍建议安装后重启微信快速复测；**未取得 Code39 新包测试反馈前，不把 Code37 反馈称为 Code39 新包实测**。不宣称数据库内部状态、服务端内部送达或定时任务 XML 经过测试。
- 用户插件、临时诊断补丁及其应用脚本、密钥和本机配置不进入源码 ZIP 或 Release；仓库本身的离线测试源码保留。

## 发布

用户明确要求以可用 Code37 更新并覆盖 GitHub v3.0.5。将 Code39 对应源码提交快进推送到 main，重指向现有可变 v3.0.5 标签并替换 APK、匹配源码 ZIP、validation TXT/JSON 与 SHA256SUMS；所有附件必须由同一源码提交产生。上传后下载回读逐项核验哈希、main/tag/release 指向与可见性。不得触发 Actions、强推 main 或改变仓库可见性。
