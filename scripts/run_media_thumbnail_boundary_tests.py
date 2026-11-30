#!/usr/bin/env python3
"""Offline Rust/JNI → extracted plugin media → production send boundary fixture.

Requires a HOST/Linux libbsh_rs.so with --native-library. The runner reads the
specified immutable original plugin ZIP, extracts only MediaMessage,
getImageBytesFromUrl and sendWXMediaMsg, and interprets those exact snippets in
the real RustScriptInterpreter. It compiles only selected methods from the
production WeChatFileApi (constructor, canSendSilently, sendMediaMessage, log)
against tiny DexFinder/KavaReflector/TextUtils boundary fixtures. A synthetic
WXMediaMessage SDK fixture and fake six-argument AppMsgLogic method capture the
outbound object and thumbnail bytes. HTTP(S) is intercepted and restricted to
synthetic.invalid; a generated 32x32 PNG is used. No whole plugin, real avatar,
WeChat process, user data, network, Android device, or message send is used.
"""
from pathlib import Path, PurePosixPath
import argparse
import hashlib
import os
import shlex
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_PLUGIN_ZIP = Path(
    "/root/.dsh/attachments/v1/files/63/"
    "63581fbea4ccfc8e2d4d1393d5bc83ef4c0fca0a59d525f2ee340a1d24ada9cd/"
    "进退群监听.zip"
)
EXPECTED_PLUGIN_ZIP_SHA256 = "63581fbea4ccfc8e2d4d1393d5bc83ef4c0fca0a59d525f2ee340a1d24ada9cd"
DEFAULT_JSON_JAR = Path("/toolchain/json-20240303.jar")
FALLBACK_JSON_JAR = ROOT.parent / "toolchain/json-20240303.jar"
PRODUCTION = [
    "app/src/main/java/bshrs/Bridge.java",
    "app/src/main/java/bshrs/Native.java",
    "app/src/main/java/bshrs/PluginCompatibility.java",
    "app/src/main/java/bshrs/PluginDataPathCompat.java",
    "app/src/main/java/me/yun/bsh/rust/BshEngine.java",
    "app/src/main/java/me/yun/bsh/rust/Native.java",
    "app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptInterpreter.java",
    "app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSnapshot.java",
    "app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSyntaxValidator.java",
    "app/src/main/java/dev/yoo/hooks/items/script/engine/ScriptPluginEnvironment.java",
]
ANDROID_CLASS_DEFINER = ROOT / "scripts/tests/plugin_compat_runtime/bshrs/AndroidClassDefiner.java"

TEXT_UTILS = r'''package android.text;
public final class TextUtils {
    private TextUtils() {}
    public static boolean isEmpty(CharSequence value) { return value == null || value.length() == 0; }
}
'''

DEX_FINDER = r'''package dev.yoo.dexkit;
import java.lang.reflect.Method;
public final class DexFinder {
    public final Method sendFileMethod;
    public DexFinder(Method sendFileMethod) { this.sendFileMethod = sendFileMethod; }
}
'''

KAVA_REFLECTOR = r'''package dev.yoo.utils;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
public final class KavaReflector {
    private KavaReflector() {}
    public static Object invoke(Method method, Object receiver, Object... arguments) throws Throwable {
        try { return method.invoke(receiver, arguments); }
        catch (InvocationTargetException error) { throw error.getCause(); }
    }
}
'''

WX_MEDIA_MESSAGE = r'''package com.tencent.mm.opensdk.modelmsg;
public final class WXMediaMessage {
    public interface IMediaObject {}
    public IMediaObject mediaObject;
    public byte[] thumbData;
    public String title;
    public String description;
    public WXMediaMessage(IMediaObject mediaObject) { this.mediaObject = mediaObject; }
}
'''

WX_WEBPAGE_OBJECT = r'''package com.tencent.mm.opensdk.modelmsg;
public final class WXWebpageObject implements WXMediaMessage.IMediaObject {
    public String webpageUrl;
}
'''

WECHAT_FILE_API_SUPPORT = r'''package dev.yoo.hooks.api.media;
import java.lang.reflect.Method;
import android.text.TextUtils;
import dev.yoo.dexkit.DexFinder;
import dev.yoo.utils.KavaReflector;
import com.tencent.mm.opensdk.modelmsg.WXMediaMessage;
public final class WeChatFileApi {
    public interface Logger { void log(String message); }
    private final DexFinder dexFinder;
    private final Logger logger;
'''

