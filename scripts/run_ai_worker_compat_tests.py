#!/usr/bin/env python3
"""Run the AI plugin callback using real Rust/JNI, real JSON, and a no-network HTTP fixture.

The optional user ZIP is read only; its Authorization line is replaced in memory
before any source is written or executed. No credentials, payload or response is
printed. Every URL is handled by a local fixture, never an actual connection.
"""
from pathlib import Path
import argparse
import os
import re
import shlex
import subprocess
import tempfile
import zipfile
from run_mutable_array_compat_tests import PRODUCTION, ANDROID_CLASS_DEFINER

ROOT = Path(__file__).resolve().parents[1]
HOST = r'''
package aiworker;

import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import me.yun.bsh.rust.BshEngine;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.*;

public final class AiWorkerSuite {
    public static final class Quote {
        public String getTitle() { return "/ai synthetic-question"; }
        public String getContent() { return "synthetic-quote"; }
    }
    public static final class Message {
        private final boolean quote;
        Message(boolean quote) { this.quote = quote; }
        public String getTalker() { return "synthetic-room"; }
        public String getContent() { return quote ? "<msg><appmsg><title>/ai synthetic-question</title></appmsg></msg>" : "/ai synthetic-question"; }
        public boolean isSend() { return true; }
        public String getSendTalker() { return "synthetic-self"; }
        public boolean isGroupChat() { return true; }
        public boolean isText() { return !quote; }
        public boolean isSystem() { return false; }
        public boolean isQuote() { return quote; }
        public Quote getQuoteMsg() { return quote ? new Quote() : null; }
    }
    public static final class Fixture {
        volatile String stage = "callback";
        volatile Throwable failure;
        volatile int sends;
        volatile int httpCalls;
        volatile String xml;
        final CountDownLatch done = new CountDownLatch(1);
        public void stage(String value) { stage = value; }
        public void log(Object ignored) {}
        public void failed(Throwable error) { failure = error; done.countDown(); }
        public void finished() { done.countDown(); }
        public void send(String talker, String content) {
            if (!"synthetic-room".equals(talker)) throw new AssertionError("wrong synthetic target");
            xml = content; sends++;
        }
    }
    private static Fixture current;
    private static final class LocalConnection extends HttpURLConnection {
        final ByteArrayOutputStream request = new ByteArrayOutputStream();
        LocalConnection(URL url) { super(url); }
        public void connect() {}
        public void disconnect() {}
        public boolean usingProxy() { return false; }
        public OutputStream getOutputStream() { return request; }
        public int getResponseCode() { current.httpCalls++; return HTTP_OK; }
        public InputStream getInputStream() {
            return new ByteArrayInputStream("{\"choices\":[{\"message\":{\"content\":\"synthetic-answer\"}}]}".getBytes(StandardCharsets.UTF_8));
        }
    }
    public static void main(String[] args) throws Exception {
        BshEngine.setLibraryLoader(() -> System.load(args[0]));
        URL.setURLStreamHandlerFactory(protocol -> new URLStreamHandler() {
            protected URLConnection openConnection(URL url) { return new LocalConnection(url); }
        });
        String source = Files.readString(Path.of(args[1]));
        for (boolean quote : new boolean[] {false, true}) {
            current = new Fixture();
            try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
                engine.addClassLoader(AiWorkerSuite.class.getClassLoader());
                engine.set("fixture", current);
                engine.eval("void log(Object value) { fixture.log(value); } "
                        + "String getTargetTalker() { return \"synthetic-room\"; } "
                        + "void putBoolean(String key, boolean value) {} boolean getBoolean(String key, boolean fallback) { return true; } "
                        + "String getFriendDisplayName(String user, String room) { return \"synthetic-name\"; } "
                        + "String getFriendNickName(String user) { return \"synthetic-name\"; } "
                        + "String getFriendName(String user, String room) { return \"synthetic-name\"; } "
                        + "String getLoginWxid() { return \"synthetic-self\"; } String getAvatarUrl(String user) { return \"\"; } "
                        + "void sendXmlMsg(String talker, String content) { fixture.send(talker, content); }");
                engine.eval(source);
                engine.set("__yoo_msg_info", new Message(quote));
                engine.eval("onHandleMsg(__yoo_msg_info);");
                engine.unset("__yoo_msg_info");
                if (!current.done.await(10, TimeUnit.SECONDS)) throw new AssertionError("synthetic worker did not complete");
                if (current.failure != null) {
                    System.err.println("AI_WORKER_FAILURE mode=" + (quote ? "quote" : "text") + " stage=" + current.stage
                            + " error=" + current.failure.getClass().getName());
                    for (StackTraceElement frame : current.failure.getStackTrace()) {
                        System.err.println("  at " + frame.getClassName() + "." + frame.getMethodName() + ":" + frame.getLineNumber());
                    }
                    throw new AssertionError("synthetic worker failed before send");
                }
                if (current.sends != 1 || current.httpCalls != 1 || current.xml == null
                        || !current.xml.contains("<recorditem>")) {
                    throw new AssertionError("synthetic worker incomplete: sends=" + current.sends + " http=" + current.httpCalls + " stage=" + current.stage);
                }
                System.out.println("AI_WORKER_PASS mode=" + (quote ? "quote" : "text") + " synthetic_http=1 xml_submissions=1");
            }
        }
        System.out.println("PASS real Rust/JNI + supplied plugin logic + JSON; all HTTP/send boundaries synthetic, no network or WeChat.");
    }
}
'''


