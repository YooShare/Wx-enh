# Wx-enh 2.0.8

> 历史发行说明。旧版 QQ 搜索 fallback/请求实现已被 4.0.3 按用户指定结构取代；当前行为见 [YOO_403_RELEASE.md](YOO_403_RELEASE.md)。

版本：**2.0.8 / Code 26**，基于 2.0.7 / Code 25。保留 `dev.yoo.wxenh` 包名、原有偏好文件/键和默认值、现有功能行为及 Release 签名身份；不迁移或清空用户设置。

## 本版更新

- 恢复固定上游 `Hchat-dev/Hchat-alt-entry@fed1f77e8e8c45f333a32dc62a92c453320d20bb` 的 QQ 音乐请求流程，保留 Wx-enh 的 `QQMusicTrack` / `QQMusicSearchResult` 数据契约：Desktop `req` 搜索和标题匹配；无有效歌曲时回退 smartbox 搜索与 `get_song_detail`；之后获取歌词，并优先尝试 Obtain PPURL + 临时 Vkey。Obtain/临时 Vkey 失败或播放 URL 不合法时回退普通 Vkey。
- 保持 QQ 请求安全边界：OkHttp 30 秒连接/读取/整次调用超时；拒绝非成功 HTTP 状态；响应体最多读取 1 MiB，并在成功或失败路径关闭响应和流；播放 URL 只接受 HTTP(S)。不记录签名凭据或完整响应正文。
- 未改 `QQMusicOrderRuntime` 或微信语音发送 API：本地指令解析、设置、去重、音乐卡片和歌曲语音开关保持原行为。歌曲语音仍先下载到临时文件，再经过 `WeChatVoiceApi` 的音频准备/必要时 Silk 转换、voiceinfo 与上传流程；不是直接把 QQ 音乐 URL 当微信上传内容。临时文件在发送返回后清理。

## Android 16 崩溃证据边界

用户报告的 OnePlus Android 16 native 栈顶位于 `libhwui.so` 的 Ganesh 绘制路径（包括 `skgpu::ganesh::OpsTask::addDrawOp`、`SurfaceDrawContext::drawImageLattice`），随后反复出现 `RenderNodeDrawable` 与 Vulkan RenderThread pipeline 帧；提供的栈中没有 Wx-enh/应用帧。现有证据只能确认崩溃发生在系统 HWUI/Vulkan 渲染线程，不能证明 QQ 点歌、语音转换/上传或 Wx-enh 绘图导致崩溃。发送后发生的时间关联不等于因果关系，因此本版不改绘图层或语音发送流程。

后续如需定位，应在同设备分别对比点歌语音关闭、卡片单独发送、歌曲语音单独发送以及不使用 Wx-enh 的场景，并保存完整 tombstone/符号化 native 栈和复现步骤；在出现可归因的应用帧或独立复现证据前不作因果结论。该设备现象未在本任务中实机复现。

## 构建与离线验证

- Release/R8 APK 构建与 package/signature/ZIP/DEX/ABI/API 元数据检查结果见随包 `dist/Wx-enh-2.0.8-validation.txt` 和 `.json`；APK、源码归档、验证报告均列入 `dist/Wx-enh-2.0.8-SHA256SUMS.txt`。
- 离线测试通过：QQ Music client/matcher **25/25**，QQ runtime fixtures **11/11**；主页索引 **17/17**，UI 路由/操作策略 **32/32**，手势/提示 **23/23**，输入统计 **40/40**，定时任务 **27/27**，Product contract **13/13**，生命周期 **4/4**。`verify_wxenh_source.py` 与 `verify_wxenh_added_features.py` 静态门通过。
- QQ 测试使用离线夹具，没有发起 QQ 线上请求；未在真实微信或 OnePlus Android 16 设备验证卡片、语音、UI、IME、模块 Hook 或崩溃复现。静态/离线结果不代表设备验收或 QQ 服务可用性。

原 2.0.8 构建交付完成时未推送 GitHub；随后用户另行授权，本源码及发布资源已同步到 GitHub `v2.0.8`。

## 后续 UI 调整

以下 UI 调整发生在 2.0.8 发布后，后来逐步纳入 3.0.0、3.0.1 发布，不属于 2.0.8 APK/源码 ZIP：

- 首页 14 项功能统一显示对应开关。滑动手势和朋友圈防撤回新增首页总开关；首次读取时由旧子开关状态推导，不写回迁移值。关闭总开关仅门控运行时，不清除左滑/右滑/长按复读、朋友圈正文/评论的既有子开关值；用户手动打开首页总开关后，状态单独保存。
- 防撤回、滑动手势与输入框提示页的相关标题/说明复用统一设置行样式。输入框提示模板初始高度改为单行，当前提示预览值与标签字号统一。
- 当前验证仅为离线静态/合同测试；尚未重新执行 Android 编译或设备视觉验收。
