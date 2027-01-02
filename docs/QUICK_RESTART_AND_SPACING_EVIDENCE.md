# 快捷重启与消息上间距维护依据

本维护记录只移植上游 `Hchat-dev/Hchat` 的快捷重启思路，并修复 Wx-enh 消息显示时间的运行时上间距映射。上游 `102` 分支当前对应提交 `73ac8d311594d1ecc0a873a9a5119b1144fbbcd7`；没有把无关功能合并进 Wx-enh，也没有 cherry-pick 两个无共同历史的仓库。

## 微信原生重启静态证据

本地 APK 通过 DexSQL 只读检查，三版都唯一定位到同时包含 `MicroMsg.KillProcessHelperActivity` 与 `killAllProcessAndRestartLauncher` 字符串的方法；参数为 `(android.content.Context, boolean)`、返回 `void`。对应 helper Activity 都有指向方法声明类的 static companion 字段。实现动态定位该方法，并在运行时确认签名、静态 companion 唯一性、运行时指纹和 ClassLoader；不依赖下面记录的混淆类/方法别名。

| 微信版本 | APK SHA-256 | DEX 中方法别名 |
| --- | --- | --- |
| 8.0.78 | `41F7DC1F720767FA78FA20DD13EA034B817BBF6EBD23DFD1324C647499C9C1BA` | `Lkc5/a;->a(Context, boolean): void` |
| 8.0.80 | `024C53BFC192C463D56B66A676D9133F6D5B1CDCD435601D02D4F6632A333152` | `Lbd5/a;->a(Context, boolean): void` |
| 8.0.81 | `60D653E1AB015A9F7A186771FCDE6F9DFACCB20EF0DE7F38BC7A917D157D83DB` | `Lxh5/a;->a(Context, boolean): void` |

方法 smali 表明布尔参数 `true` 进入可选确认分支；调用传 `false`，交由微信自身完成重启流程。设置仍使用旧 feature ID `quick_terminate`、偏好文件 `Yoo_quick_terminate_config` 和键 `quick_terminate_enable`，用户原开关不迁移、不丢失。首次在运行中的微信内开启后需要重启一次，之后才由安装期解析准备菜单动作。静态 DEX 证据不等于调用成功、账号安全弹窗或冷启动过程已经过真实设备验证；本维护未运行微信或做真机验收。

## 消息时间上间距问题

设置页保存与偏好变化监听链路正常，问题出在旧几何变换：布局最后计算 `max(2dp + effectiveTop, 0)`，但 `effectiveTop` 旧值为 `storedTop - 18`。在已保存范围 `-6…12dp` 中，即使最大值也只有 `2 + 12 - 18 = -4dp`，全被安全下限压成 0，看起来像输入无效。

现在映射为 `effectiveTop = storedTop - 2`，抵消布局固定的 2dp gap。最终 top margin 等于 `max(storedTop, 0)`：默认 0 的视觉间距不变，负值仍不会覆盖消息主体，正值能产生对应上间隔。左/右/下边距、偏好键、范围和恢复默认行为未改变。生产布局合成回归覆盖整个 `-6…12dp` 范围，并直接检查最终 `RelativeLayout.LayoutParams.topMargin`；`python -B scripts/run_wx309_message_time_tests.py --probe-bottom` 执行结果为 35 项通过。合成模型不替代真实 Android/微信布局测量，设备外观仍需复测。
