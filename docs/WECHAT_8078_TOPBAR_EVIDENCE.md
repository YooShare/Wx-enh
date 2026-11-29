# 微信8.0.78设置顶栏原生入口证据

目标：微信8.0.78（3180）/ ARM64，原APK SHA-256 `41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba`。仅针对本版，不外推其它微信版本。

## 页与真实继承

`MainSettingsUI → BaseSettingPrefUI → BaseSettingUI → BaseMvvmActivity → VASActivity → VASActivityJava → MMActivity`。

- MainSettingsUI没有声明onCreate/onResume。最近onCreate owner为BaseSettingPrefUI（code `0x2d4970`），onResume owner为VASActivity（code `0x4c3eb0`）。必须递归查具体方法，after回调严守MainSettingsUI实例范围，不干预其它页面。
- `MMActivity.addTextOptionMenu(int,String,MenuItem.OnMenuItemClickListener)`，code `0x47f488`，真实存在。原生controller同menu ID先移除描述符再添加并刷新；菜单项默认可见、enabled。
- 原生 `setShowAsAction` 使用常量2（SHOW_AS_ACTION_ALWAYS）；该结构证据不能替代设备屏幕位置、VAS模式与其它模块共存的实际验收。

生产只调用明文三参原生API，不依赖混淆controller，不自行制造Toolbar，也不在onPrepareOptionsMenu触发反复刷新。入口标题Wx-enh，独有ID -1464350006，点击只走原SettingsUI.show。旧列表代理/provider/Location/fake资源注入移除；独立QuickTerminate加号菜单保持。

当前工具清单无DexClub和tool_search；本轮不声称通过它运行。证据来自已保存的同目标APK离线DEX指令，在 `toolchain/yoo142r/topbar-native-detail.json` 与 `topbar-page-evidence.json`，其中地址为DEX偏移。未操作真实微信或数据库。专项检查由真实Java helper JVM断言和静态源合同分别记录，不宣称设备UI/ART已验证。
