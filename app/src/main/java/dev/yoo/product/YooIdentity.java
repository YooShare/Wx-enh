package dev.yoo.product;

/** Private development identity; persisted, public script and JNI names stay compatible. */
public final class YooIdentity {
    public static final String NAME = "Yoo";

    private YooIdentity() {}

    /** Normalize only module-owned diagnostic prefixes; preserve the message and original cause. */
    public static String diagnosticMessage(String message) {
        if (message == null) return null;
        if (message.startsWith("[Hchat:")) return "[Yoo:" + message.substring(7);
        if (message.startsWith("[Wx-enh:")) return "[Yoo:" + message.substring(8);
        return message;
    }
}
