package fixture;

import android.app.Activity;
import android.os.Bundle;
import bsh.Interpreter;
import bsh.ScriptSyntaxValidator;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Complete scripts are parsed, never evaluated. Only extracted installation/dispatch is run. */
public final class ScanNoPlusFixture {
    private static int checks;
    private static Interpreter active;
    private static String worker;
    private static boolean cancelAfterFirst, replayFallback;
    private static CountDownLatch finished;
    private static Thread queryThread;
    private static int historyDialogs, clearDialogs;
    private static final List<String> queries = new ArrayList<>();
    private static final List<String> forbiddenQueries = new ArrayList<>();
    private static final List<String> logs = new ArrayList<>();
    private static final List<String> records = new ArrayList<>();
    private static final List<String> sends = new ArrayList<>();
    private static final List<String> EXPECTED_QUERIES = List.of(
            "result_content|result_code_name", "result_qbar_result_list", "onDecodeSuccess result size",
            "result_content|result_code_name", "resortCodeList no bad code",
            "RecogQBarOfImageFileResultEvent is null.", "recog result size:", "not same filepath",
            "mRecogResultListener callback:", "select codeString", "codeString",
            "[handleCode-dealQBarString]|qbarString is empty");
    private static final List<String> EXPECTED_HOOKS = List.of("bundle", "decode", "decodeBundle",
            "gallery", "galleryCode", "imageNull", "imageSize", "imagePath", "imageWeb", "media", "mediaCode");