FAKE_SIX_ARG_API = r'''package compat;
import com.tencent.mm.opensdk.modelmsg.WXMediaMessage;
public final class FakeSixArgApi {
    public static WXMediaMessage capturedMessage;
    public static String capturedAppId;
    public static String capturedName;
    public static String capturedTalker;
    public static int capturedScene;
    public static String capturedSession;
    public static byte[] capturedThumb;
    public static int calls;
    private FakeSixArgApi() {}
    public static int send(WXMediaMessage message, String appId, String name,
                           String talker, int scene, String session) {
        capturedMessage = message;
        capturedAppId = appId;
        capturedName = name;
        capturedTalker = talker;
        capturedScene = scene;
        capturedSession = session;
        capturedThumb = message == null ? null : message.thumbData;
        calls++;
        return 0;
    }
    public static void reset() {
        capturedMessage = null; capturedAppId = null; capturedName = null;
        capturedTalker = null; capturedSession = null; capturedScene = 0; capturedThumb = null; calls = 0;
    }
}
'''

JAVA_BOUNDARY_SUITE = r'''package compat;
import com.tencent.mm.opensdk.modelmsg.WXMediaMessage;
import dev.yoo.dexkit.DexFinder;
import dev.yoo.hooks.api.media.WeChatFileApi;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.net.URLStreamHandlerFactory;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.imageio.ImageIO;

public final class MediaThumbnailBoundarySuite {
    private static byte[] png;
    private static int httpStatus;
    private static int opened;
    private static int responseReads;
    private static String openedUrl;
    private static WeChatFileApi fileApi;
    private static Object delegatedObject;
    private static int delegatedCalls;

    private MediaThumbnailBoundarySuite() {}
    private static void require(boolean ok, String label) {
        if (!ok) throw new AssertionError("media thumbnail fixture failed: " + label);
    }
    private static byte[] makePng() throws Exception {
        BufferedImage image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++)
            image.setRGB(x, y, ((x + y) & 1) == 0 ? Color.CYAN.getRGB() : Color.MAGENTA.getRGB());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", out)) throw new AssertionError("PNG writer unavailable");
        return out.toByteArray();
    }
    public static void installOfflineNetworkAndSender() throws Exception {
        png = makePng();
        URL.setURLStreamHandlerFactory(new URLStreamHandlerFactory() {
            public URLStreamHandler createURLStreamHandler(String protocol) {
                if (!"http".equals(protocol) && !"https".equals(protocol)) return null;
                return new URLStreamHandler() {
                    protected URLConnection openConnection(URL url) throws IOException {
                        if (!"synthetic.invalid".equalsIgnoreCase(url.getHost()))
                            throw new IOException("offline fixture blocked non-synthetic host");
                        opened++;
                        openedUrl = url.toExternalForm();
                        return new HttpURLConnection(url) {
                            public void connect() { connected = true; }
                            public void disconnect() { connected = false; }
                            public boolean usingProxy() { return false; }
                            public int getResponseCode() { responseReads++; return httpStatus; }
                            public InputStream getInputStream() throws IOException {
                                if (httpStatus < 200 || httpStatus >= 300)
                                    throw new IOException("synthetic HTTP status " + httpStatus);
                                return new ByteArrayInputStream(png);
                            }
                        };
                    }
                };
            }
        });
        Method send = FakeSixArgApi.class.getMethod("send", WXMediaMessage.class,
                String.class, String.class, String.class, int.class, String.class);
        fileApi = new WeChatFileApi(new DexFinder(send), message -> {});
    }
    public static void setResponse(int status) { httpStatus = status; }
    public static void resetCapture() {
        opened = 0; responseReads = 0; openedUrl = null; delegatedObject = null; delegatedCalls = 0;
        FakeSixArgApi.reset();
    }
    public static byte[] expectedPng() { return png.clone(); }
    public static byte[] emptyThumb() { return new byte[0]; }
    public static boolean sameBytes(byte[] left, byte[] right) { return Arrays.equals(left, right); }
    public static String sha256(byte[] data) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder result = new StringBuilder();
        for (byte value : digest) result.append(String.format("%02x", value & 0xff));
        return result.toString();
    }
    public static int[] imageSize(byte[] data) throws Exception {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(data));
        return image == null ? new int[] {0, 0} : new int[] {image.getWidth(), image.getHeight()};
    }
    public static void sendMediaMsg(String talker, Object message, String appId) {
        delegatedObject = message;
        delegatedCalls++;
        if (!(message instanceof WXMediaMessage)) throw new AssertionError("unexpected media object type");
        fileApi.sendMediaMessage(talker, message, appId);
    }
    public static void log(String ignored) {}
    public static int openedCount() { return opened; }
    public static int responseReadCount() { return responseReads; }
    public static String openedUrl() { return openedUrl; }
    public static int fakeSendCalls() { return FakeSixArgApi.calls; }
    public static WXMediaMessage capturedMessage() { return FakeSixArgApi.capturedMessage; }
    public static Object delegatedObject() { return delegatedObject; }
    public static byte[] capturedThumb() { return FakeSixArgApi.capturedThumb; }
    public static boolean capturedArgsAreExpected(String talker) {
        return "wx4310bbd51be7d979".equals(FakeSixArgApi.capturedAppId)
                && "WeChat".equals(FakeSixArgApi.capturedName)
                && talker.equals(FakeSixArgApi.capturedTalker)
                && FakeSixArgApi.capturedScene == 2
                && FakeSixArgApi.capturedSession != null
                && FakeSixArgApi.capturedSession.startsWith("Yoo_media_");
    }
    public static boolean runNativeDirectReadSmoke() throws Exception {
        byte[] destination = new byte[png.length];
        InputStream input = new ByteArrayInputStream(png);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] chunk = new byte[1024];
        int read;
        while ((read = input.read(chunk, 0, chunk.length)) != -1) output.write(chunk, 0, read);
        byte[] copied = output.toByteArray();
        int result = input.read(destination, 0, destination.length);
        input.close();
        return result == -1 && Arrays.equals(copied, png) && Arrays.equals(destination, png);
    }
    public static void assertSuccess(String expectedThumbUrl, String expectedClickUrl, String talker)
            throws Exception {
        WXMediaMessage message = FakeSixArgApi.capturedMessage;
        require(opened == 1 && responseReads == 1, "one synthetic thumb GET");
        require(expectedThumbUrl.equals(openedUrl), "download used thumbUrl only");
        require(!expectedClickUrl.equals(openedUrl), "click-through URL is not the thumb source");
        require(delegatedCalls == 1 && delegatedObject == message, "script delegate preserved object identity");
        require(message != null && message.thumbData != null, "captured media/thumb exists");
        require(message.thumbData == capturedThumb(), "fake native boundary observed same byte[] reference");
        require(Arrays.equals(png, message.thumbData), "thumb bytes equal synthetic PNG");
        int[] size = imageSize(message.thumbData);
        require(size[0] == 32 && size[1] == 32, "thumb is decodable 32x32 PNG");
        require(capturedArgsAreExpected(talker), "real production sender forwarded six arguments");
        require(FakeSixArgApi.calls == 1, "one fake native invocation");
    }
    public static void assert404(String expectedThumbUrl, String expectedClickUrl, String talker)
            throws Exception {
        WXMediaMessage message = FakeSixArgApi.capturedMessage;
        require(opened == 1 && responseReads == 1, "one synthetic 404 GET");
        require(expectedThumbUrl.equals(openedUrl), "404 came from thumbUrl only");
        require(!expectedClickUrl.equals(openedUrl), "404 does not touch click-through URL");
        require(delegatedCalls == 1 && delegatedObject == message, "404 still delegates same message");
        require(message != null && message.thumbData != null && message.thumbData.length == 0,
                "original plugin empty-thumb fallback is preserved");
        require(capturedArgsAreExpected(talker) && FakeSixArgApi.calls == 1,
                "404 reaches fake sender without external side effects");
    }
}
'''


