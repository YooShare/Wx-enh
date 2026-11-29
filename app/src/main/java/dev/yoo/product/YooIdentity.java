package dev.yoo.product;

/** Private development identity; persisted, public script and JNI names stay compatible. */
public final class YooIdentity {
    public static final String NAME = "Yoo";

    private YooIdentity() {}

    /** Normalize a legacy brand-only prefix; preserve message data and tolerate short strings. */
    public static String diagnosticMessage(String message) {
        if (message == null) return null;
        final String legacyPrefix = "[Wx-enh:";
        if (!message.startsWith(legacyPrefix)) return message;
        return "[Yoo:" + message.substring(legacyPrefix.length());
    }
}
