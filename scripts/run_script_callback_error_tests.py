#!/usr/bin/env python3
"""Real JNI regression for loaded-callback inventory, refresh, dispatch and reporting.

Extracts the actual production load flag selection/LoadedPlugin constructor,
method-inventory detector, refresh/loadJava/evalSnapshot/alias bodies and five
filters/catches. No callback-presence Boolean is supplied by a test. The Interpreter
boundary forwards every operation/inventory read to the real BshEngine or
RustScriptInterpreter. Only fixed temporary synthetic scripts/snapshots run.
No Gradle, network, installed plugins/config, WeChat or real message data. Uses an
existing host JNI library and local cached Kotlin jars; never builds Rust.
"""
from pathlib import Path
import argparse
import base64
import hashlib
import json
import os
import re
import shlex
import subprocess
import tempfile
from run_notice_fix_tests import cached

ROOT = Path(__file__).resolve().parents[1]
RUNTIME = ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/ScriptPluginRuntime.kt'
PRODUCTION = [
    'app/src/main/java/bshrs/Bridge.java', 'app/src/main/java/bshrs/Native.java',
    'app/src/main/java/bshrs/PluginCompatibility.java', 'app/src/main/java/bshrs/PluginDataPathCompat.java',
    'app/src/main/java/me/yun/bsh/rust/BshEngine.java', 'app/src/main/java/me/yun/bsh/rust/Native.java',
    'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptInterpreter.java',
    'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSnapshot.java',
    'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSyntaxValidator.java',
]
SITES = [
    ('onHandleMsg', 'captureHandleMsgDispatch', 'hasHandleMsgCallback', '消息监听回调失败'),
    ('onImageDownload', 'dispatchOnImageDownload', 'hasImageDownloadCallback', '图片下载回调失败'),
    ('onVideoDownload', 'dispatchOnVideoDownload', 'hasVideoDownloadCallback', '视频下载回调失败'),
    ('onFinderMediaDownload', 'dispatchOnFinderMediaDownload', 'hasFinderMediaDownloadCallback', '视频号媒体下载回调失败'),
    ('onProtobufPacket', 'dispatchOnProtobufPacket', 'hasProtobufPacketCallback', '数据包监听回调失败'),
]
CALLBACK_FIELDS = [
    ('onClickSendBtn', 'hasSendButtonCallback', 'hasSendButton'),
    ('onLongClickSendBtn', 'hasLongSendButtonCallback', 'hasLongSendButton'),
    ('onHandleMsg', 'hasHandleMsgCallback', 'hasHandleMsg'),
    ('openSettings', 'hasOpenSettingsCallback', 'hasOpenSettings'),
    ('onMemberChange', 'hasMemberChangeCallback', 'hasMemberChange'),
    ('onNewFriend', 'hasNewFriendCallback', 'hasNewFriend'),
    ('onProtobufPacket', 'hasProtobufPacketCallback', 'hasProtobufPacket'),
    ('onImageDownload', 'hasImageDownloadCallback', 'hasImageDownload'),
    ('onVideoDownload', 'hasVideoDownloadCallback', 'hasVideoDownload'),
    ('onFinderMediaDownload', 'hasFinderMediaDownloadCallback', 'hasFinderMediaDownload'),
]
INTERPRETER_BOUNDARY = '''package callbackreport;
public interface Interpreter extends AutoCloseable {
 Object eval(String code);
 Object source(String path) throws java.io.IOException;
 Object evalSnapshot(java.io.InputStream input,javax.crypto.SecretKey key) throws java.io.IOException;
 java.util.Set<String> methods();
 void set(String name,Object value);
 void close();
}
'''
LOG_STUB = '''package dev.yoo.utils
object HLog {
    val errors = mutableListOf<Throwable>()
    val messages = mutableListOf<String>()
    @JvmStatic fun e(message: String, error: Throwable) { messages += message; errors += error }
}
'''
HOST_PREFIX = '''package callbackreport
import java.io.File
import java.io.InputStream
import java.io.ByteArrayInputStream
import java.util.Locale
import dev.yoo.utils.HLog
class ScriptPlugin(val id: String, val name: String, val dir: File) {
    val mainFile: File = File(dir, "main.java")
}
class ScriptWaBridge
class FixtureBridge {
    val messages = mutableListOf<String>()
    fun log(name: String, dir: File, message: String) {
        check(name == "synthetic" && dir.isDirectory)
        messages += message
    }
}
class Report(
    @JvmField val attempts: Int,
    @JvmField val moduleReports: Int,
    @JvmField val pluginReports: Int,
    @JvmField val error: Throwable?,
    @JvmField val moduleMessage: String,
    @JvmField val pluginMessage: String
)
object ProductionCallbackReporting {
    private const val TAG = "synthetic"
    private val SCRIPT_FUNCTION_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
    private val loadedPlugins = mutableMapOf<String, LoadedPlugin>()
    private val syntheticKey = javax.crypto.spec.SecretKeySpec(ByteArray(16) { 37 }, "AES")
    private fun snapshotKey(pluginId: String): javax.crypto.SecretKey {
        check(pluginId == "synthetic")
        return syntheticKey
    }
    private fun updateProtobufPacketListener() {}
    private inline fun <T> withInterpreterLock(interpreter: Interpreter, action: () -> T): T =
        synchronized(interpreter) { action() }
'''