def diagnostic_source(path):
    with zipfile.ZipFile(path) as archive:
        entries = [n for n in archive.namelist() if Path(n).name == 'main.java']
        if len(entries) != 1:
            raise SystemExit('Expected one main.java in plugin ZIP')
        text = archive.read(entries[0]).decode('utf-8')
    # Never persist the user's API key. Require the known header declaration.
    text, count = re.subn(r'^.*conn\.setRequestProperty\("Authorization",.*$',
                          '            conn.setRequestProperty("Authorization", "Bearer SYNTHETIC");', text, flags=re.M)
    if count != 1:
        raise SystemExit('Expected one Authorization line; refusing to persist unknown source')
    for label, anchor in (
        ('history', 'String contextStr = getGroupContext(fTalker);'),
        ('json-model', 'jsonBody.put("model", "deepseek-flash");'),
        ('json-temperature', 'jsonBody.put("temperature", 0.7);'),
        ('json-messages', 'var messages = new JSONArray();'),
        ('json-system', 'var sysMsg = new JSONObject();'),
        ('json-system-role', 'sysMsg.put("role", "system");'),
        ('json-user', 'var userMsg = new JSONObject();'),
        ('json-list', 'jsonBody.put("messages", messages);'),
        ('json-stream', 'jsonBody.put("stream", false);'),
        ('connection', 'var conn = (HttpURLConnection) url.openConnection();'),
        ('request-method', 'conn.setRequestMethod("POST");'),
        ('connect-timeout', 'conn.setConnectTimeout(60000);'),
        ('read-timeout', 'conn.setReadTimeout(60000);'),
        ('output', 'var os = conn.getOutputStream();'),
        ('output-write', 'os.write(jsonBody.toString().getBytes("UTF-8"));'),
        ('response-code', 'if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) {'),
        ('xml-build', 'String xmlResult = buildAiReplyXml(fPrompt, aiReply, qName, qAvatar);'),
    ):
        if text.count(anchor) != 1:
            raise SystemExit('Known plugin source anchor drifted: ' + label)
        text = text.replace(anchor, 'fixture.stage("' + label + '"); ' + anchor, 1)
    if text.count('} catch (Exception e) {}') != 1:
        raise SystemExit('Known worker catch anchor drifted')
    text = text.replace('} catch (Exception e) {}',
                        '} catch (Exception e) { fixture.failed(e); } finally { fixture.finished(); }', 1)
    return text


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--native-library', type=Path, required=True)
    parser.add_argument('--plugin-zip', type=Path, required=True)
    parser.add_argument('--json-jar', type=Path, default=ROOT.parent / 'toolchain/json-20240303.jar')
    args = parser.parse_args()
    native = args.native_library.resolve(strict=True)
    jsonjar = args.json_jar.resolve(strict=True)
    source = diagnostic_source(args.plugin_zip.resolve(strict=True))
    with tempfile.TemporaryDirectory(prefix='wxenh-ai-worker-') as tmp:
        temp = Path(tmp)
        fixture = temp / 'aiworker/AiWorkerSuite.java'
        fixture.parent.mkdir()
        fixture.write_text(HOST, encoding='utf-8')
        script = temp / 'synthetic-credential-ai.java'
        script.write_text(source, encoding='utf-8')
        classes = temp / 'classes'
        classes.mkdir()
        sources = ([ROOT / name for name in PRODUCTION]
                   + sorted((ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess').glob('*.java'))
                   + [ANDROID_CLASS_DEFINER, fixture])
        cp = os.pathsep.join(map(str, [classes, jsonjar]))
        subprocess.run(shlex.split(os.environ.get('JAVAC', 'javac'))
                       + ['-encoding', 'UTF-8', '--release', '17', '-cp', cp, '-d', str(classes)]
                       + list(map(str, sources)), check=True)
        subprocess.run(shlex.split(os.environ.get('JAVA', 'java'))
                       + ['-Xcheck:jni', '-Xmx384m', '-cp', cp, 'aiworker.AiWorkerSuite', str(native), str(script)], check=True)


if __name__ == '__main__':
    main()
