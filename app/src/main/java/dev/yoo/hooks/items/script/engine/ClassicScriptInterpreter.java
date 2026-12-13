package dev.yoo.hooks.items.script.engine;

import bsh.EvalError;
import bsh.Interpreter;
import bsh.PluginContext;
import dev.yoo.hooks.items.script.engine.preprocess.YooNamespacePreprocess;
import dev.yoo.utils.HLog;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import javax.crypto.SecretKey;

/** Unified classic engine; Java callbacks run on their actual calling threads. */
public final class ClassicScriptInterpreter implements ScriptInterpreter {
    public static final String VERSION = "3.0.0.beta12+0913cb7-yoo2";
    private final Interpreter interpreter;
    private final PluginContext context = new PluginContext();
    private volatile BiConsumer<String, Throwable> callbackErrorHandler;

    public ClassicScriptInterpreter() {
        interpreter = new Interpreter();
        interpreter.setPluginContext(context);
        context.setCallbackErrorHandler((method, error) -> {
            HLog.e("Classic 脚本回调失败：" + method, error);
            BiConsumer<String, Throwable> handler = callbackErrorHandler;
            if (handler != null) try {
                handler.accept(method, error);
            } catch (Throwable reportError) {
                HLog.e("Classic 脚本回调错误处理失败：" + method, reportError);
            }
        });
        context.setSnapshots(new PluginContext.Snapshots() {
            @Override public void compile(String input, String output, SecretKey key) throws EvalError, IOException {
                compileSnapshot(input, output, key);
            }
            @Override public Object evaluate(InputStream input, SecretKey key) throws EvalError, IOException {
                return evalSnapshot(input, key);
            }
        });
        try {
            set("__yoo_interpreter", interpreter);
            set("__yoo_engine", this);
            String bridge = "__yoo_source_" + java.util.UUID.randomUUID().toString().replace('-', '_');
            set(bridge, this);
            interpreter.eval("Object source(String path) { return " + bridge + ".source(path); }");
        } catch (EvalError error) {
            context.close();
            throw new IllegalStateException("Classic 脚本解释器初始化失败", error);
        }
    }

    @Override public String engineId() { return "classic"; }
    @Override public String engineVersion() { return VERSION; }
    @Override public Interpreter scriptObject() { return interpreter; }

    @Override public Object eval(String source) throws EvalError {
        context.checkOpen();
        return interpreter.eval(YooNamespacePreprocess.rewrite(Objects.requireNonNull(source, "source")));
    }

    @Override public Object source(String filename) throws EvalError, IOException {
        context.checkOpen();
        Path file = resolve(filename);
        return interpreter.eval(YooNamespacePreprocess.rewrite(readSource(file)), file.toString());
    }

    @Override public void set(String name, Object value) throws EvalError {
        context.checkOpen();
        interpreter.set(name, value);
        String alias = legacyBinding(name);
        if (alias != null) interpreter.set(alias, value);
    }

    @Override public Object get(String name) throws EvalError {
        context.checkOpen();
        return interpreter.get(name);
    }

    @Override public void unset(String name) throws EvalError {
        context.checkOpen();
        interpreter.unset(name);
        String alias = legacyBinding(name);
        if (alias != null) interpreter.unset(alias);
    }

    @Override public void addClassLoader(ClassLoader loader) {
        context.checkOpen();
        interpreter.addClassLoader(Objects.requireNonNull(loader, "loader"));
    }

    @Override public void configurePluginDataDirectory(File pluginDir) {
        context.configurePluginDataDirectory(pluginDir);
    }

    @Override public String pluginDataPathStatus() { return context.pluginDataPathStatus(); }

    @Override public void setCallbackErrorHandler(BiConsumer<String, Throwable> handler) {
        context.checkOpen();
        callbackErrorHandler = handler;
    }

    @Override public Set<String> methods() {
        context.checkOpen();
        return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(interpreter.getNameSpace().getMethodNames())));
    }

    @Override public void compileSnapshot(String inputPath, String outputPath, SecretKey key) throws EvalError, IOException {
        context.checkOpen();
        Path input = resolve(inputPath);
        String source = YooNamespacePreprocess.rewrite(readSource(input));
        // Validate syntax with the pinned parser without evaluating any node.
        interpreter.compileSnapshot(source, input.toString());
        ClassicScriptSnapshot.writeAtomic(resolve(outputPath), source, key);
    }

    @Override public Object evalSnapshot(String filename, SecretKey key) throws EvalError, IOException {
        context.checkOpen();
        Path file = resolve(filename);
        try (InputStream input = Files.newInputStream(file)) {
            return interpreter.eval(ClassicScriptSnapshot.read(input, key), file.toString());
        }
    }

    @Override public Object evalSnapshot(InputStream input, SecretKey key) throws EvalError, IOException {
        context.checkOpen();
        return interpreter.eval(ClassicScriptSnapshot.read(input, key), "classic snapshot stream");
    }

    @Override public Object evalSnapshot(byte[] data, SecretKey key) throws EvalError, IOException {
        context.checkOpen();
        return interpreter.eval(ClassicScriptSnapshot.decode(data, key), "classic snapshot bytes");
    }

    @Override public void close() {
        // In-flight Java calls keep their normal lifetime. No global callback lock or Thread.stop.
        context.close();
        callbackErrorHandler = null;
    }

    private Path resolve(String filename) throws EvalError {
        Path file = Paths.get(Objects.requireNonNull(filename, "filename"));
        if (!file.isAbsolute()) file = Paths.get(Objects.toString(interpreter.get("bsh.cwd"), ".")).resolve(file);
        return file.toAbsolutePath().normalize();
    }

    private static String readSource(Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            return ClassicScriptSnapshot.decodeUtf8(ClassicScriptSnapshot.readBounded(input, ClassicScriptSnapshot.MAX_SOURCE_BYTES));
        }
    }

    private static String legacyBinding(String name) {
        if (name.startsWith("__yoo_")) return "__hchat_" + name.substring(6);
        if (name.startsWith("__hchat_")) return "__yoo_" + name.substring(8);
        return null;
    }
}
