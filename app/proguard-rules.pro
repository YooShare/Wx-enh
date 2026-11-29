# Keep the signed 1.1.0 public script ABI stable while independently optimizing internals.
# Derived from the immutable h.Hchat baseline for the current dev.yoo source namespace.
-applymapping compat/public-api-yoo-1.4.0.map

# DexKit
-keep class org.luckypray.dexkit.DexKitBridge { *; }

# Miuix Nav/Compose resolves this composition local from library bytecode.
-keep class androidx.lifecycle.viewmodel.compose.** { *; }

# Rust BeanShell 的 JNI、反射桥与插件可见接口
-keep class me.yun.bsh.rust.** { *; }
-keep class bshrs.** { *; }
-keep class dev.yoo.hooks.items.script.engine.RustScriptInterpreter { *; }
-keep class dev.yoo.hooks.items.script.engine.RustScriptInterpreter$* { *; }

# Android Xml API 返回系统 XmlPullParser 实现，接口 ABI 不能重命名或收窄
-keep class org.xmlpull.v1.** { *; }

-keep class dev.yoo.hooks.items.script.ScriptPluginRuntime { *; }
-keep class dev.yoo.hooks.items.script.ScriptPluginBridge { *; }
-keep class dev.yoo.hooks.items.script.ScriptFloatingGlassBarHandle { *; }
-keep class dev.yoo.hooks.items.script.ScriptDexKitBridge { *; }
-keep class dev.yoo.hooks.items.script.ScriptWaBridge { *; }
-keep class dev.yoo.hooks.items.script.ScriptAudioBridge { *; }
-keep class dev.yoo.hooks.items.script.ScriptMessageBean { *; }
-keep class dev.yoo.hooks.items.script.ScriptQuoteMsgBean { *; }
-keep class dev.yoo.hooks.items.script.ScriptPluginRuntime$SendResult { *; }
-keep class dev.yoo.hooks.items.protobuf.ProtobufPacketRuntime$Packet { *; }
-keep class dev.yoo.hooks.api.model.ContactLabelBean { *; }
-keep class dev.yoo.hooks.api.model.WeChatContact { *; }
-keep class dev.yoo.hooks.api.model.WeChatChatroom { *; }
-keep class dev.yoo.hooks.api.model.WeChatMessage { *; }
-keep class dev.yoo.hooks.api.model.WeChatQuoteMsg { *; }
-keep class dev.yoo.hooks.api.model.WeChatImageMsg { *; }
-keep class dev.yoo.hooks.api.model.WeChatVideoMsg { *; }
-keep class dev.yoo.hooks.api.model.WeChatFileMsg { *; }
-keep class dev.yoo.hooks.api.model.WeChatTransferMsg { *; }
-keep class dev.yoo.hooks.api.model.WeChatPatMsg { *; }
-keep class dev.yoo.hooks.api.model.WeChatSnsMedia { *; }
-keep class dev.yoo.hooks.api.model.WeChatSnsPost { *; }
-keep class dev.yoo.hooks.api.model.WeChatSnsLivePhoto { *; }
-keep class dev.yoo.hooks.api.model.WeChatSnsPrepareResult { *; }
-keep class dev.yoo.hooks.api.core.WeChatApis { *; }
-keep class dev.yoo.hooks.api.runtime.WeChatDatabaseApi { *; }
-keep class dev.yoo.dexkit.DexBridgeHolder { *; }
-keep class dev.yoo.dexkit.DexFinder { *; }
-keep class dev.yoo.utils.KavaReflector { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class com.alibaba.fastjson2.** { *; }
-keep class me.hd.wauxv.plugin.api.callback.** { *; }
-keep class me.hd.wauxv.data.bean.** { *; }
-keep class me.hd.wauxv.data.bean.info.** { *; }
-keep class me.yun.silk.** { *; }
-keep class me.yun.silk.utils.** { *; }

# Wx-enh runtime metadata resolves the entry by its exact binary name.
-keep class dev.wxenh.runtime.WxEnhModule { *; }

# Module-owned script-visible compatibility APIs retain their binary names.
-keep class dev.yoo.ModernEntry { *; }
-keep class dev.yoo.ModuleEntry { *; }
-keep class dev.yoo.compat.xposed.** { *; }
-keep class dev.yoo.crash.NativeCrashBridge { *; }
-keep class dev.yoo.crash.CrashExitInfoApi30 { *; }

# Termux 终端：JNI 类的 native 方法按 Java_com_termux_terminal_JNI_* 符号绑定 libtermux.so，
# 类名/方法名一旦被 R8 改名，动态绑定就找不到符号。整包 keep 最稳。
# These excluded terminal classes are not roots. Preserve names only if another
# genuinely retained integration reaches them; public plugin/WA/JNI rules above stay intact.
-keep,allowshrinking class com.termux.terminal.** { *; }
-keep,allowshrinking class com.termux.view.** { *; }
-keepclasseswithmembernames class com.termux.terminal.JNI {
    native <methods>;
}
# 反射注入 native 库搜索路径用到的加载器
-keep class dev.yoo.loader.utils.NativeLibraryLoader { *; }
-keep,allowshrinking class dev.yoo.hooks.items.script.agent.ProotTerminalView { *; }
-keep,allowshrinking class dev.yoo.hooks.items.script.agent.ProotEnvironment { *; }

# 保留反射访问的微信内部类字段名
-keepclassmembers class * {
    java.lang.String e;
    java.lang.String f;
    java.lang.String h;
    java.lang.String i;
    java.lang.String m;
    java.lang.String d;
}
