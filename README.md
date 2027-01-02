# Wx-enh

微信功能增强模块。当前正式发行：[**4.0.9 / Code71**](https://github.com/YooShare/Wx-enh/releases/tag/v4.0.9)（2027-01-02）；改动范围与验证边界见[4.0.9发行说明](docs/YOO_409_RELEASE.md)。本版按 4.0.7 功能行为基线限定改动，并保留快捷重启。

[下载最新版](https://github.com/YooShare/Wx-enh/releases/latest) · [全部版本](https://github.com/YooShare/Wx-enh/releases) · [更新日志](CHANGELOG.md)

全部本地插件共用一套经典解释器，无需逐个选择模式。本地插件页在后台读取目录、配置及设置入口，启停立即反馈并串行执行；保留原加载/卸载、失败回滚及主线程插件设置入口。旧 Rust 与测试1快照须从原始脚本重新生成。用户测试后本轮正式纳入测试2/3改动，历史测试说明见[经典引擎测试记录](docs/CLASSIC_BSH_TEST.md)。扫码记录加号快捷入口属于用户插件，另交付移除该入口的替换脚本；模块升级不会改写已有插件或历史数据库。

3.1.2源码已纳入[客服对象选择Code51历史测试](docs/CUSTOMER_SERVICE_PICKER_TEST51.md)的名单接入：发送对象“客服”及“全部”包含原生客服文件夹中的现有子会话，保存真实会话ID。历史测试包身份`3.1.2-kefu-test / Code51`及其记录保留；候选可见、勾选或保存不代表客服接待权限、各种消息类型和实际送达已验收。

## 兼容范围

| 微信版本 | versionCode |
| --- | ---: |
| 8.0.78 | 3180 |
| 8.0.80 | 3220 |
| 8.0.81 | 3240 |

表中版本保留已有精确合同快路；模块仍限定 ARM64 微信进程、libxposed API 102 和既有进程范围，但不再以此表作为全局加载白名单。未知版本可进入当前入口，各功能分别定位、校验、缓存和补装；未命中、歧义或未证实的协议能力单项关闭。进入模块不等于全功能兼容，未知版本及真实设备行为仍须逐项验收。

## 功能概览

包含聊天与朋友圈功能、定时任务、本地脚本插件及增强工具。3.0.8 新增指定骰子猜拳、消息显示时间、会话时间样式、状态词本地长度解除，并纳入前两轮跨版本更新；会话时间样式现已并入消息显示时间设置，当前源码可见入口为17项；历史 3.0.8 行为及验证边界见[3.0.8说明](docs/YOO_308_RELEASE.md)。撤回提示支持保留旧插入消息或选择原气泡标记；4.0.9 离线验证通过，真实微信设备验收边界见[技术记录](docs/WXENH_MESSAGE_TIME_AND_RECALL.md)。3.0.7 小幅收紧首页功能行、普通开关和输入项，开关仅由右侧按钮切换，保留左侧详情入口；提示标签遵循首页单一 8dp，并纳入任务选择行 15/12sp 补丁。联系人、收藏、插件、颜色、选择和信息行的间距及选择菜单内距保持原样。沿用原证书、R8、资源压缩及全部业务/native；未做新增实机视觉、手势或输入法验收，详见[3.0.7 说明](docs/YOO_307_RELEASE.md)。3.0.6 正式纳入已验收 Code42 的预设读写、消息来源、出站 @成员头像及引用图兼容更新，并局部改进左滑引用的输入框就绪处理和脚本反射候选复用；不改用户脚本、预设内容或配置。新增焦点与性能改动仍须在设备上确认，不把历史 Code42 单成员头像验收扩写为全功能验收。版本序号提升至43，沿用原包名、原证书、R8及资源压缩，可覆盖 Code42。3.0.4 统一任务/本地插件界面，缩小插件管理控件，并将“单击/路径”提示移到对应标题后。3.0.3 重排定时任务列表，统一新增/编辑表单与输入框默认高度，并让发送对象和收藏搜索复用首页样式。3.0.2 统一朋友圈与 QQ 点歌设置输入框、修复 AppID 默认提示回显，并让点歌聊天选择页复用首页搜索样式。3.0.1 修复全局次级说明色映射；统一朋友圈防撤回页功能行样式与两个提示输入框背景/高度。3.0.0 统一首页 14 项功能开关，新增兼容既有子开关的手势和朋友圈防撤回主页总开关，并调整相关页面和输入框提示样式。2.0.8 恢复固定上游 QQ 音乐请求流程；Android 16 Vulkan/HWUI 崩溃暂无模块因果证据。具体变更与验证范围见[发行记录](docs/RELEASES.md)。

## 安装提示

包名为 `dev.yoo.wxenh`。2.0.0 起的安装身份与旧版 `dev.yoo.wx8078` 不同，不能覆盖安装；请先备份并停用旧模块，再安装并启用本模块。2.0.0 之后的版本沿用同一包名与签名，可覆盖升级。

## 构建与验证

正式维护和发版统一使用 `YooShare/Wx-enh` 的 `main`。推送不会自动发包；仅在明确授权后手动确认版本，按[五项附件发布流程](docs/WXENH_RELEASE_PIPELINE.md)执行。正式版本以源码默认值为准，不再按 Actions 运行次数递增。已发布版本请按对应标签查源码，不把后续维护提交视为已发布 APK。

项目使用 Gradle、ARM64 native 依赖及 libxposed API 102。Release 签名材料从本地受限配置读取，不纳入源码。3.0.0 UI/总开关更新见 `docs/YOO_300_RELEASE.md`；2.0.8 QQ 点歌恢复和崩溃证据边界见 `docs/YOO_208_RELEASE.md`；2.0.7 输入框提示与主页改造记录见 `docs/YOO_207_RELEASE.md`；历史版本记录见 `docs/RELEASES.md`；目标版本静态证据见 [8.0.78](docs/WECHAT_8078_EVIDENCE.md)、[8.0.80](docs/WECHAT_8080_EVIDENCE.md) 和 [8.0.81 / 3240](docs/WECHAT_8081_EVIDENCE.md)。4.0.0 新增精确 APK 验证入口 `python scripts/verify_wx8081_target.py --apk <微信APK路径> --report <新报告路径>`，以及 `python scripts/run_wx8081_binding_tests.py`；测试依赖本机已有 JDK/Kotlin，验证边界见[4.0.0说明](docs/YOO_400_RELEASE.md)。

离线测试和静态检查不等同于在真实微信设备上的验收。各版本的实际验证范围与限制见[发行记录](docs/RELEASES.md)及对应技术记录。

## 文档

- [历史更新日志](CHANGELOG.md)
- [4.0.9 / Code71 正式发行说明](docs/YOO_409_RELEASE.md)
- [3.1.5 消息时间遮挡复核：收发双向与首测反例](docs/WX315_MESSAGE_BOTTOM_EVIDENCE.md#收发双向复核)
- [2.0.0–4.0.7 发行记录](docs/RELEASES.md)
- [4.0.7 IME 底部跟随修复](docs/YOO_407_RELEASE.md)
- [4.0.6 消息时间多分支首测占位修复](docs/YOO_406_RELEASE.md)
- [4.0.5 QQ Music 搜索接口替换](docs/YOO_405_RELEASE.md)
- [4.0.4 红包消息时间对齐修复](docs/YOO_404_RELEASE.md)
- [4.0.3 QQ 点歌请求与只读状态查询](docs/YOO_403_RELEASE.md)
- [4.0.2 经典引擎与插件响应优化](docs/YOO_402_RELEASE.md)
- [4.0.1 主代码精简与按需已读接口](docs/YOO_401_RELEASE.md)
- [4.0.0 微信 8.0.81 / 3240 适配](docs/YOO_400_RELEASE.md)
- [3.2.1 QQ 点歌 type=76 专辑封面 URL 修复](docs/YOO_321_RELEASE.md)
- [3.2.0 QQ 点歌可选音乐卡片格式](docs/YOO_320_RELEASE.md)
- [3.1.9（历史发布）](https://github.com/YooShare/Wx-enh/blob/v3.1.9/docs/YOO_319_RELEASE.md)
- [3.1.8 本地插件回调重载兼容修复](docs/YOO_318_RELEASE.md)
- [3.1.7 移除首页顶部模块名称](docs/YOO_317_RELEASE.md)
- [3.1.6 消息时间间距与轻微圆角](docs/YOO_316_RELEASE.md)
- [3.1.5 消息时间初始布局与底部遮挡修复](docs/YOO_315_RELEASE.md)
- [3.1.4 详情高度与消息时间基础布局](docs/YOO_314_RELEASE.md)
- [3.1.3 消息详情窗口圆角](docs/YOO_313_RELEASE.md)
- [3.1.2 消息页、QQ点歌名单与原操作横向化](docs/YOO_312_RELEASE.md)
- [Code51 客服发送对象历史测试](docs/CUSTOMER_SERVICE_PICKER_TEST51.md)
- [3.1.1 消息时间跨类型横向对齐](docs/YOO_311_RELEASE.md)
- [3.1.0 指定骰子猜拳发送修复](docs/YOO_310_RELEASE.md)
- [3.0.9 消息下方时间与点击详情](docs/YOO_309_RELEASE.md)
- [3.0.8 四项功能与跨版本更新](docs/YOO_308_RELEASE.md)
- [3.0.7 设置 UI 与验证边界](docs/YOO_307_RELEASE.md)
- [3.0.6 正式版及验证边界](docs/YOO_306_RELEASE.md)
- [3.0.5 / Code39 去除临时日志重发说明](docs/YOO_305_RELEASE.md)
- [3.0.5 先前本地排障记录](docs/YOO_305_LOCAL_REBUILD.md)
- [3.0.4 本地插件与提示标签样式统一](docs/YOO_304_RELEASE.md)
- [3.0.3 定时任务页面与选择器样式统一](docs/YOO_303_RELEASE.md)
- [3.0.2 朋友圈、QQ 点歌与搜索样式统一](docs/YOO_302_RELEASE.md)
- [3.0.1 主题灰与朋友圈输入框统一](docs/YOO_301_RELEASE.md)
- [3.0.0 首页/UI 统一](docs/YOO_300_RELEASE.md)
- [2.0.8 QQ 点歌恢复与崩溃证据边界](docs/YOO_208_RELEASE.md)
- [2.0.7 输入框提示修复与主页改造](docs/YOO_207_RELEASE.md)
- [2.0.6 功能与构建记录](docs/YOO_206_RELEASE.md)
- [新增功能与静态证据](docs/YOO_ADDED_FEATURES.md)
- [公开脚本接口](docs/SCRIPT_PLUGIN_API.md)
- [微信 API](docs/WECHAT_APIS.md)
- [开发规则](AGENTS.md)
