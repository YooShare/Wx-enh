import dev.yoo.hooks.items.script.engine.ClassicPluginEnvironment;
import dev.yoo.hooks.items.script.engine.ClassicScriptInterpreter;
import dev.yoo.hooks.items.script.engine.ScriptInterpreter;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import bsh.BshMethod;

/** Runs the real Runtime bootstrap text against the production classic adapter and synthetic edges. */
public final class ClassicHostFixture {
    private static int checks;
    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
    private static void eq(Object expected, Object actual, String what) {
        check(java.util.Objects.equals(expected, actual), what + " expected=" + expected + " actual=" + actual);
    }

    public static final class RuntimeMock {
        final Map<String, String> wrappers = new LinkedHashMap<>();
        String lastPluginId, lastCallback, lastMethod, lastEvalCode;
        Object lastCallbackArgument;
        int callbackRegistrations, evalCalls;
        public void useCallback(String pluginId, Object engine, String callbackName, String methodName) throws Exception {
            lastPluginId = pluginId;
            lastCallback = callbackName;
            lastMethod = methodName;
            callbackRegistrations++;
            if (!wrappers.containsKey(callbackName)) throw new IllegalArgumentException("missing wrapper " + callbackName);
            ((ScriptInterpreter) engine).eval(wrappers.get(callbackName).replace("fixtureHandler", methodName));
        }
        public void evalCode(String pluginId, Object engine, String code) throws Exception {
            lastPluginId = pluginId;
            lastEvalCode = code;
            evalCalls++;
            ((ScriptInterpreter) engine).eval(code);
        }
        public void capture(Object value) { lastCallbackArgument = value; }
    }