def source_block(source: str, marker: str) -> str:
    """Return one exact Java declaration using a small comment/string-aware brace scan."""
    start = source.find(marker)
    if start < 0:
        raise SystemExit("required source declaration missing: " + marker)
    opening = source.find("{", start)
    if opening < 0:
        raise SystemExit("declaration has no body: " + marker)
    depth = 0
    state = "code"
    escaped = False
    i = opening
    while i < len(source):
        ch = source[i]
        nxt = source[i + 1] if i + 1 < len(source) else ""
        if state == "line_comment":
            if ch == "\n": state = "code"
        elif state == "block_comment":
            if ch == "*" and nxt == "/": state = "code"; i += 1
        elif state == "string":
            if escaped: escaped = False
            elif ch == "\\": escaped = True
            elif ch == '"': state = "code"
        elif state == "char":
            if escaped: escaped = False
            elif ch == "\\": escaped = True
            elif ch == "'": state = "code"
        else:
            if ch == "/" and nxt == "/": state = "line_comment"; i += 1
            elif ch == "/" and nxt == "*": state = "block_comment"; i += 1
            elif ch == '"': state = "string"
            elif ch == "'": state = "char"
            elif ch == "{": depth += 1
            elif ch == "}":
                depth -= 1
                if depth == 0: return source[start:i + 1]
        i += 1
    raise SystemExit("unbalanced declaration body: " + marker)


