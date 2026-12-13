package bsh;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.BiConsumer;
import javax.crypto.SecretKey;
import bshrs.PluginCompatibility;
import bshrs.PluginDataPathCompat;

/** Per-plugin host boundary. A scope is thread local; it never serializes script execution. */
public final class PluginContext {
    public interface Snapshots {
        void compile(String input, String output, SecretKey key) throws EvalError, IOException;
        Object evaluate(InputStream input, SecretKey key) throws EvalError, IOException;
    }

    private static final ThreadLocal<PluginContext> CURRENT = new ThreadLocal<>();
    private volatile boolean closed;
    private volatile PluginDataPathCompat dataPaths;
    private volatile BiConsumer<String, Throwable> callbackErrors;
    private volatile Snapshots snapshots;

    public void checkOpen() {
        if (closed) throw new IllegalStateException("Classic 脚本解释器已关闭");
    }

    boolean isOpen() { return !closed; }

    public void close() {
        closed = true;
        dataPaths = null;
        snapshots = null;
    }

    public void setCallbackErrorHandler(BiConsumer<String, Throwable> handler) {
        checkOpen();
        callbackErrors = handler;
    }

    public void setSnapshots(Snapshots access) {
        checkOpen();
        snapshots = access;
    }

    Snapshots snapshots() {
        checkOpen();
        if (snapshots == null) throw new IllegalStateException("Classic 快照入口未绑定");
        return snapshots;
    }

    public void configurePluginDataDirectory(File directory) {
        checkOpen();
        dataPaths = PluginDataPathCompat.inspect(directory);
    }

    public String pluginDataPathStatus() {
        checkOpen();
        PluginDataPathCompat paths = dataPaths;
        return paths == null ? "UNBOUND" : paths.status();
    }

    public void reportCallbackError(String method, Throwable error) {
        if (closed) return;
        Throwable cause = callbackCause(error);
        BiConsumer<String, Throwable> handler = callbackErrors;
        if (handler != null) handler.accept(method, cause);
    }

    static Throwable callbackCause(Throwable error) {
        Throwable cause = error;
        for (int depth = 0; depth < 16; depth++) {
            Throwable next = cause instanceof TargetError ? ((TargetError) cause).getTarget()
                    : cause instanceof EvalError || cause instanceof java.lang.reflect.InvocationTargetException
                    ? cause.getCause() : null;
            if (next == null || next == cause) break;
            cause = next;
        }
        return cause;
    }

    static boolean isolatedVoidFailure(Throwable error) {
        Throwable cause = callbackCause(error);
        // VM Errors and checked Java exceptions keep their original propagation semantics.
        return cause instanceof RuntimeException || cause instanceof EvalError || cause instanceof UtilEvalError;
    }

    static PluginContext current() { return CURRENT.get(); }

    static Scope enter(PluginContext context) {
        if (context != null) context.checkOpen();
        PluginContext previous = CURRENT.get();
        if (context == null) CURRENT.remove();
        else CURRENT.set(context);
        return new Scope(previous);
    }

    static final class Scope implements AutoCloseable {
        private final PluginContext previous;
        Scope(PluginContext previous) { this.previous = previous; }
        @Override public void close() {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    static File fileReceiver(Object target) {
        if (current() == null || !(target instanceof String)) return null;
        String path = (String) target;
        if (path.isEmpty() || path.indexOf('\0') >= 0) return null;
        File file = new File(path);
        return file.isAbsolute() ? file : null;
    }

    static Object[] fileConstructorArguments(Class<?> type, Object[] args, Interpreter interpreter) {
        PluginContext context = interpreter.getPluginContext();
        if (type != File.class || context == null) return args;
        context.checkOpen();
        PluginDataPathCompat paths = context.dataPaths;
        return paths == null ? args : paths.fileConstructorArguments(args);
    }

    static Object[] reflectionArguments(Class<?> type, Object target, String name, Object[] args) {
        if (current() == null || args.length == 0 || !(args[0] instanceof String)) return args;
        boolean lookup = (type == Class.class && "forName".equals(name))
                || (target instanceof ClassLoader && "loadClass".equals(name))
                || ("dev.yoo.utils.KavaReflector".equals(type.getName()) && "loadClass".equals(name))
                || ("dev.yoo.compat.xposed.XposedHelpers".equals(type.getName())
                    && ("findClass".equals(name) || "findClassIfExists".equals(name)
                        || "findAndHookMethod".equals(name) || "findAndHookConstructor".equals(name)));
        if (!lookup) return args;
        String original = (String) args[0];
        String mapped = PluginCompatibility.className(original);
        if (original.equals(mapped)) return args;
        Object[] copy = args.clone();
        copy[0] = mapped;
        return copy;
    }
}