JAVA_SUITE = r'''
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import me.yun.bsh.rust.BshEngine;
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import dev.yoo.hooks.items.script.engine.RustScriptSnapshot;
import callbackreport.Interpreter;
import callbackreport.ProductionCallbackReporting;
import callbackreport.Report;

public final class ScriptCallbackErrorSuite {
    static final String ID="synthetic";
    static String globalFunctions;
    static Path syntheticRoot;
    static int scenarioSequence,inventoryCases,dispatchCases;
    public static final class SyntheticWa {
        public List<Object> queryHistoryMsg(String talker,long time,int count) {
            if (!"synthetic".equals(talker)||time!=0L||count!=1) throw new AssertionError("Unexpected synthetic history arguments");
            return Collections.emptyList();
        }
    }
    static Set<String> rawMethods(BshEngine raw) {
        Set<String> names=new LinkedHashSet<>();
        String declarations=raw.scriptMethods();
        if(declarations!=null)for(String declaration:declarations.split("\n")) {
            int separator=declaration.lastIndexOf('|');
            String name=(separator<0?declaration:declaration.substring(0,separator)).trim();
            if(!name.isEmpty()) names.add(name);
        }
        return names;
    }
    static Interpreter session(String engine) {
        if(engine.equals("BshEngine")) {
            BshEngine raw=new BshEngine();raw.enablePluginCompatibility();
            return new Interpreter() {
                public Object eval(String source){return raw.evalValue(source);}
                public Object source(String path)throws IOException {
                    return raw.evalSource(Files.readString(Path.of(path),StandardCharsets.UTF_8),path);
                }
                public Object evalSnapshot(InputStream input,SecretKey key)throws IOException {
                    return raw.evalAst(RustScriptSnapshot.read(input,key),"synthetic snapshot");
                }
                public Set<String> methods(){return rawMethods(raw);}
                public void set(String name,Object value){raw.setVariable(name,value);}
                public void close(){raw.close();}
            };
        }
        RustScriptInterpreter actual=new RustScriptInterpreter();
        return new Interpreter() {
            public Object eval(String source){return actual.eval(source);}
            public Object source(String path)throws IOException{return actual.source(path);}
            public Object evalSnapshot(InputStream input,SecretKey key)throws IOException{return actual.evalSnapshot(input,key);}
            public Set<String> methods(){return actual.methods();}
            public void set(String name,Object value){actual.set(name,value);}
            public void close(){actual.close();}
        };
    }
    static final class Scenario implements AutoCloseable {
        final Interpreter interpreter;
        final Path directory;
        final AtomicInteger calls=new AtomicInteger();
        final String engine;
        Scenario(String engine)throws Exception {
            this.engine=engine;directory=Files.createDirectory(syntheticRoot.resolve("case-"+(++scenarioSequence)));
            ProductionCallbackReporting.clearForFixture();interpreter=session(engine);
            interpreter.set("wa",new SyntheticWa());interpreter.set("__yoo_msg_info",new Object());
            interpreter.set("__yoo_runtime",ProductionCallbackReporting.INSTANCE);
            interpreter.set("__yoo_interpreter",interpreter);interpreter.set("pluginId",ID);
            interpreter.set("pluginDirFile",directory.toFile());interpreter.set("fixtureCounter",calls);
            interpreter.eval("import java.io.*;import java.util.*;");
            interpreter.eval(globalFunctions);
        }
        void write(String name,String code)throws IOException {
            if(!name.matches("[A-Za-z0-9_.]+"))throw new AssertionError("Unsafe synthetic filename");
            Files.writeString(directory.resolve(name),code,StandardCharsets.UTF_8);
        }
        void snapshot(String code)throws IOException {
            byte[] ast=BshEngine.compileAst(code);
            byte[] data=RustScriptSnapshot.encode(ast,new SecretKeySpec(new byte[]{37,37,37,37,37,37,37,37,37,37,37,37,37,37,37,37},"AES"));
            interpreter.set("fixtureSnapshot",data);
        }
        void load(String code)throws Exception {
            write("main.java",code);
            ProductionCallbackReporting.loadForFixture(interpreter,directory.toFile(),code);
            inventoryCases++;
        }
        boolean declared(String callback){return ProductionCallbackReporting.declaredForFixture(callback);}
        Report dispatch(String callback,Runnable action){return ProductionCallbackReporting.dispatch(callback,action);}
        public void close(){ProductionCallbackReporting.clearForFixture();interpreter.close();}
    }
    static String encode(String value){return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));}
    static void reported(Report report,Throwable error,String label) {
        if(report.attempts!=1||report.moduleReports!=1||report.pluginReports!=1||report.error!=error)
            throw new AssertionError(label+": callback error not reported exactly once to both logs");
        if(!report.moduleMessage.contains(error.getMessage())||!report.pluginMessage.contains(error.getMessage()))
            throw new AssertionError(label+": original error message lost");
    }
    static void skipped(Report report,String label) {
        if(report.attempts!=0||report.moduleReports!=0||report.pluginReports!=0)throw new AssertionError(label+": absent callback dispatched/logged");
    }
    static void success(Report report,String label) {
        if(report.attempts!=1||report.moduleReports!=0||report.pluginReports!=0)throw new AssertionError(label+": declared callback did not run cleanly");
    }
    static void observe(String engine,String name,String declarations,boolean expectedDeclared,boolean expectError)throws Exception {
        try(Scenario s=new Scenario(engine)) {
            s.load(declarations);
            boolean declared=s.declared("onHandleMsg");
            if(declared!=expectedDeclared||declared!=s.interpreter.methods().contains("onHandleMsg"))
                throw new AssertionError(engine+"/"+name+": production initial flags must reflect actual inventory");
            RuntimeException[] error={null};int[] calls={0};
            Report report=s.dispatch("onHandleMsg",()->{
                calls[0]++;
                try{s.interpreter.eval("onHandleMsg(__yoo_msg_info);");}
                catch(RuntimeException thrown){error[0]=thrown;throw thrown;}
            });
            if((error[0]!=null)!=expectError)throw new AssertionError(name+": unexpected error state",error[0]);
            if(calls[0]!=(declared?1:0))throw new AssertionError(name+": callback gate disagrees with inventory");
            if(expectError)reported(report,error[0],engine+"/"+name);
            else if(declared)success(report,name);else skipped(report,name);
            String[] fields={engine,name,Boolean.toString(declared),Integer.toString(calls[0]),
                error[0]==null?"":error[0].getClass().getName(),error[0]==null?"":Objects.toString(error[0].getMessage(),""),
                Integer.toString(report.moduleReports),Integer.toString(report.pluginReports)};
            System.out.print("CALLBACK_ERROR_ROW");for(String field:fields)System.out.print("\t"+encode(field));System.out.println();
        }
    }
    static final String[] FIVE={"onHandleMsg","onImageDownload","onVideoDownload","onFinderMediaDownload","onProtobufPacket"};
    static String allFive() {
        return "void onHandleMsg(Object m) { fixtureCounter.incrementAndGet(); }"
            +"void onImageDownload(Object m,String p,String t,String s) {}"
            +"void onVideoDownload(Object m,String p,String t,String s) {}"
            +"void onFinderMediaDownload(Object m,String p,String t,String s) {}"
            +"void onProtobufPacket(Object p) {}";
    }
    static void extractedCatchCases(String engine)throws Exception {
        try(Scenario s=new Scenario(engine)) {
            s.load("// onHandleMsg( onImageDownload( onProtobufPacket(\nint fixtureValue=1;");
            for(String name:FIVE) {skipped(s.dispatch(name,()->{throw new AssertionError("Absent callback was dispatched");}),name);dispatchCases++;}
        }
        try(Scenario s=new Scenario(engine)) {
            s.load(allFive());
            for(String name:FIVE) {
                if(!s.declared(name)||!s.interpreter.methods().contains(name))throw new AssertionError("Missing inventory: "+name);
                success(s.dispatch(name,()->{}),name);dispatchCases++;
                for(RuntimeException error:new RuntimeException[]{
                    new RuntimeException("EvalError: Attempt to resolve method: missingApi() on undefined variable or class name: missingApi\n in method "+name),
                    new RuntimeException("Command not found: queryHistoryMsg( String, long, boolean, int )\n in method "+name),
                    new IllegalStateException("undefined "+name+" resource not found"),
                    new RuntimeException("EvalError: No matching overload for "+name+"()")}) {
                    reported(s.dispatch(name,()->{throw error;}),error,name);dispatchCases++;
                }
            }
        }
    }
    static void assertHandleRuns(Scenario s,String label) {
        if(!s.declared("onHandleMsg")||!s.interpreter.methods().contains("onHandleMsg"))throw new AssertionError(label+": real callback missing");
        int before=s.calls.get();success(s.dispatch("onHandleMsg",()->s.interpreter.eval("onHandleMsg(__yoo_msg_info);")),label);
        if(s.calls.get()!=before+1)throw new AssertionError(label+": actual handler did not execute");
    }
    static void inventoryCases(String engine)throws Exception {
        String[] falseCandidates={
            "// void onHandleMsg(Object m) {}\nint value=1;",
            "/* void onHandleMsg(Object m) {} */ int value=1;",
            "String example=\"onHandleMsg(\";",
            "String example=\"useOnHandleMsg(\";",
            "void neverCalled() { onHandleMsg(null); }"
        };
        for(String code:falseCandidates)try(Scenario s=new Scenario(engine)) {
            if(!ProductionCallbackReporting.sourceWouldMatchForFixture("onHandleMsg",code))throw new AssertionError("Synthetic fixture must reproduce old source false positive");
            s.load(code);
            if(s.declared("onHandleMsg")||s.interpreter.methods().contains("onHandleMsg"))throw new AssertionError("Source-only callback must not subscribe");
            skipped(s.dispatch("onHandleMsg",()->{throw new AssertionError("Comment/string/call reference dispatched");}),"false source candidate");
        }
        // Source inclusion happens before initial flag selection, even when root text has no callback names.
        try(Scenario s=new Scenario(engine)) {
            s.write("callbacks.java",allFive());String root="loadJava(\"callbacks.java\");";s.load(root);
            if(ProductionCallbackReporting.sourceWouldMatchForFixture("onHandleMsg",root))throw new AssertionError("Root must not declare external callback");
            for(String name:FIVE)if(!s.declared(name))throw new AssertionError("loadJava inventory lost: "+name);
            assertHandleRuns(s,"loadJava initial");
        }
        try(Scenario s=new Scenario(engine)) {
            s.snapshot(allFive());String root="evalSnapshot(fixtureSnapshot);";s.load(root);
            if(ProductionCallbackReporting.sourceWouldMatchForFixture("onHandleMsg",root))throw new AssertionError("Root must not contain AST callback");
            for(String name:FIVE)if(!s.declared(name))throw new AssertionError("AST inventory lost: "+name);
            assertHandleRuns(s,"AST initial");
        }
        for(String alias:new String[]{"useOnHandleMsg(\"actualHandler\");","useCallback(\"onHandleMsg\",\"actualHandler\");"})try(Scenario s=new Scenario(engine)) {
            s.load("void actualHandler(Object m) { fixtureCounter.incrementAndGet(); }"+alias);
            assertHandleRuns(s,"alias initial");
        }
        try(Scenario s=new Scenario(engine)) {
            s.load("void actualHandler(Object m) { fixtureCounter.incrementAndGet(); } void onLoad() { useOnHandleMsg(\"actualHandler\"); }");
            assertHandleRuns(s,"onLoad alias initial");
        }
        // The actual refreshCallbacks bodies remain responsible for methods registered after installation.
        for(String mode:new String[]{"loadJava","AST","alias","asyncEval"})try(Scenario s=new Scenario(engine)) {
            s.write("late.java",allFive());s.snapshot(allFive());
            s.load("void actualHandler(Object m) { fixtureCounter.incrementAndGet(); }");
            if(s.declared("onHandleMsg"))throw new AssertionError("Late callback must initially be absent");
            skipped(s.dispatch("onHandleMsg",()->{throw new AssertionError("Late callback dispatched prematurely");}),mode+" before registration");
            if(mode.equals("loadJava"))s.interpreter.eval("loadJava(\"late.java\");");
            else if(mode.equals("AST"))s.interpreter.eval("evalSnapshot(fixtureSnapshot);");
            else if(mode.equals("alias"))s.interpreter.eval("useOnHandleMsg(\"actualHandler\");");
            else {
                ExecutorService worker=Executors.newSingleThreadExecutor();
                try {worker.submit(()->s.interpreter.eval("eval(\"void onHandleMsg(Object m) { fixtureCounter.incrementAndGet(); }\");")).get(10,TimeUnit.SECONDS);}
                finally {worker.shutdownNow();}
            }
            assertHandleRuns(s,mode+" refresh");inventoryCases++;
        }
    }
    public static void main(String[] args)throws Exception {
        BshEngine.setLibraryLoader(()->System.load(args[0]));globalFunctions=Files.readString(Path.of(args[1]),StandardCharsets.UTF_8);syntheticRoot=Path.of(args[2]);
        for(String engine:new String[]{"BshEngine","RustScriptInterpreter"}) {
            observe(engine,"callback_success","void onHandleMsg(Object m) {}",true,false);
            observe(engine,"callback_absent_skipped","",false,false);
            observe(engine,"missing_global_api","void onHandleMsg(Object m) { missingApi(); }",true,true);
            observe(engine,"missing_java_history_overload","void onHandleMsg(Object m) { wa.queryHistoryMsg(\"synthetic\",0L,true,1); }",true,true);
            observe(engine,"missing_global_history_overload","java.util.List queryHistoryMsg(String t,long s,int c) { return wa.queryHistoryMsg(t,s,c); } void onHandleMsg(Object m) { queryHistoryMsg(\"synthetic\",0L,true,1); }",true,true);
            observe(engine,"valid_java_history_overload","void onHandleMsg(Object m) { wa.queryHistoryMsg(\"synthetic\",0L,1); }",true,false);
            observe(engine,"user_error_contains_undefined","void onHandleMsg(Object m) { throw new IllegalStateException(\"undefined onHandleMsg resource not found\"); }",true,true);
            observe(engine,"typed_callback_mismatch","void onHandleMsg(String m) {}",true,true);
            extractedCatchCases(engine);inventoryCases(engine);
        }
        if(inventoryCases!=56||dispatchCases!=60)throw new AssertionError("Missing inventory/dispatch cases: "+inventoryCases+"/"+dispatchCases);
        System.out.println("SYNTHETIC_CALLBACK_CASES=16");System.out.println("INVENTORY_CALLBACK_CASES="+inventoryCases);System.out.println("EXTRACTED_DISPATCH_CHECKS="+dispatchCases);
    }
}
'''


