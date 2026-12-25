# Wx-enh 正式发布与 Git 基线

唯一正式维护线是 `YooShare/Wx-enh:main`。`release/v4.0.3` 是历史分支，其名称不是实际产品版本；`alt-entry`、旧迁移说明和测试工作流均不是正式发布入口。4.0.5 / Code67 的精确源码是 `v4.0.5` → `ad596e2deb0a6aefe8017777301cce48b83262a5`。其后 `a10b7f7` 只补五处文档，不移动已发标签。开发 HEAD 与最近发行标签允许相差后续维护提交，但该标签必须是主线祖先。

## 发布前

1. 确认工作区已有改动及归属。只在工作树安全时切换 `main`，按 `git fetch origin --tags`、`git merge --ff-only origin/main` 对齐；分叉、同名标签变化或标签不在主线时停下逐项核对，不强推、不重打标签，不把另一套 API 提交历史再并入主线。只提交已审查的改动。
2. 在[应用配置](../app/build.gradle.kts)中明确设置正式缺省版本和 Code（两者都要大于上一个正式标签的值，次版本与补丁位按 0–9 进位）。在[更新日志](../CHANGELOG.md)增加首个 `## X.Y.Z / CodeN（日期）` 段，使用 `- [新增]`、`- [修复]`、`- [优化]`，必要时用 `- [保留]`、`- [说明]` 写明范围和验证边界。未发版维护记录不混入历史 Release。同步版本文档。普通 push 不发包。
3. 在明确授权发布后，选择 GitHub Actions → **Wx-enh 正式发布（五项附件）**，选择 `main`，手动输入完全一致的 `vX.Y.Z`。不按运行号计算版本，不从日志猜测下一版；同一源码重跑不会改变身份。正式签名沿用现有 GitHub Secrets，密钥只在构建步骤临时还原到 runner 仓库外。不要为测试改用其他证书。

## 校验与交付

- [工作流](../.github/workflows/android-single.yml)使用固定并发组、构建和发布两个任务，均检出触发时的完整 SHA；仅发布任务有仓库写权限。只允许手动触发。无 R8 的测试工作流仍只生成测试产物。
- [发布脚本](../scripts/wxenh_release.py)检查干净工作树、正式配置、版本/Code、分类说明和标签祖先。独立测试工程准备 JVM 依赖，随后执行发布逻辑测试、产品范围、QQ 客户端与运行时、插件启停、消息时间回归。测试不调用实际 QQ 服务、不访问真实微信。未通过就不签名。验证记录包含运行链接、命令、脚本和输出摘要、可用的用例数及真机未验证范围。
- 构建保留 R8 和资源压缩，检查 mapping 非空。校验包名 `dev.yoo.wxenh`、版本名和 Code、SDK 27/37、唯一原证书及 v2 签名、16 KB ZIP 对齐、ARM64、API102、入口和 DEX 边界。源码仅通过 `git archive <完整 SHA>` 导出，核对 ZIP 注释、每个路径和内容与提交一致；不从工作树打包。
- 以 `Wx-enh-X.Y.Z` 为前缀，恰好交付 `.apk`、`-source.zip`、`-validation.json`、`-validation.txt`、`-SHA256SUMS.txt`。清单覆盖前四项，不对自身递归求摘要；草稿和公开后都下载全部五项逐件核验 SHA-256。GitHub 自动附带的源码链接不计入五项。发布任务只接受构建任务实际返回的 Artifact ID。
- 确认实时主线、上一个标签以及无同名草稿/发行后，创建绑定提交的草稿。草稿回读通过后再次检查主线，只创建新标签并核对其指向，然后公开；再回读发行状态、附件、标签和 Latest。可选 Telegram 通知只在复核后执行。

**失败与重跑：**创建草稿前失败，可在基线没变时重跑；发现已有草稿、同名标签或已公开版本时拒绝覆盖。草稿阶段失败保留现场，按日志中的草稿 ID 核对附件及标签；公开后回读失败不表示尚未发布。先人工核查再决定恢复方式，不自动删除、不自动改号补发。

## 本地只读验证

在包含正式标签的仓库中运行 `python -B scripts/test_wxenh_release.py`（临时目录、模拟 GitHub）、`python -B scripts/verify_wxenh_source.py`；有本地 JDK/Kotlin 缓存时可按[消息布局回归](../scripts/tests/wx309_message_time/README.md)复测。安装了 `gh` 和 `sha256sum` 的 shell 可用 `sh scripts/download_release_apk.sh [vX.Y.Z]` 下载并核对正式 APK。离线通过不等同于 Actions 已构建或真实设备验收。