    public static class ImageQBarDataBean {}
    public static class RecogQBarOfImageFileResultEvent {}
    public static class Targets {
        public void bundle(Bundle value) {}
        public void decode() {}
        public void decodeBundle(Bundle value) {}
        public void gallery() {}
        public void galleryCode() {}
        public void imageNull(RecogQBarOfImageFileResultEvent value) {}
        public void imageSize(RecogQBarOfImageFileResultEvent value) {}
        public void imagePath(RecogQBarOfImageFileResultEvent value) {}
        public void imageWeb(RecogQBarOfImageFileResultEvent value) {}
        public void media(ImageQBarDataBean value) {}
        public void mediaCode(ImageQBarDataBean value) {}
        public int irrelevant() { return 0; }
        public void replay(Activity activity, String content, int a, int b, String code,
                           int c, int d, Bundle ext, boolean first, boolean second,
                           int e, int f, int g, int h) {}
        public boolean menuBuild() { return true; }
        public void menuClick(Object a, Object b, int c, long d) {}
    }

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message + " queries=" + queries + " logs=" + logs);
    }
    private static Method method(String name) {
        return Arrays.stream(Targets.class.getDeclaredMethods()).filter(item -> item.getName().equals(name))
                .findFirst().orElseThrow();
    }
    public static Object findMemberList(Object anchors) throws Exception {
        String key = String.join("|", Arrays.stream((Object[]) anchors).map(String::valueOf).toArray(String[]::new));
        queries.add(key);
        queryThread = Thread.currentThread();
        if (key.contains("dyna plus config") || key.contains("processOnItemClick")) {
            forbiddenQueries.add(key);
            throw new AssertionError("Forbidden home-menu lookup: " + key);
        }
        if (cancelAfterFirst && queries.size() == 1) active.set("hookCancelled", true);
        String name = switch (key) {
            case "result_content|result_code_name" -> "bundle";
            case "result_qbar_result_list" -> "decode";
            case "onDecodeSuccess result size" -> "decodeBundle";
            case "resortCodeList no bad code" -> "galleryCode";
            case "RecogQBarOfImageFileResultEvent is null." -> "imageNull";
            case "recog result size:" -> "imageSize";
            case "not same filepath" -> "imagePath";
            case "mRecogResultListener callback:" -> "imageWeb";
            case "select codeString" -> "media";
            case "codeString" -> "mediaCode";
            case "[handleCode-dealQBarString]|qbarString is empty", "weixin://qr/|weixin://wxpay/bizpayurl" -> replayFallback ? null : "replay";
            case "weixin://wxpay/bizpayurl|weixin://wxpay/pcpayurl" -> "replay";
            default -> throw new AssertionError("Unexpected scan lookup: " + key);
        };
        List<Object> result = new ArrayList<>();
        result.add("synthetic non-member");
        result.add(method("irrelevant"));
        if (name != null) result.add(method(name));
        if (key.equals("result_content|result_code_name")) result.add(method("gallery"));
        return result;
    }
    public static void log(String text) {
        logs.add(text);
        if (text.equals("扫码记录后台 hook 完成") || text.startsWith("扫码记录后台 hook 失败:")) finished.countDown();
    }
    public static void recordCallback(String kind) { records.add(kind); }
    public static void showHistory() { historyDialogs++; }
    public static void clearHistory() { clearDialogs++; }
    public static void send(String talker, String text) { sends.add(talker + "|" + text); }

    private static Interpreter fresh() throws Exception {
        queries.clear(); forbiddenQueries.clear(); logs.clear(); records.clear(); sends.clear();
        XposedBridge.hooks.clear(); historyDialogs = clearDialogs = 0;
        cancelAfterFirst = replayFallback = false;
        queryThread = null;
        finished = new CountDownLatch(1);
        active = new Interpreter();
        active.eval(worker);
        return active;
    }
    private static void parsedOnly(String[] args) throws Exception {
        for (int i = 0; i < 3; i++) {
            String source = Files.readString(Path.of(args[i]));
            ScriptSyntaxValidator.Result result = ScriptSyntaxValidator.validate(source);
            check(result.error == null, "Full parse " + args[i] + ": " + result.error + ":" + result.line);
        }
        System.out.println("PASS full_script_parse_only baseline optimized candidate; no top-level evaluation");
    }
    private static void realWorker() throws Throwable {
        Interpreter interpreter = fresh();
        Thread caller = Thread.currentThread();
        interpreter.eval("startHookWorker();");
        check(finished.await(10, TimeUnit.SECONDS), "Actual ScanHistoryHookWorker finishes");
        check(queryThread != null && queryThread != caller && queryThread.getName().equals("ScanHistoryHookWorker"), "Real background Java thread");
        queryThread.join(3000);
        check(!queryThread.isAlive(), "Worker thread exited");
        check(Boolean.TRUE.equals(interpreter.get("hookStarted")) && Boolean.TRUE.equals(interpreter.get("hookFinished")), "Worker success state");
        check(queries.equals(EXPECTED_QUERIES), "Only original 12 scan/replay anchor queries");
        check(forbiddenQueries.isEmpty(), "Zero plus-menu lookups");
        check(XposedBridge.hooks.stream().map(item -> item.method.getName()).toList().equals(EXPECTED_HOOKS), "All 11 scan hooks installed in original order");
        check(interpreter.get("replayMethod").equals(method("replay")), "Replay handler selection retained");
        check(interpreter.get("replayClass") == Targets.class, "Replay class retained");
        int count = queries.size();
        interpreter.eval("startHookWorker();");
        check(queries.size() == count && XposedBridge.hooks.size() == 11, "Duplicate worker installation skipped");
        for (XposedBridge.Unhook handle : XposedBridge.hooks) handle.callback.invokeAfter(new XC_MethodHook.MethodHookParam());
        check(records.equals(List.of("bundle", "decode-list", "decode-success", "gallery-result-run", "gallery-code-run",
                "image-event-gallery-null", "image-event-gallery-size", "image-event-gallery-path", "image-event-webview",
                "media-select", "media-codeString")), "Capture callbacks still dispatch to original kinds");
        interpreter.eval("onUnload();");
        check(XposedBridge.hooks.stream().allMatch(item -> item.unhookCount == 1), "Every installed synthetic hook unhooked once");
        check(((List<?>) interpreter.get("hookList")).isEmpty(), "Hook handle list cleared");
        check(((java.util.Set<?>) interpreter.get("hookedKeys")).isEmpty(), "Hook key set cleared");
        check(Boolean.TRUE.equals(interpreter.get("hookCancelled")) && Boolean.FALSE.equals(interpreter.get("hookStarted"))
                && Boolean.FALSE.equals(interpreter.get("hookFinished")), "Unload state retained");
        System.out.println("PASS actual_worker 12 scan_queries 11 scan_hooks zero_plus_queries callbacks unload duplicate_start");
    }
    private static void cancellationAndFallback() throws Exception {
        Interpreter interpreter = fresh();
        interpreter.eval("hookCancelled = true; resolveAndHookByDexKit();");
        check(queries.isEmpty() && XposedBridge.hooks.isEmpty(), "Pre-cancelled worker performs no lookup");
        interpreter = fresh();
        cancelAfterFirst = true;
        interpreter.eval("resolveAndHookByDexKit();");
        check(queries.equals(List.of(EXPECTED_QUERIES.get(0))), "Cancellation stops before later scan groups");
        check(XposedBridge.hooks.size() == 1 && XposedBridge.hooks.get(0).method.equals(method("bundle")), "First group installation retained");
        interpreter = fresh();
        replayFallback = true;
        interpreter.eval("resolveAndHookByDexKit();");
        check(queries.size() == 14 && queries.subList(0, 12).equals(EXPECTED_QUERIES), "Original replay fallback order retained");
        check(queries.get(12).equals("weixin://qr/|weixin://wxpay/bizpayurl")
                && queries.get(13).equals("weixin://wxpay/bizpayurl|weixin://wxpay/pcpayurl"), "Both replay fallback anchors retained");
        check(interpreter.get("replayMethod").equals(method("replay")) && forbiddenQueries.isEmpty(), "Fallback resolves without plus lookup");
        System.out.println("PASS pre_and_between_group_cancellation replay_fallback_anchors");
    }
    private static void settingsAndCommands() throws Exception {
        Interpreter interpreter = fresh();
        interpreter.eval("openSettings();");
        check(historyDialogs == 1, "Module settings opens history");
        for (String text : new String[]{"扫码记录", "#扫码记录", " 扫码记录 "}) {
            interpreter.set("input", text);
            check(Boolean.TRUE.equals(interpreter.eval("return onClickSendBtn(input);")), "History command consumed");
        }
        check(historyDialogs == 4, "History aliases retained");
        interpreter.set("input", "扫码记录清空");
        check(Boolean.TRUE.equals(interpreter.eval("return onClickSendBtn(input);")) && clearDialogs == 1, "Clear command dispatches confirmation only");
        interpreter.set("input", "扫码记录发送");
        check(Boolean.TRUE.equals(interpreter.eval("return onClickSendBtn(input);"))
                && sends.equals(List.of("synthetic-talker|synthetic-history:20")), "Send command arguments retained at synthetic boundary");
        interpreter.set("input", "ordinary text");
        check(Boolean.FALSE.equals(interpreter.eval("return onClickSendBtn(input);")), "Ordinary text passes through");
        check(Boolean.FALSE.equals(interpreter.eval("return onClickSendBtn(null);")), "Null input passes through");
        check(queries.isEmpty() && XposedBridge.hooks.isEmpty(), "Settings and command dispatch do not query menu or install hooks");
        System.out.println("PASS openSettings history_aliases clear_confirmation send_arguments ordinary_and_null_passthrough");
    }
    public static void main(String[] args) throws Throwable {
        parsedOnly(args);
        worker = Files.readString(Path.of(args[3]));
        realWorker();
        cancellationAndFallback();
        settingsAndCommands();
        System.out.println("PASS ScanNoPlusFixture checks=" + checks);
    }
}