def resolve_json_jar() -> Path:
    for candidate in (DEFAULT_JSON_JAR, FALLBACK_JSON_JAR):
        if candidate.is_file(): return candidate.resolve()
    raise SystemExit("local JSON jar not found; expected " + str(FALLBACK_JSON_JAR))


def read_plugin_snippets(archive: Path) -> tuple[dict[str, str], str]:
    archive_hash = hashlib.sha256(archive.read_bytes()).hexdigest()
    if archive_hash != EXPECTED_PLUGIN_ZIP_SHA256:
        raise SystemExit("original plugin ZIP SHA-256 did not match the named immutable attachment")
    with zipfile.ZipFile(archive, "r") as zf:
        candidates = [name for name in zf.namelist()
                      if PurePosixPath(name).name == "main.java"
                      and PurePosixPath(name).parent.name == "进退群监听"]
        if len(candidates) != 1:
            raise SystemExit("expected exactly one original 进退群监听/main.java entry")
        raw = zf.read(candidates[0])
    source = raw.decode("utf-8")
    snippets = {
        "MediaMessage": source_block(source, "class MediaMessage"),
        "getImageBytesFromUrl": source_block(source, "byte[] getImageBytesFromUrl(String imageUrl)"),
        "sendWXMediaMsg": source_block(source, "void sendWXMediaMsg(String groupWxid, MediaMessage mediaMsg, String appId)"),
    }
    if "InputStream is = conn.getInputStream();" not in snippets["getImageBytesFromUrl"] \
            or "buffer.write(data, 0, nRead);" not in snippets["getImageBytesFromUrl"]:
        raise SystemExit("original image download body did not match expected read/write loop")
    if "webpageObj.webpageUrl = mediaMsg.getContentUrl();" not in snippets["sendWXMediaMsg"] \
            or "wxMsg.thumbData = thumbData;" not in snippets["sendWXMediaMsg"] \
            or "sendMediaMsg(groupWxid, wxMsg, appId);" not in snippets["sendWXMediaMsg"]:
        raise SystemExit("original media method did not match expected URL/thumb/send flow")
    return snippets, archive_hash


def resolve_method_snippets(source_path: Path) -> tuple[dict[str, str], str]:
    source = source_path.read_text(encoding="utf-8")
    snippets = {
        "constructor": source_block(source, "public WeChatFileApi(DexFinder dexFinder, Logger logger)"),
        "canSendSilently": source_block(source, "public boolean canSendSilently()"),
        "sendMediaMessage": source_block(source, "public boolean sendMediaMessage(String talker, Object mediaMessage, String appId)"),
        "log": source_block(source, "private void log(String message)"),
    }
    if "mediaMessage" not in snippets["sendMediaMessage"] or "KavaReflector.invoke(" not in snippets["sendMediaMessage"]:
        raise SystemExit("production sendMediaMessage extraction failed its source guard")
    return snippets, hashlib.sha256(source_path.read_bytes()).hexdigest()


def write_java(root: Path, relative: str, content: str) -> Path:
    target = root / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8")
    return target


