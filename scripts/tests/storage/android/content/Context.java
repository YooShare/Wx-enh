package android.content;

import java.io.File;

/** Minimal Android boundary consumed by the real YooStorage, not an Android implementation. */
public abstract class Context {
    public abstract Context getApplicationContext();
    public abstract String getPackageName();
    public abstract File getDataDir();
    public abstract File getFilesDir();
}
