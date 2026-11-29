package dev.yoo.hooks.items.script.engine;

import android.content.Context;
import dev.yoo.loader.utils.NativeLibraryLoader;
import me.yun.bsh.rust.BshEngine;

public final class RustScriptLibrary {
    private RustScriptLibrary() {}

    public static void prepare(Context context) {
        Context app = context.getApplicationContext();
        Context owner = app != null ? app : context;
        BshEngine.setLibraryLoader(() -> new NativeLibraryLoader().loadRustBsh(
                owner, RustScriptLibrary.class.getClassLoader()));
    }
}