def balanced_block(text, start):
    """Return a Kotlin brace block, skipping comment/string literal braces."""
    index, depth, state = start, 0, 'code'
    while index < len(text):
        token, char = text[index:], text[index]
        if state == 'line':
            if char == '\n': state = 'code'
        elif state == 'comment':
            if token.startswith('*/'): state = 'code'; index += 1
        elif state == 'raw':
            if token.startswith('"""'): state = 'code'; index += 2
        elif state in ('string', 'char'):
            if char == '\\': index += 1
            elif char == ('"' if state == 'string' else "'"): state = 'code'
        elif token.startswith('//'): state = 'line'; index += 1
        elif token.startswith('/*'): state = 'comment'; index += 1
        elif token.startswith('"""'): state = 'raw'; index += 2
        elif char in ('"', "'"): state = 'string' if char == '"' else 'char'
        elif char == '{': depth += 1
        elif char == '}':
            depth -= 1
            if depth == 0: return text[start:index + 1]
        index += 1
    raise RuntimeError('Cannot extract production Kotlin block')


def member(text, declaration):
    begin = text.index(declaration)
    brace = text.index('{', begin)
    return text[begin:brace] + balanced_block(text, brace)


def source_dispatch():
    text = RUNTIME.read_text(encoding='utf-8')
    assert 'isMissingCallbackError' not in text, 'Callback errors must not be filtered by text'
    load = member(text, 'private fun loadPlugin(')
    # Compile the exact current initial selection AND LoadedPlugin field mapping, not test-owned flags.
    selection_start = load.index('val callbackFlags =')
    selection_end = load.index('            updateProtobufPacketListener()', selection_start)
    selection = load[selection_start:selection_end]
    assert re.search(r'val callbackFlags = detectCallbacks\(interpreter\)', selection)
    assert 'sourceFlags' not in load and 'detectCallbacks(scriptText)' not in load and '.merge(' not in selection
    assert load.index('interpreter.source(plugin.mainFile.absolutePath)') < load.index('callLifecycle(interpreter, "onLoad")') < selection_start
    assert 'refreshCallbacks(plugin.id, interpreter)' in load[selection_end:], 'Keep post-registration refresh'
    source_prefix = load[load.index('            withInterpreterLock(interpreter) {'):selection_start]
    # LoadedPlugin is a constructor-only data class; extract through the following declaration boundary.
    loaded = text[text.index('    private data class LoadedPlugin('):text.index('    data class SendButtonEventResult(')].strip()
    callbacks = member(text, 'private data class CallbackFlags(')
    declarations = [
        'private fun detectCallbacks(scriptText: String): CallbackFlags',
        'private fun scriptHasCallback(scriptText: String, callbackName: String, aliasName: String): Boolean',
        'private fun scriptDeclaresCallback(scriptText: String, callbackName: String): Boolean',
        'private fun scriptUsesCallback(scriptText: String, callbackName: String, aliasName: String): Boolean',
        'private fun detectCallbacks(interpreter: Interpreter): CallbackFlags',
        'private fun callbackWrapper(callbackName: String, methodName: String): String',
        'private fun resolvePluginFile(pluginDir: File, path: String): File',
        'private fun callLifecycle(interpreter: Interpreter, name: String)',
        'fun refreshCallbacks(pluginId: String, interpreter: Interpreter)',
        'fun useCallback(pluginId: String, interpreter: Interpreter, callbackName: String?, methodName: String?)',
        'fun evalCode(pluginId: String, interpreter: Interpreter, code: String): Any?',
        'fun loadJava(pluginId: String, pluginDir: File, interpreter: Interpreter, path: String)',
        'fun evalSnapshot(pluginId: String, interpreter: Interpreter, inputStream: InputStream): Any?',
        'fun evalSnapshot(pluginId: String, interpreter: Interpreter, data: ByteArray): Any?',
    ]
    extracted = [member(text, declaration) for declaration in declarations]
    host = HOST_PREFIX + loaded + '\n' + callbacks + '\n' + '\n'.join(extracted) + '''
    @JvmStatic fun loadForFixture(interpreter: Interpreter, directory: File, scriptText: String) {
        check(loadedPlugins.isEmpty())
        val plugin = ScriptPlugin("synthetic", "synthetic", directory)
        val waBridge = ScriptWaBridge()
''' + source_prefix + selection + '''
        refreshCallbacks(plugin.id, interpreter)
    }
    @JvmStatic fun clearForFixture() { loadedPlugins.clear() }
'''
    host += '    @JvmStatic fun declaredForFixture(callback: String): Boolean {\n        val loaded = loadedPlugins["synthetic"] ?: return false\n        return when (callback) {\n'
    host += '\n'.join('            "%s" -> loaded.%s' % (name, field) for name, field, _ in CALLBACK_FIELDS)
    host += '\n            else -> error("Unexpected synthetic callback")\n        }\n    }\n'
    host += '    @JvmStatic fun sourceWouldMatchForFixture(callback: String, scriptText: String): Boolean {\n        val flags = detectCallbacks(scriptText)\n        return when (callback) {\n'
    host += '\n'.join('            "%s" -> flags.%s' % (name, flag) for name, _, flag in CALLBACK_FIELDS)
    host += '\n            else -> error("Unexpected synthetic callback")\n        }\n    }\n'
    methods, branches, evidence = [], [], []
    for callback, function, flag, label in SITES:
        match = re.search(r'\bfun\s+' + re.escape(function) + r'\s*\(', text)
        if not match: raise RuntimeError('Missing production dispatcher: ' + function)
        section = balanced_block(text, text.index('{', match.end()))
        filters = list(re.finditer(r'\.filter\s*\{\s*it\.' + re.escape(flag) + r'\s*\}', section))
        assert len(filters) == 1 and filters[0].start() < section.index('loaded.interpreter.eval(')
        catches = []
        for catch_match in re.finditer(r'catch\s*\(t:\s*Throwable\)\s*\{', section):
            block = balanced_block(section, section.index('{', catch_match.start()))
            if label in block and 'loaded.plugin.name' in block: catches.append(block)
        assert len(catches) == 1
        catch = catches[0]
        assert catch.count('dev.yoo.utils.HLog.e(') == 1 and catch.count('bridge?.log(') == 1
        assert not re.search(r'\b(?:if|return)\b', catch)
        methods.append('''
    private fun report_%s(action: Runnable): Report {
        HLog.errors.clear(); HLog.messages.clear()
        val bridge: FixtureBridge? = FixtureBridge()
        val targets = loadedPlugins.values.asSequence()%s.toList()
        var attempts = 0
        for (loaded in targets) { try { attempts++; action.run() } catch (t: Throwable) %s }
        val pluginMessages = bridge?.messages.orEmpty()
        return Report(attempts, HLog.errors.size, pluginMessages.size, HLog.errors.singleOrNull(),
            HLog.messages.singleOrNull().orEmpty(), pluginMessages.singleOrNull().orEmpty())
    }
''' % (callback, filters[0].group(), catch))
        branches.append('        "%s" -> report_%s(action)' % (callback, callback))
        evidence.append({'callback': callback, 'dispatcher': function, 'line': text[:match.start()].count('\n') + 1,
                         'targetFilter': filters[0].group(), 'catchSha256': hashlib.sha256(catch.encode()).hexdigest()})
    host += ''.join(methods) + '    @JvmStatic fun dispatch(callback: String, action: Runnable): Report = when (callback) {\n'
    host += '\n'.join(branches) + '\n        else -> error("Unexpected synthetic callback")\n    }\n}\n'
    # These real global source definitions reach the extracted host source/eval/alias/AST operations.
    wrapper_names = {'eval', 'loadJava', 'useCallback', 'useOnLoad', 'useOnUnload', 'useOpenSettings',
                     'useOnClickSendBtn', 'useOnLongClickSendBtn', 'useOnHandleMsg', 'useOnImageDownload',
                     'useOnVideoDownload', 'useOnFinderMediaDownload', 'useOnMemberChange', 'useOnNewFriend',
                     'useOnProtobufPacket', 'evalSnapshot'}
    wrappers = []
    for line in text.splitlines():
        wrapper = line.strip()
        match = re.match(r'(?:void|Object)\s+(\w+)\([^{}]*\)\s*\{.*__yoo_runtime\..*\}', wrapper)
        if match and match.group(1) in wrapper_names and not (match.group(1) == 'evalSnapshot' and 'String path' in wrapper):
            wrappers.append(wrapper)
    assert len(wrappers) == 17, 'Expected real eval/loadJava/12 aliases/useCallback/2 snapshot wrappers'
    lifecycle_evidence = {'initialSelectionSha256': hashlib.sha256(selection.encode()).hexdigest(),
                          'methodInventoryDetectorSha256': hashlib.sha256(extracted[4].encode()).hexdigest(),
                          'callbackRefreshSha256': hashlib.sha256(extracted[8].encode()).hexdigest(),
                          'extractedMembers': declarations, 'globalWrapperCount': len(wrappers)}
    return host, '\n'.join(wrappers), evidence, lifecycle_evidence


