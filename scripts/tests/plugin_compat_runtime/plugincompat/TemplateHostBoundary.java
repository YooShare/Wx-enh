package plugincompat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Synthetic API receiver for selected extracted-template calls, never the real WeChat host. */
public final class TemplateHostBoundary {
    public final List<String> quotes = new ArrayList<>();

    public boolean sendQuoteMsg(String talker, long id, String text) {
        quotes.add(talker + "|" + id + "|" + text);
        return true;
    }
    public boolean sendQuoteMsg(String talker, String text, long id) {
        quotes.add(talker + "|" + id + "|" + text);
        return true;
    }
    public static void deliver(Consumer<Object> callback, Object value) { callback.accept(value); }
    public static String acceptBytes(byte[] value) {
        return new String(value, java.nio.charset.StandardCharsets.UTF_8);
    }
    public static String[] selectBytes(Object value) { return new String[] {"object"}; }
    public static String[] selectBytes(byte[] value) { return new String[] {"bytes"}; }
    public static String byteArrayClassName(byte[] value) { return value.getClass().getName(); }
}
