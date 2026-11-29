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
}
