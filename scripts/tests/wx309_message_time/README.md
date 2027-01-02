# 3.0.9 消息底部与点击详情回归

```powershell
$env:WXENH_JAVA_HOME = $env:JAVA_HOME  # 本机 JDK 不在默认工具目录时指定
python scripts/run_wx309_message_time_tests.py
python scripts/run_wx309_message_time_tests.py --probe-bottom
python scripts/run_wx309_message_time_tests.py --project-abi
```

不使用 Gradle、微信进程、网络、真实聊天或 APK 类执行。依赖已存在的 JDK、Kotlin compiler/stdlib。布局套件在 `GRADLE_USER_HOME` 下的 `wrapper/dists` 查找本地编译器，未设置该变量时使用仓库外层的 `.dev-tools/gradle-user-home`。`--project-abi` 还调用旧版 wx308 跑手，使用其原有的 `.dev-tools` 缓存、本地 Android API jar、DexKit AAR、kxml2 与已有项目 dependency classes，缺失时明确失败，不下载、不构建。

当前默认执行 35 项。除接收/发出、LTR/RTL、RelativeLayout/纵向 LinearLayout 的布局矩阵外，新增上间距保存范围 `-6…12dp` 的端到端几何回归：负值按安全下限为 0，正值到达最终 `topMargin`。另测零尺寸嵌套内容与预绘制前换方向/锚点复用、多级依赖链、无关分支、宿主原始 ID 和模块生成 ID、完整实测、隐藏项和循环回退，以及 IME 开合时的底部跟随/历史上翻保护。

`--probe-bottom` 仅打开诊断输出，不改变断言。两种合成 RelativeLayout 均使用 100px 正文和以 `BELOW` 约束在其下的 40px 预览：`stale_body` 仅正文保留旧坐标；`all_zero_reverse_dependency` 两者均无坐标且预览在子项序列中排在正文之前。默认验证收发 × LTR/RTL 共 8 组首次和稳定行高都是 162px，时间纵向紧跟预览、横向仍跟正文。`BOTTOM_PROBE` 的行高差值不代表实机输入栏实际遮挡的像素数。

新用例从源码直接编译并执行真实 `MessageDetailsLayout.kt` / `MessageDetailsImeCoordinator.kt` / `MessageDetailsClickBinding.kt` / `MessageDetailsState.kt` / `MessageDetailsPreDrawQueue.kt`。`MessageDetailsDialogState` 的初始关闭/编辑后发送门控也是生产代码。测试中 Android View、Rect、父子关系、LayoutParams、附着/布局/预绘制/全局布局/滚动观察器为显式模型，不宣称是真实 Android WindowInsets、RecyclerView、输入法测量或 ART。

3.1.1继续使用本入口，共15项覆盖。模型现在把padding计入标签测量，并对注入标签应用BELOW/左右LayoutParams，直接核对背景对应的label.left/right；仍是显式模型，不是Android完整布局实现。下方保留11项原覆盖，另4项是跨15组内容结构的共同列、非对称4/6×RTL/父padding、隐藏/零列回退与辅助项隔离、仅中间祖先移动的重算。

1. 主文本和嵌套引用/卡片的完整 wrapper 底部，头像隐藏不影响锚点。
2. 独立引用预览分支低于正文时仍使用最底分支，异步尺寸改变后重算。
3. 收到/发出消息沿真实内容边界对齐，并覆盖 RTL。
4. Vertical LinearLayout 只插入/移动模块自己的标签，宿主相对顺序不变。
5. 嵌套父容器、原有 ID/tag/click/longClick/layout listener 保留，不改 padding。
6. 已捕获的旧 pre-draw/layout 回调不能修复被复用、关闭或销毁的行，模块生成的 ID 可恢复。
7. 零尺寸内容有限延迟；测量完成修复；不支持的水平布局安全拒绝。
8. 长标签限宽，反复绑定/配置刷新不累加子项、padding、消息高度或重复参数写入。
9. 点击时才读取当前完整内容；初始关闭、复制和进入编辑不会发送；显式编辑态正按钮才调用传入发送动作。
10. full/payload 复用后的旧 click、离屏、移出原行与 destroy 均不能打开另一条消息。
11. 首次安装或参数变化的预绘制阶段保持隐藏，后续布局稳定才显示，覆盖 RelativeLayout 与 Vertical LinearLayout；零尺寸耗尽重试后仍能随内容恢复完成布局。

仅 `--project-abi` 还执行原消息状态/模板/迁移 9 例、实际定位器 5 例、原观察器 14 例与类型分类 96 断言；完整 hooker/Feature/helper 再对真实 Android/DexKit API 做独立编译。

只读参考 APK：

```powershell
python scripts/tests/wx309_message_time/reference_layout_evidence.py --apk 'E:\deepseek\Wx-enh\Hchat_6.2.2.apk' --output 'E:\deepseek\Wx-enh\.dev-tools\research\wx309\message-time-reference'
```

该脚本验证用户授权 APK 的固定 SHA-256，仅取 `x02.F/B/A0` 与 `b02.invoke` 的原始 DEX 指令及方法元数据，检查真实主内容方法、bottom 位置、RelativeLayout addRule、LinearLayout indexed addView 和预绘制 Rect/左右间距形状；不会执行 APK 或处理凭据。

布局套件输出为仓库内 `build/wx309-message-time-tests/message-time-tests-*`；只读参考 APK 取证和旧回归产物仍使用外层 `.dev-tools/research` 下各自的临时目录。
