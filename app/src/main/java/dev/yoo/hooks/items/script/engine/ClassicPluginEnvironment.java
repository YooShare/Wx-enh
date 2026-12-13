package dev.yoo.hooks.items.script.engine;

import java.io.File;
import java.util.Objects;

/** Keeps the established String / Path / File directory bindings with the classic interpreter. */
public final class ClassicPluginEnvironment {
    private ClassicPluginEnvironment() {}

    public static void bindDirectories(ScriptInterpreter interpreter, File scriptDir, File pluginDir,
                                       File cacheDir) throws Exception {
        bind(interpreter, "scriptDir", scriptDir);
        bind(interpreter, "pluginDir", pluginDir);
        bind(interpreter, "cacheDir", cacheDir);
        interpreter.configurePluginDataDirectory(pluginDir);
    }

    private static void bind(ScriptInterpreter interpreter, String name, File directory) throws Exception {
        Objects.requireNonNull(directory, name);
        interpreter.set(name, directory.getAbsolutePath());
        interpreter.set(name + "Path", directory.getAbsolutePath());
        interpreter.set(name + "File", directory);
    }
}