    public static final class WaMock {
        Object[] lastMusicVideo;
        final List<String> quotes = new ArrayList<>();
        public boolean sendQuoteMsg(String talker, long id, String text) {
            quotes.add(talker + "|" + id + "|" + text); return true;
        }
        public boolean sendQuoteMsg(String talker, String text, long id) {
            quotes.add(talker + "|" + id + "|" + text); return true;
        }
        public void shareMusicVideo(String talker, String title, String description, String musicUrl,
                String musicDataUrl, String singerName, int duration, String songLyric,
                byte[] thumbData, String appId) {
            lastMusicVideo = new Object[]{talker, title, description, musicUrl, musicDataUrl,
                    singerName, duration, songLyric, thumbData, appId};
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("template.bsh wrappers-dir signatures.txt");
        Path template = Path.of(args[0]);
        Path wrappers = Path.of(args[1]);
        Path root = Files.createTempDirectory(Path.of("."), "host-fixture-").toAbsolutePath().normalize();
        Path scriptDir = Files.createDirectories(root.resolve("scripts"));
        Path pluginDir = Files.createDirectories(root.resolve("plugin"));
        Path cacheDir = Files.createDirectories(root.resolve("cache"));
        try (ClassicScriptInterpreter engine = new ClassicScriptInterpreter()) {
            RuntimeMock runtime = new RuntimeMock();
            for (String name : new String[]{"onLoad", "onUnload", "openSettings", "onClickSendBtn",
                    "onLongClickSendBtn", "onHandleMsg", "onImageDownload", "onVideoDownload",
                    "onFinderMediaDownload", "onMemberChange", "onNewFriend", "onProtobufPacket"}) {
                runtime.wrappers.put(name, Files.readString(wrappers.resolve(name + ".bsh"), StandardCharsets.UTF_8));
            }
            WaMock wa = new WaMock();
            engine.set("__yoo_runtime", runtime);
            engine.set("__yoo_engine", engine);
            engine.set("wa", wa);
            engine.set("pluginId", "fixture-plugin");
            engine.set("runtimeCapture", runtime);
            ClassicPluginEnvironment.bindDirectories(engine, scriptDir.toFile(), pluginDir.toFile(), cacheDir.toFile());

            String bootstrap = Files.readString(template, StandardCharsets.UTF_8);
            engine.eval(bootstrap);
            Set<String> actual = new HashSet<>();
            for (BshMethod method : engine.scriptObject().getNameSpace().getMethods()) {
                List<String> types = new ArrayList<>();
                for (Class<?> type : method.getParameterTypes()) types.add(type == null ? "?" : type.getSimpleName());
                actual.add(method.getReturnType().getSimpleName() + "|" + method.getName() + "|" + String.join(",", types));
            }
            List<String> expected = Files.readAllLines(Path.of(args[2]));
            eq(282, expected.size(), "exact original global declaration count");
            for (String signature : expected) check(actual.contains(signature), "missing global signature " + signature);
            check(engine.methods().contains("shareMusicVideo"), "music-video global installed");
            System.out.println("PASS installed Runtime bootstrap declarations; methods=" + engine.methods().size());

            eq(pluginDir.toString(), engine.eval("return pluginDir.getAbsolutePath();"), "String directory absolute-path compatibility");
            eq(pluginDir.toString(), engine.eval("return pluginDirPath;"), "String path alias");
            check(engine.eval("return pluginDirFile instanceof java.io.File;").equals(Boolean.TRUE), "File directory binding");
            eq(pluginDir.toString(), engine.eval("return pluginDirFile.getAbsolutePath();"), "File directory absolute path");

            engine.eval("void fixtureHandler(Object value) { runtimeCapture.capture(value); }");
            engine.eval("useCallback(\"onHandleMsg\", \"fixtureHandler\");");
            eq("fixture-plugin", runtime.lastPluginId, "callback plugin id");
            eq("onHandleMsg", runtime.lastCallback, "callback alias");
            eq("fixtureHandler", runtime.lastMethod, "callback method");
            check(engine.methods().contains("onHandleMsg"), "callback wrapper installed");
            engine.eval("onHandleMsg(\"callback-payload\");");
            eq("callback-payload", runtime.lastCallbackArgument, "callback payload reaches handler");

            engine.eval("eval(\"int evalCodeMarker = 731;\");");
            eq("fixture-plugin", runtime.lastPluginId, "evalCode plugin id");
            eq("int evalCodeMarker = 731;", runtime.lastEvalCode, "evalCode exact code forwarding");
            eq(731, engine.eval("return evalCodeMarker;"), "evalCode source executed in the same interpreter");

            byte[] thumbnail = new byte[]{4, 9, 15};
            engine.set("fixtureThumb", thumbnail);
            engine.eval("shareMusicVideo(\"room@chatroom\", \"song title\", \"desc\", \"https://music\", \"https://data\", \"singer\", 198, \"lyric\", fixtureThumb, \"app-id\");");
            Object[] argsOut = wa.lastMusicVideo;
            check(argsOut != null && argsOut.length == 10, "shareMusicVideo reached bridge");
            eq("room@chatroom", argsOut[0], "shareMusicVideo talker");
            eq("song title", argsOut[1], "shareMusicVideo title");
            eq("desc", argsOut[2], "shareMusicVideo description");
            eq("https://music", argsOut[3], "shareMusicVideo musicUrl");
            eq("https://data", argsOut[4], "shareMusicVideo musicDataUrl");
            eq("singer", argsOut[5], "shareMusicVideo singer");
            eq(198, argsOut[6], "shareMusicVideo duration");
            eq("lyric", argsOut[7], "shareMusicVideo lyric");
            check(argsOut[8] == thumbnail, "shareMusicVideo thumbnail identity");
            eq("app-id", argsOut[9], "shareMusicVideo appId");
            engine.eval("sendQuoteMsg(\"room\", 7L, \"one\"); sendQuoteMsg(\"room\", \"two\", 8L);");
            eq(Arrays.asList("room|7|one", "room|8|two"), wa.quotes, "both quote overloads");
            System.out.println("PASS callback/evalCode/directory/shareMusicVideo bridge checks");
        }
        for (String callback : new String[]{"onLoad", "onUnload", "openSettings", "onClickSendBtn", "onLongClickSendBtn",
                "onHandleMsg", "onImageDownload", "onVideoDownload", "onFinderMediaDownload", "onMemberChange", "onNewFriend", "onProtobufPacket"}) {
            String wrapper = Files.readString(wrappers.resolve(callback + ".bsh"));
            java.util.regex.Matcher match = java.util.regex.Pattern.compile("^(void|boolean)\\s+\\w+\\(([^)]*)\\)").matcher(wrapper);
            check(match.find(), "callback signature " + callback);
            List<String> names = new ArrayList<>();
            if (!match.group(2).isBlank()) for (String parameter : match.group(2).split(",")) names.add(parameter.trim().substring(parameter.trim().lastIndexOf(' ') + 1));
            String handler = match.group(1) + " fixtureHandler(" + match.group(2) + ") { hits++; seen = new Object[]{"
                    + String.join(",", names) + "}; " + (match.group(1).equals("boolean") ? "return true;" : "") + " }";
            try (ClassicScriptInterpreter engine = new ClassicScriptInterpreter()) {
                engine.eval("int hits = 0; Object[] seen; " + handler);
                engine.eval(wrapper);
                List<String> arguments = new ArrayList<>();
                Object[] values = new Object[names.size()];
                for (int i = 0; i < names.size(); i++) {
                    values[i] = callback.equals("onNewFriend") && i == 2 ? Integer.valueOf(17) : "value-" + i;
                    engine.set("arg" + i, values[i]); arguments.add("arg" + i);
                }
                Object returned = engine.eval(callback + "(" + String.join(",", arguments) + ");");
                eq(1, engine.get("hits"), callback + " callback once");
                check(Arrays.equals(values, (Object[]) engine.get("seen")), callback + " argument identity/order");
                if (match.group(1).equals("boolean")) eq(Boolean.TRUE, returned, callback + " result");
            }
        }
        System.out.println("PASS classic host fixture: " + checks + " assertions");
    }
}