def build_file_api(snippets: dict[str, str]) -> str:
    return (WECHAT_FILE_API_SUPPORT
            + snippets["constructor"] + "\n"
            + snippets["canSendSilently"] + "\n"
            + snippets["sendMediaMessage"] + "\n"
            + snippets["log"] + "\n}\n")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--native-library", required=True,
                        help="HOST/Linux libbsh_rs.so, not an Android library")
    parser.add_argument("--original-plugin-zip", default=str(DEFAULT_PLUGIN_ZIP),
                        help="immutable original plugin ZIP; no archive extraction to disk")
    args = parser.parse_args()
    native = Path(args.native_library).expanduser().resolve(strict=True)
    archive = Path(args.original_plugin_zip).expanduser().resolve(strict=True)
    json_jar = resolve_json_jar()
    plugin_snippets, plugin_hash = read_plugin_snippets(archive)
    file_api_source = ROOT / "app/src/main/java/dev/yoo/hooks/api/media/WeChatFileApi.java"
    file_api_snippets, file_api_hash = resolve_method_snippets(file_api_source)
    production_sources = [ROOT / name for name in PRODUCTION]
    production_sources += sorted((ROOT / "app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess").glob("*.java"))
    production_sources += [ANDROID_CLASS_DEFINER]
    for source in production_sources:
        if not source.is_file(): raise SystemExit("required production runtime source missing: " + str(source))
    source_hashes = {str(path.relative_to(ROOT)): hashlib.sha256(path.read_bytes()).hexdigest()
                     for path in production_sources}
    source_hashes[str(file_api_source.relative_to(ROOT))] = file_api_hash

    with tempfile.TemporaryDirectory(prefix="media-thumbnail-boundary-") as temp_name:
        temp = Path(temp_name)
        classes = temp / "classes"
        classes.mkdir()
        java_sources = [
            write_java(temp, "android/text/TextUtils.java", TEXT_UTILS),
            write_java(temp, "dev/yoo/dexkit/DexFinder.java", DEX_FINDER),
            write_java(temp, "dev/yoo/utils/KavaReflector.java", KAVA_REFLECTOR),
            write_java(temp, "com/tencent/mm/opensdk/modelmsg/WXMediaMessage.java", WX_MEDIA_MESSAGE),
            write_java(temp, "com/tencent/mm/opensdk/modelmsg/WXWebpageObject.java", WX_WEBPAGE_OBJECT),
            write_java(temp, "dev/yoo/hooks/api/media/WeChatFileApi.java", build_file_api(file_api_snippets)),
            write_java(temp, "compat/FakeSixArgApi.java", FAKE_SIX_ARG_API),
            write_java(temp, "compat/MediaThumbnailBoundarySuite.java", JAVA_BOUNDARY_SUITE),
        ]
        suite = temp / "MediaThumbnailRustJniSuite.java"
        suite.write_text(r'''import java.util.Arrays;
import me.yun.bsh.rust.BshEngine;
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
public final class MediaThumbnailRustJniSuite {
    private static void require(boolean ok, String name) {
        if (!ok) throw new AssertionError("Rust/JNI boundary failed: " + name);
    }
    private static boolean evalTrue(RustScriptInterpreter engine, String source) {
        return Boolean.TRUE.equals(engine.eval(source));
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("native library and extracted script source required");
        BshEngine.setLibraryLoader(() -> System.load(args[0]));
        compat.MediaThumbnailBoundarySuite.installOfflineNetworkAndSender();
        RustScriptInterpreter engine = new RustScriptInterpreter();
        try {
            engine.addClassLoader(MediaThumbnailRustJniSuite.class.getClassLoader());
            String extracted = java.nio.file.Files.readString(java.nio.file.Paths.get(args[1]));
            String plugin = "import com.tencent.mm.opensdk.modelmsg.WXMediaMessage;"
                    + "import com.tencent.mm.opensdk.modelmsg.WXWebpageObject;"
                    + "byte[] getDefaultThumbBytes() { return compat.MediaThumbnailBoundarySuite.emptyThumb(); }"
                    + "void log(String value) { compat.MediaThumbnailBoundarySuite.log(value); }"
                    + "void sendMediaMsg(String talker, WXMediaMessage message, String appId) {"
                    + "compat.MediaThumbnailBoundarySuite.sendMediaMsg(talker, message, appId); }"
                    + "void sendText(String talker, String text) {}" + extracted;
            engine.eval(plugin);
            String directSmoke = "byte[] directExpected = compat.MediaThumbnailBoundarySuite.expectedPng();"
                    + "byte[] directBuffer = new byte[directExpected.length];"
                    + "java.io.InputStream directInput = new java.io.ByteArrayInputStream(directExpected);"
                    + "java.io.ByteArrayOutputStream directOutput = new java.io.ByteArrayOutputStream();"
                    + "int directRead; while ((directRead = directInput.read(directBuffer, 0, directBuffer.length)) != -1) {"
                    + "directOutput.write(directBuffer, 0, directRead); }"
                    + "compat.MediaThumbnailBoundarySuite.sameBytes(directOutput.toByteArray(), directExpected)"
                    + " && compat.MediaThumbnailBoundarySuite.sameBytes(directBuffer, directExpected);";
            require(evalTrue(engine, directSmoke),
                    "Rust/JNI direct ByteArrayInputStream read(byte[], off, len) mutation roundtrip");

            String talker = "synthetic-group";
            String thumbUrl = "http://synthetic.invalid/synthetic-avatar.png";
            String clickUrl = "https://click-through.invalid/synthetic-avatar-big.jpg";
            compat.MediaThumbnailBoundarySuite.setResponse(200);
            compat.MediaThumbnailBoundarySuite.resetCapture();
            String success = "MediaMessage m = new MediaMessage();"
                    + "m.setTitle(\"synthetic member\"); m.setDescription(\"synthetic only\");"
                    + "m.setThumbUrl(\"" + thumbUrl + "\"); m.setContentUrl(\"" + clickUrl + "\");"
                    + "sendWXMediaMsg(\"" + talker + "\", m, \"\"); true;";
            require(evalTrue(engine, success), "original sendWXMediaMsg executes under Rust/JNI");
            compat.MediaThumbnailBoundarySuite.assertSuccess(thumbUrl, clickUrl, talker);
            byte[] expected = compat.MediaThumbnailBoundarySuite.expectedPng();
            require(Arrays.equals(expected, compat.MediaThumbnailBoundarySuite.capturedThumb()),
                    "captured image bytes are exact");
            System.out.println("synthetic_png_bytes=" + expected.length
                    + " sha256=" + compat.MediaThumbnailBoundarySuite.sha256(expected)
                    + " decoded=32x32; url_link_separation=PASS; object_identity=PASS; real_production_send_method=PASS");

            compat.MediaThumbnailBoundarySuite.setResponse(404);
            compat.MediaThumbnailBoundarySuite.resetCapture();
            String fallback = "MediaMessage m404 = new MediaMessage();"
                    + "m404.setTitle(\"synthetic member\"); m404.setDescription(\"synthetic 404\");"
                    + "m404.setThumbUrl(\"" + thumbUrl + "\"); m404.setContentUrl(\"" + clickUrl + "\");"
                    + "sendWXMediaMsg(\"" + talker + "\", m404, \"\"); true;";
            require(evalTrue(engine, fallback), "original null/empty fallback path executes");
            compat.MediaThumbnailBoundarySuite.assert404(thumbUrl, clickUrl, talker);
            require(compat.MediaThumbnailBoundarySuite.openedCount() == 1,
                    "404 case remains synthetic and network isolated");
            System.out.println("synthetic_http_404_empty_thumb_fallback=PASS; external_network=BLOCKED; full_plugin=NOT_RUN");
        } finally { engine.close(); }
    }
}
''', encoding="utf-8")
        classpath = os.pathsep.join([str(classes), str(json_jar)])
        javac = shlex.split(os.environ.get("JAVAC", "javac"))
        java = shlex.split(os.environ.get("JAVA", "java"))
        compile_sources = production_sources + java_sources + [suite]
        subprocess.run(javac + ["--release", "17", "-encoding", "UTF-8", "-classpath", classpath,
                                "-d", str(classes)] + [str(path) for path in compile_sources], check=True)
        extracted_script = temp / "ExtractedMediaMethods.java.txt"
        extracted_script.write_text(plugin_snippets["MediaMessage"] + "\n"
                                    + plugin_snippets["getImageBytesFromUrl"] + "\n"
                                    + plugin_snippets["sendWXMediaMsg"], encoding="utf-8")
        subprocess.run(java + ["-Xcheck:jni", "-Xmx512m", "-classpath", classpath,
                               "MediaThumbnailRustJniSuite", str(native), str(extracted_script)],
                       check=True, timeout=90)
        for relative, digest in source_hashes.items():
            if hashlib.sha256((ROOT / relative).read_bytes()).hexdigest() != digest:
                raise SystemExit("source changed during media boundary fixture: " + relative)

    print("media_thumbnail_boundary_fixture=PASS; extracted_plugin_methods=3; production_WeChatFileApi_methods=4")
    print("original_plugin_zip_sha256=" + plugin_hash)
    print("production_WeChatFileApi_sha256=" + file_api_hash)
    print("native_library_sha256=" + hashlib.sha256(native.read_bytes()).hexdigest())
    print("No whole plugin, user avatar, real WeChat call, real data, network, device, or Gradle was used.")
    for relative, digest in source_hashes.items():
        print("source_sha256=" + digest + " " + relative)


if __name__ == "__main__":
    main()
