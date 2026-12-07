package android.text;

/** Only the Android boundary used by the production WeChatContact model. */
public final class TextUtils {
    private TextUtils() {}

    public static boolean isEmpty(CharSequence value) {
        return value == null || value.length() == 0;
    }
}
