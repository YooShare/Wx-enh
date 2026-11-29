# 当前源码的构建与验证

本说明对应 `main` 和 `v1.4.6` 的微信 8.0.78 专版；其它历史文档中的包名、SDK、签名路径和版本策略可能属于当时的上游分支，不能直接混用。

## 获取源码

```sh
git clone https://github.com/YooShare/Wx-enh.git
cd Wx-enh
# 需要固定发行源码时使用对应标签，例如：
git switch --detach v1.4.6
```

仓库可见性为私有时，需要有该仓库的读取权限。标签中的项目文件来自相应版本已发布的源码归档；发布页附带的验证证据位于 `source.zip` 内，不必提交构建输出才能查看源码。

## 环境与签名

当前工程配置使用：

- JDK 21；Gradle Wrapper 以仓库内配置为准。
- Android `compileSdk=37`、`targetSdk=37`、`minSdk=27`。
- Native ABI 仅 `arm64-v8a`。
- 正式 Release 开启 R8 与资源压缩。

SDK 路径通过自己的 Android 环境或本地 `local.properties` 提供；不要将本机绝对路径提交进 Git。ARM64 Linux/proot 等环境还需要适配该环境的构建工具，不能假设 Maven 下载的 x86_64 工具可以直接运行。

工程签名配置引用本地 `app/keystore/` 文件和以下环境变量：

- `HCAT_STORE_PASSWORD`
- `HCAT_KEY_ALIAS`
- `HCAT_KEY_PASSWORD`

签名文件及变量值不在仓库或源码归档内。构建者需要合法持有自己的签名配置；使用不同证书构建的安装包不能被当作现有官方发布包的同签名更新。不要把密码写进命令日志、提交、Issue 或 Release。

准备好构建环境与本地签名后，可使用：

```sh
sh ./gradlew :app:assembleRelease --no-daemon --max-workers=1
```

版本默认取工程配置，也支持 `HCAT_VERSION_CODE` / `HCAT_VERSION_NAME` 环境变量覆盖。当前正式版本为 `1.4.6-yoo-wx8078-api102`、安装序号17。

本次上传只整理并核验已发布源码和资产，没有重新触发编译。仓库内保留的历史 GitHub Actions 工作流带有上游版本计算与签名约定，当前已在仓库级停用；在审核其版本策略、签名秘密和权限前不要直接启用。

## 脚本解释器和依赖

Rust 解释器源码位于 `third_party/beanshell-rust/`。Android ARM64 库在 `app/src/main/jniLibs/arm64-v8a/`，本版沿用1.4.5已经核验的 native 字节；若修改 Rust，须重新构建对应库并检查 JNI、ABI、打包和原回归，不能仅改源码后继续发旧库。

仓库保留运行构建所需的既有本地依赖与第三方来源文件；不包含 Android SDK/NDK、全量 Maven 缓存或宿主微信 APK。首次准备环境可能需要取得缺失依赖。

## 离线回归

`scripts/` 下的 runner 分别覆盖界面合同、点歌、定时任务、迁移、旧插件、Adapter、回调和群列表等。各工具的输入、缓存及 JNI 库前提不同，请先看脚本说明，不要用普通构建成功代替所有回归已经执行。

QQ 请求源派生测试需要显式提供用户持有的来源文件：

```sh
python3 scripts/run_qq_music_script_contract_tests.py \
  --zip /path/to/source-plugin.zip
```

它只抽取并校验限定的纯请求构造方法，在本地构造 Request 作对照，不执行整个插件或访问音乐服务。原用户插件及其配置不随仓库发布；缺少来源 oracle 时，普通测试中的对应前提跳过不得计作已通过。独立 runner 必须实际运行5项且没有跳过。

## 发布检查

1. 明确功能变更、对应源码和安装序号；更新 `CHANGELOG.md` 与该版 Release notes。
2. 执行相关离线回归，再按授权进行正式构建。
3. 核对 APK 包名、目标版本、ARM64/API102、DEX/native 内容、签名及哈希。
4. 标签指向该版实际源码提交；APK、source.zip、validation.txt 放入对应 Release，不放进 Git 源码历史。
5. 保留第三方许可和来源；排除 keystore、凭据、本机配置、缓存、聊天数据及插件私人文件。
6. 明确尚未验证的设备/服务端边界，不将合成测试写成真实微信或线上共存成功。