def kotlin_dependencies():
    compiler_jar = (cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '2.4.20', False)
                    or cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable'))
    version = compiler_jar.parents[1].name
    compiler = [compiler_jar]
    for artifact in ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable'):
        jar = cached('org.jetbrains.kotlin', artifact, version, False) or cached('org.jetbrains.kotlin', artifact, required=False)
        if jar: compiler.append(jar)
    for group, artifact in (('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
                            ('org.jetbrains.intellij.deps', 'trove4j'), ('org.jetbrains', 'annotations')):
        jar = cached(group, artifact, required=False)
        if jar: compiler.append(jar)
    runtime = [cached('org.jetbrains.kotlin', 'kotlin-stdlib', version)]
    annotations = cached('org.jetbrains', 'annotations', required=False)
    if annotations: runtime.append(annotations)
    return compiler, runtime


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--native-library', required=True, help='Existing host-compatible JNI library; not rebuilt')
    parser.add_argument('--fail-on-false-suppression', action='store_true', help='Retained CLI compatibility; all missing reporting is a hard failure')
    args = parser.parse_args()
    library = Path(args.native_library).resolve(strict=True)
    if not library.is_file(): raise RuntimeError('Native library must be an existing regular file')
    host, wrappers, evidence, lifecycle_evidence = source_dispatch()
    compiler, runtime = kotlin_dependencies()
    sources = [ROOT / name for name in PRODUCTION]
    sources += sorted((ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess').glob('*.java'))
    sources.append(ROOT / 'scripts/tests/plugin_compat_runtime/bshrs/AndroidClassDefiner.java')
    hashes = {str(path.relative_to(ROOT)): hashlib.sha256(path.read_bytes()).hexdigest() for path in sources + [RUNTIME]}
    native_hash = hashlib.sha256(library.read_bytes()).hexdigest()
    print('Real JNI inventory -> extracted initial flags/LoadedPlugin/refresh -> extracted filters/catches. '
          'Only synthetic source/AST/alias/loadJava scripts; no config, user plugins, WeChat, network, Gradle or Rust build.', flush=True)
    with tempfile.TemporaryDirectory(prefix='script-callback-errors-') as temporary:
        temporary = Path(temporary); classes = temporary / 'classes'; classes.mkdir()
        boundary = temporary / 'Interpreter.java'; boundary.write_text(INTERPRETER_BOUNDARY, encoding='utf-8')
        host_source = temporary / 'ProductionCallbackReporting.kt'; host_source.write_text(host, encoding='utf-8')
        log_source = temporary / 'HLog.kt'; log_source.write_text(LOG_STUB, encoding='utf-8')
        wrapper_source = temporary / 'global-functions.txt'; wrapper_source.write_text(wrappers, encoding='utf-8')
        synthetic_root = temporary / 'synthetic-plugins'; synthetic_root.mkdir()
        suite = temporary / 'ScriptCallbackErrorSuite.java'; suite.write_text(JAVA_SUITE, encoding='utf-8')
        java = shlex.split(os.environ.get('JAVA', 'java')); javac = shlex.split(os.environ.get('JAVAC', 'javac'))
        cp = os.pathsep.join(map(str, [classes] + runtime)); options = ['--release', '17', '-encoding', 'UTF-8', '-cp', cp, '-d', str(classes)]
        subprocess.run(javac + options + list(map(str, sources + [boundary])), cwd=ROOT, check=True, timeout=90)
        subprocess.run(java + ['-Xmx384m', '-cp', os.pathsep.join(map(str, compiler)), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                               '-no-stdlib', '-no-reflect', '-jvm-target', '17', '-classpath', cp, '-d', str(classes), str(log_source), str(host_source)],
                       cwd=ROOT, check=True, timeout=90)
        subprocess.run(javac + options + [str(suite)], cwd=ROOT, check=True, timeout=90)
        result = subprocess.run(java + ['-Xcheck:jni', '-Xmx384m', '-cp', cp, 'ScriptCallbackErrorSuite', str(library), str(wrapper_source), str(synthetic_root)],
                                cwd=ROOT, check=True, capture_output=True, encoding='utf-8', timeout=120)
        if result.stderr: print(result.stderr, end='', flush=True)
        rows = []
        for output in result.stdout.splitlines():
            if not output.startswith('CALLBACK_ERROR_ROW\t'): print(output, flush=True); continue
            fields = [base64.b64decode(value, validate=True).decode('utf-8') for value in output.split('\t')[1:]]
            if len(fields) != 8: raise AssertionError('Invalid synthetic error row')
            engine, case, declared, attempts, error_class, message, module_reports, plugin_reports = fields
            rows.append({'engine': engine, 'case': case, 'callbackDeclared': declared == 'true', 'dispatchAttempts': int(attempts),
                         'errorClass': error_class, 'message': message, 'moduleReports': int(module_reports), 'pluginReports': int(plugin_reports),
                         'falseSuppression': bool(error_class) and (module_reports != '1' or plugin_reports != '1')})
        for marker in ('SYNTHETIC_CALLBACK_CASES=16', 'INVENTORY_CALLBACK_CASES=56', 'EXTRACTED_DISPATCH_CHECKS=60'):
            if marker not in result.stdout: raise AssertionError('Missing real-run marker: ' + marker)
        if len(rows) != 16: raise AssertionError('Not all real JNI error cases ran')
    for relative, expected in hashes.items():
        if hashlib.sha256((ROOT / relative).read_bytes()).hexdigest() != expected: raise AssertionError('Source changed during tests: ' + relative)
    if hashlib.sha256(library.read_bytes()).hexdigest() != native_hash: raise AssertionError('Native library changed during tests')
    false_count = sum(row['falseSuppression'] for row in rows)
    assert false_count == 0, 'Declared callback errors were hidden'
    print(json.dumps({'status': 'passed', 'cases': rows, 'falseSuppressionCount': false_count,
                      'sourceBoundDispatchSites': evidence, 'sourceBoundCallbackSelection': lifecycle_evidence,
                      'sourceSha256': hashes, 'nativeSha256': native_hash,
                      'execution': 'Real JNI method inventories and exact production initial flag/refresh/alias/loadJava/AST/filter/catch snippets',
                      'scope': 'Synthetic Interpreter forwarding and log/key boundaries, not complete Android Runtime/device acceptance'}, ensure_ascii=False, indent=2), flush=True)


if __name__ == '__main__': main()
