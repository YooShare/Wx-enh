package dev.yoo.hooks.items.script.engine;

import java.io.Closeable;
import java.io.File;
import java.io.InputStream;
import java.util.Set;
import java.util.function.BiConsumer;
import javax.crypto.SecretKey;

/** Host boundary for the unified classic plugin interpreter. */
public interface ScriptInterpreter extends Closeable {
    String engineId();
    String engineVersion();
    /** Internal host calls use this adapter; legacy scripts may inspect their real interpreter. */
    default Object scriptObject() { return this; }
    Object eval(String source) throws Exception;
    Object source(String filename) throws Exception;
    void set(String name, Object value) throws Exception;
    Object get(String name) throws Exception;
    void unset(String name) throws Exception;
    void addClassLoader(ClassLoader loader);
    void configurePluginDataDirectory(File pluginDir);
    String pluginDataPathStatus();
    void setCallbackErrorHandler(BiConsumer<String, Throwable> handler);
    Set<String> methods();
    void compileSnapshot(String inputPath, String outputPath, SecretKey key) throws Exception;
    Object evalSnapshot(String filename, SecretKey key) throws Exception;
    Object evalSnapshot(InputStream input, SecretKey key) throws Exception;
    Object evalSnapshot(byte[] data, SecretKey key) throws Exception;
}
