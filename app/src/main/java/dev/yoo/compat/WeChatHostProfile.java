package dev.yoo.compat;

/**
 * Exact, APK-verified host contracts. A version-name/code mismatch never falls back
 * to a neighbouring version. Unknown hosts may load through WeChatHostCompatibility,
 * but must discover their own capabilities rather than borrowing these names.
 * Android applicationId and public module APIs are independent.
 */
public final class WeChatHostProfile {
    public static final String TARGET_PACKAGE = "com.tencent.mm";
    public static final WeChatHostProfile WX_8078 = new WeChatHostProfile("8.0.78", 3180L);
    public static final WeChatHostProfile WX_8080 = new WeChatHostProfile("8.0.80", 3220L);

    public final String versionName;
    public final long versionCode;
    public final String messageClassName;
    public final String storageClassName;
    public final String messageServiceClassName;
    public final String messageRegistryClassName;
    public final String messageClockClassName;
    public final String messageInsertMethodName;
    public final String messageStorageGetterName;
    public final String messageClockMethodName;
    public final String messageLookupMethodName;
    public final String messageFlagGetterName;
    public final String messageSendSetterName;
    public final String messageTalkerSetterName;
    public final String messageStatusSetterName;
    public final String messageContentSetterName;
    public final String messageTimeSetterName;
    public final String localMessageLocatorVersion;
    public final String adapterBindMethodName;
    public final String adapterPayloadBindMethodName;
    public final String adapterHolderClassName;
    public final String adapterItemMethodName;
    public final String quoteMethodName;
    public final String quoteExtraClassName;
    public final String snsRouterClassName;
    public final String qbarHandlerClassName;
    public final String qbarCallbackClassName;
    public final String qbarResultClassName;

    private WeChatHostProfile(String versionName, long versionCode) {
        this.versionName = versionName;
        this.versionCode = versionCode;
        boolean newer = versionCode == 3220L;
        messageClassName = newer ? "com.tencent.mm.storage.f9" : "com.tencent.mm.storage.e9";
        storageClassName = newer ? "com.tencent.mm.storage.g9" : "com.tencent.mm.storage.f9";
        messageServiceClassName = newer ? "gp3.c4" : "tn3.c4";
        messageRegistryClassName = newer ? "zp0.j1" : "gp0.j1";
        messageClockClassName = newer ? "w41.ba" : "b41.aa";
        messageInsertMethodName = newer ? "Zb" : "yb";
        messageStorageGetterName = newer ? "Oj" : "lj";
        messageClockMethodName = newer ? "o" : "n";
        messageLookupMethodName = newer ? "U3" : "O3";
        messageFlagGetterName = newer ? "s0" : "r0";
        messageSendSetterName = newer ? "j1" : "k1";
        messageTalkerSetterName = newer ? "t1" : "u1";
        messageStatusSetterName = newer ? "s1" : "t1";
        messageContentSetterName = newer ? "a1" : "b1";
        messageTimeSetterName = newer ? "d1" : "e1";
        localMessageLocatorVersion = newer ? "wx8080-native-notice-2" : "wx8078-native-notice-2";
        adapterBindMethodName = newer ? "C0" : "E0";
        adapterPayloadBindMethodName = newer ? "D0" : "F0";
        adapterHolderClassName = newer ? "qw5.s0" : "vv5.s0";
        adapterItemMethodName = newer ? "W0" : "X0";
        quoteMethodName = newer ? "I1" : "V1";
        quoteExtraClassName = newer ? "ga5.i" : "p95.i";
        snsRouterClassName = newer ? "aj4.b" : "hi4.b";
        qbarHandlerClassName = newer ? "r84.v" : "v74.v";
        qbarCallbackClassName = newer ? "b84.d" : "f74.d";
        qbarResultClassName = newer ? "gd5.tc0" : "pc5.kc0";
    }

    public static WeChatHostProfile forVersion(String versionName, long versionCode) {
        if (WX_8078.versionCode == versionCode && WX_8078.versionName.equals(versionName)) return WX_8078;
        if (WX_8080.versionCode == versionCode && WX_8080.versionName.equals(versionName)) return WX_8080;
        return null;
    }

    public static boolean supports(String versionName, long versionCode) {
        return forVersion(versionName, versionCode) != null;
    }
}
