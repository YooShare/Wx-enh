package dev.yoo.hooks.items.script.engine;

import java.io.File;
import java.util.Objects;

/** One directory contract shared by every plugin entrypoint and exercised by the real engine tests. */
public final class ScriptPluginEnvironment {
    private ScriptPluginEnvironment() {}

    public static void bindDirectories(RustScriptInterpreter interpreter, File scriptDir, File pluginDir,
                                       File cacheDir) {
        bind(interpreter, "scriptDir", scriptDir);
        bind(interpreter, "pluginDir", pluginDir);
        bind(interpreter, "cacheDir", cacheDir);
        interpreter.configurePluginDataDirectory(pluginDir);
    }

    private static void bind(RustScriptInterpreter interpreter, String name, File directory) {
        Objects.requireNonNull(directory, name);
        interpreter.set(name, directory.getAbsolutePath());
        interpreter.set(name + "Path", directory.getAbsolutePath());
        interpreter.set(name + "File", directory);
    }
}
