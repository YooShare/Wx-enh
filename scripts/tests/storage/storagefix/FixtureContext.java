package storagefix;

import android.content.Context;
import java.io.File;

/** Explicit package/dataDir boundaries, with no relationship to an installed Android app. */
public final class FixtureContext extends Context {
    private final String packageName;
    private final File data;
    private final File files;
    public Context application;
    public boolean failDataDir;
    public FixtureContext(String packageName, File data, File files) {
        this.packageName = packageName;
        this.data = data;
        this.files = files;
    }
    @Override public Context getApplicationContext() { return application; }
    @Override public String getPackageName() { return packageName; }
    @Override public File getDataDir() {
        if (failDataDir) throw new IllegalStateException("injected unavailable dataDir");
        return data;
    }
    @Override public File getFilesDir() { return files; }
}
