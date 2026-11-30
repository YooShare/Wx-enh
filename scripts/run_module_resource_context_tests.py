#!/usr/bin/env python3
"""Offline JVM boundary tests for real module-resource production sources.

Compiles ModuleResources.kt, ModuleResourceContext.kt and ModuleFallbackResources.kt
from the working tree. Android, framework-path registration, HLog and KavaReflector
are boundary fixtures; this does not establish Android 16 hidden-API/AssetManager,
LSPosed, actual APK resource tables, native loading or device behavior. No Gradle,
network, device access, existing project scripts or precompiled app classes.
All generated fixture sources/classes live in a disposable temporary directory.
"""
from pathlib import Path
import os
import shlex
import subprocess
import tempfile
import textwrap

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path(os.environ.get('GRADLE_USER_HOME', str(Path.home() / '.gradle'))) / 'caches/modules-2/files-2.1'


def cached(group, artifact, version=None, required=True):
    base = CACHE / group / artifact
    paths = sorted((base / version).glob('*/*.jar') if version else base.glob('*/*/*.jar'))
    paths = [p for p in paths if not p.name.endswith(('-sources.jar', '-javadoc.jar'))]
    if paths:
        return paths[-1]
    if required:
        raise SystemExit(f'Missing offline dependency: {group}:{artifact}; no download attempted')
    return None


FIXTURES = {
    'android/util/DisplayMetrics.java': '''
        package android.util;
        public class DisplayMetrics {}
    ''',
    'android/content/res/Configuration.java': '''
        package android.content.res;
        public class Configuration {}
    ''',
    'android/graphics/Color.java': '''
        package android.graphics;
        public class Color { public static final int TRANSPARENT = 0; }
    ''',
    'android/graphics/drawable/Drawable.java': '''
        package android.graphics.drawable;
        public class Drawable {}
    ''',
    'android/graphics/drawable/ColorDrawable.java': '''
        package android.graphics.drawable;
        public class ColorDrawable extends Drawable { public ColorDrawable(int color) {} }
    ''',
    'android/content/res/ColorStateList.java': '''
        package android.content.res;
        public class ColorStateList {
            public static ColorStateList valueOf(int color) { return new ColorStateList(); }
        }
    ''',
    'android/content/pm/PackageManager.java': '''
        package android.content.pm;
        public class PackageManager {
            public static class NameNotFoundException extends Exception {}
        }
    ''',
    'android/content/res/AssetManager.java': '''
        package android.content.res;
        import java.util.*;
        public class AssetManager implements AutoCloseable {
            public static class Spec {
                public final String name, text;
                public final int id, cookie;
                Spec(String name, String text, int id, int cookie) {
                    this.name=name; this.text=text; this.id=id; this.cookie=cookie;
                }
            }
            public static final Map<String, Spec> registry = new HashMap<>();
            public static final List<AssetManager> instances = new ArrayList<>();
            public Spec spec;
            public boolean closed;
            public AssetManager() { instances.add(this); }
            public static void allow(String path, String name, String text, int id, int cookie) {
                registry.put(path, new Spec(name, text, id, cookie));
            }
            public int addAssetPath(String path) {
                Spec found = registry.get(path);
                if (found == null) return 0;
                spec = found;
                return found.cookie;
            }
            @Override public void close() { closed = true; }
        }
    ''',
    'android/content/res/Resources.java': '''
        package android.content.res;
        import android.util.DisplayMetrics;
        import android.graphics.drawable.Drawable;
        public class Resources {
            public static class Theme {}
            public static class NotFoundException extends RuntimeException {}
            private final AssetManager assets;
            private final DisplayMetrics metrics;
            private final Configuration configuration;
            public Resources(AssetManager assets, DisplayMetrics metrics, Configuration configuration) {
                this.assets=assets; this.metrics=metrics; this.configuration=configuration;
            }
            public AssetManager getAssets() { return assets; }
            public DisplayMetrics getDisplayMetrics() { return metrics; }
            public Configuration getConfiguration() { return configuration; }
            public String getResourceName(int id) {
                if (assets.spec == null || assets.spec.id != id) throw new NotFoundException();
                return assets.spec.name;
            }
            public int getIdentifier(String name, String type, String pkg) {
                return assets.spec != null && assets.spec.name.equals(pkg+":"+type+"/"+name)
                    ? assets.spec.id : 0;
            }
            public CharSequence getText(int id) { getResourceName(id); return assets.spec.text; }
            public String getString(int id) { return getText(id).toString(); }
            public String getString(int id, Object... args) { return String.format(getString(id), args); }
            public Drawable getDrawable(int id, Theme theme) { getResourceName(id); return new Drawable(); }
            public Drawable getDrawableForDensity(int id, int density, Theme theme) { return getDrawable(id, theme); }
            public int getColor(int id) { getResourceName(id); return 0; }
            public int getColor(int id, Theme theme) { return getColor(id); }
            public ColorStateList getColorStateList(int id) { getResourceName(id); return ColorStateList.valueOf(0); }
            public ColorStateList getColorStateList(int id, Theme theme) { return getColorStateList(id); }
            public float getDimension(int id) { getResourceName(id); return 0; }
            public int getDimensionPixelSize(int id) { getResourceName(id); return 0; }
            public int getDimensionPixelOffset(int id) { getResourceName(id); return 0; }
            public String[] getStringArray(int id) { return new String[]{getString(id)}; }
            public CharSequence[] getTextArray(int id) { return new CharSequence[]{getText(id)}; }
        }
    ''',
    'android/content/Context.java': '''
        package android.content;
        import android.content.res.*;
        import android.content.pm.PackageManager;
        import java.io.File;
        public abstract class Context {
            public static final int CONTEXT_INCLUDE_CODE=1, CONTEXT_IGNORE_SECURITY=2;
            public abstract Resources getResources();
            public AssetManager getAssets() { return getResources().getAssets(); }
            public abstract String getPackageName();
            public Context getApplicationContext() { return this; }
            public ClassLoader getClassLoader() { return getClass().getClassLoader(); }
            public abstract Context createPackageContext(String pkg, int flags) throws PackageManager.NameNotFoundException;
            public abstract Object getSharedPreferences(String name, int mode);
            public abstract File getFilesDir();
            public abstract Resources.Theme getTheme();
        }
    ''',
    'android/content/ContextWrapper.java': '''
        package android.content;
        import android.content.res.*;
        import android.content.pm.PackageManager;
        import java.io.File;
        public class ContextWrapper extends Context {
            private final Context base;
            public ContextWrapper(Context base) { this.base=base; }
            public Context getBaseContext() { return base; }
            @Override public Resources getResources() { return base.getResources(); }
            @Override public AssetManager getAssets() { return base.getAssets(); }
            @Override public String getPackageName() { return base.getPackageName(); }
            @Override public Context getApplicationContext() { return base.getApplicationContext(); }
            @Override public ClassLoader getClassLoader() { return base.getClassLoader(); }
            @Override public Context createPackageContext(String pkg, int flags) throws PackageManager.NameNotFoundException {
                return base.createPackageContext(pkg, flags);
            }
            @Override public Object getSharedPreferences(String name, int mode) { return base.getSharedPreferences(name, mode); }
            @Override public File getFilesDir() { return base.getFilesDir(); }
            @Override public Resources.Theme getTheme() { return base.getTheme(); }
        }
    ''',
    'dev/yoo/BuildConfig.java': '''
        package dev.yoo;
        public class BuildConfig { public static final String APPLICATION_ID="dev.yoo.wxenh"; }
    ''',
    'dev/yoo/R.java': '''
        package dev.yoo;
        public class R { public static class string { public static final int app_name=0x7f010001; } }
    ''',
    'dev/yoo/loader/utils/NativeLibraryLoader.java': '''
        package dev.yoo.loader.utils;
        public class NativeLibraryLoader {
            public static String registered;
            public static String getRegisteredModuleApkPath() { return registered; }
        }
    ''',
    'dev/yoo/utils/HLog.java': '''
        package dev.yoo.utils;
        import java.util.*;
        public class HLog {
            public static final List<String> messages=new ArrayList<>();
            public static final List<Throwable> errors=new ArrayList<>();
            public static void e(String message, Throwable error) { messages.add(message); errors.add(error); }
        }
    ''',
    'dev/yoo/utils/KavaReflector.java': '''
        package dev.yoo.utils;
        import java.lang.reflect.*;
        public class KavaReflector {
            public static Constructor<?> findConstructor(Class<?> type, Class<?>... parameters) {
                try { return type.getDeclaredConstructor(parameters); } catch (Exception e) { return null; }
            }
            public static Object newInstance(Constructor<?> constructor, Object... args) {
                try { return constructor.newInstance(args); } catch (Exception e) { return null; }
            }
            public static Method findMethod(Class<?> type, String name, Class<?>... parameters) {
                try { return type.getDeclaredMethod(name, parameters); } catch (Exception e) { return null; }
            }
            public static Object invokeOrThrow(Method method, Object receiver, Object... args) throws Exception {
                return method.invoke(receiver, args);
            }
        }
    ''',
}

SUITE = r'''
package resourcecontext;
import android.content.*;
import android.content.res.*;
import android.content.pm.PackageManager;
import android.util.DisplayMetrics;
import dev.yoo.BuildConfig;
import dev.yoo.R;
import dev.yoo.hooks.items.script.agent.ModuleResources;
import dev.yoo.hooks.items.script.agent.ModuleResourceContext;
import dev.yoo.loader.utils.NativeLibraryLoader;
import dev.yoo.utils.HLog;
import java.io.File;
import java.lang.reflect.*;
import java.util.*;

public final class Suite {
    static final int ID=R.string.app_name;
    static final String OWNER=BuildConfig.APPLICATION_ID+":string/app_name";
    static int passed;
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    static class Host extends Context {
        final Resources resources;
        Resources pmResources;
        int pmCalls, lastFlags;
        final Object preferences=new Object();
        final File files=new File("host-private-files");
        final Resources.Theme theme=new Resources.Theme();
        final ClassLoader loader=new ClassLoader() {};
        Host(Resources resources) { this.resources=resources; }
        public Resources getResources() { return resources; }
        public String getPackageName() { return "com.tencent.mm"; }
        public ClassLoader getClassLoader() { return loader; }
        public Object getSharedPreferences(String name, int mode) { return preferences; }
        public File getFilesDir() { return files; }
        public Resources.Theme getTheme() { return theme; }
        public Context createPackageContext(String pkg, int flags) throws PackageManager.NameNotFoundException {
            pmCalls++; lastFlags=flags;
            check(BuildConfig.APPLICATION_ID.equals(pkg), "wrong PM target");
            check((flags & CONTEXT_INCLUDE_CODE)==0, "PM must not load module code");
            if (pmResources==null) throw new PackageManager.NameNotFoundException();
            return new Host(pmResources);
        }
    }
    static Resources table(String key, String name, String text) {
        AssetManager.allow(key, name, text, ID, 1);
        AssetManager assets=new AssetManager();
        assets.addAssetPath(key);
        return new Resources(assets, new DisplayMetrics(), new Configuration());
    }
    static Host host() { return new Host(table("host", "com.tencent.mm:string/app_name", "HOST")); }
    static Field field(String name) throws Exception {
        Field field=ModuleResources.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
    static void set(String name, Object value) throws Exception { field(name).set(null, value); }
    @SuppressWarnings("unchecked")
    static Map<String,Long> failureTimes() throws Exception {
        return (Map<String,Long>) field("failureLogAt").get(null);
    }
    static void reset() throws Exception {
        set("loaded", false); set("primary", null); set("tables", Collections.emptyList());
        failureTimes().clear();
        Field cached=ModuleResourceContext.class.getDeclaredField("cached");
        cached.setAccessible(true); cached.set(null, null);
        NativeLibraryLoader.registered=null;
        AssetManager.registry.clear(); AssetManager.instances.clear();
        HLog.messages.clear(); HLog.errors.clear();
    }
    static void registeredPathAndContextSeparation() throws Exception {
        reset(); Host host=host();
        AssetManager.allow("registered-apk", OWNER, "MODULE", ID, 1);
        NativeLibraryLoader.registered="registered-apk";
        Resources module=ModuleResources.INSTANCE.get(host);
        check(module!=null, "registered resources must succeed while PM always throws");
        check(host.pmCalls==0 && HLog.errors.isEmpty(), "valid framework path must bypass PM and its errors");
        check(module.getDisplayMetrics()==host.resources.getDisplayMetrics(), "host metrics retained");
        check(module.getConfiguration()==host.resources.getConfiguration(), "host resource configuration retained");
        Context pure=ModuleResourceContext.createModuleContext(host);
        check(pure instanceof ContextWrapper && ((ContextWrapper)pure).getBaseContext()==host, "pure context host base");
        check(pure.getResources()==module && pure.getAssets()==module.getAssets(), "pure resources and assets match module");
        check(pure.getAssets()!=host.getAssets(), "pure assets are not host assets");
        check(pure.getPackageName().equals(host.getPackageName()), "host package identity retained");
        check(pure.getApplicationContext()==host, "host application identity retained");
        check(pure.getClassLoader()==host.loader, "host classloader retained");
        check(pure.getSharedPreferences("account", 0)==host.preferences, "host preference identity retained");
        check(pure.getFilesDir()==host.files && pure.getTheme()==host.theme, "host file and theme identity retained");
        Context mixed=ModuleResourceContext.Companion.of(host);
        check(mixed.getResources()!=module, "UI factory still creates mixed resources");
        check(mixed.getResources().getClass().getSimpleName().equals("ModuleFallbackResources"), "real UI fallback wrapper retained");
        check(mixed.getResources().getText(ID).toString().equals("HOST"), "UI collision remains existing host-first semantics");
        check(pure.getResources().getText(ID).toString().equals("MODULE"), "pure context cannot resolve colliding host ID");
        check(mixed.getAssets()==host.getAssets(), "existing UI asset delegation unchanged");
        passed++;
    }
    static void packageOnlyFallback() throws Exception {
        reset(); Host host=host(); host.pmResources=table("pm", OWNER, "PM_MODULE");
        Context pure=ModuleResourceContext.createModuleContext(host);
        check(pure!=null && pure.getResources()==host.pmResources, "PM succeeds without registration");
        check(pure.getAssets()==host.pmResources.getAssets(), "PM module assets exposed");
        check(host.pmCalls==1 && host.lastFlags==Context.CONTEXT_IGNORE_SECURITY, "resource-only PM flags");
        check(HLog.errors.isEmpty(), "successful PM fallback should not emit errors");
        passed++;
    }
    static void failedLoadLogsAndRetries() throws Exception {
        reset(); Host host=host();
        check(ModuleResourceContext.createModuleContext(host)==null, "all failed sources must not fabricate context");
        check(!field("loaded").getBoolean(null), "failure must not become loaded");
        check(HLog.errors.size()==1 && HLog.errors.get(0) instanceof PackageManager.NameNotFoundException,
            "keep actual PM failure in HLog");
        check(ModuleResources.INSTANCE.get(host)==null && host.pmCalls==2, "failure is retryable");
        check(HLog.errors.size()==1, "same failure is rate-limited");
        failureTimes().put("pkg", System.nanoTime()-61_000_000_000L);
        check(ModuleResources.INSTANCE.get(host)==null && HLog.errors.size()==2, "expired log window emits error again");
        AssetManager.allow("late-registration", OWNER, "RECOVERED", ID, 1);
        NativeLibraryLoader.registered="late-registration";
        check(ModuleResources.INSTANCE.get(host)!=null && field("loaded").getBoolean(null), "later registration recovers");
        check(host.pmCalls==3, "recovery with framework path skips PM");
        passed++;
    }
    static void collisionRejected(String wrongName) throws Exception {
        reset(); Host host=host();
        AssetManager.allow("collision-apk", wrongName, "WRONG", ID, 1);
        NativeLibraryLoader.registered="collision-apk";
        check(ModuleResources.INSTANCE.get(host)==null, "same ID with wrong owner/type/name must be rejected");
        check(!field("loaded").getBoolean(null) && HLog.errors.size()==2, "collision failure logged and retryable");
        check(AssetManager.instances.get(AssetManager.instances.size()-1).closed, "rejected APK manager closed");
        passed++;
    }
    static void missingProbeKeepsCause() throws Exception {
        reset(); Host host=host();
        AssetManager.allow("missing-probe", OWNER, "WRONG_ID", ID+1, 1);
        NativeLibraryLoader.registered="missing-probe";
        check(ModuleResources.INSTANCE.get(host)==null, "missing compiled probe ID must fail");
        check(HLog.errors.size()==2 && HLog.errors.get(0) instanceof Resources.NotFoundException,
            "keep actual missing-probe cause in HLog rather than swallowing it");
        passed++;
    }
    static void pmCollisionRejected() throws Exception {
        reset(); Host host=host(); host.pmResources=table("wrong-pm", "other.package:string/app_name", "WRONG");
        check(ModuleResources.INSTANCE.get(host)==null, "PM resources also need owner probe");
        check(!field("loaded").getBoolean(null) && HLog.errors.size()==1, "PM collision cannot report loaded");
        passed++;
    }
    static void zeroCookieFallsBack() throws Exception {
        reset(); Host host=host(); host.pmResources=table("pm", OWNER, "PM_MODULE");
        AssetManager.allow("zero-cookie", OWNER, "WRONG", ID, 0);
        NativeLibraryLoader.registered="zero-cookie";
        check(ModuleResources.INSTANCE.get(host)==host.pmResources, "zero cookie must reject APK and fall back");
        check(host.pmCalls==1 && HLog.errors.size()==1, "real APK failure remains logged despite successful fallback");
        check(AssetManager.instances.get(AssetManager.instances.size()-1).closed, "failed cookie manager closed");
        passed++;
    }
    static void uiFailureNotCached() throws Exception {
        reset(); Host host=host();
        Context failed=ModuleResourceContext.Companion.of(host);
        check(failed.getResources()==host.resources, "failed UI resource fallback remains host-only");
        host.pmResources=table("pm", OWNER, "PM_MODULE");
        Context recovered=ModuleResourceContext.Companion.of(host);
        check(recovered!=failed && recovered.getResources()!=host.resources, "failed UI wrapper must not freeze retry");
        check(ModuleResourceContext.createModuleContext(host).getResources()==host.pmResources, "pure factory remains separate after UI recovery");
        passed++;
    }
    public static void main(String[] args) throws Exception {
        registeredPathAndContextSeparation();
        packageOnlyFallback();
        failedLoadLogsAndRetries();
        collisionRejected("other.package:string/app_name");
        collisionRejected(BuildConfig.APPLICATION_ID+":string/not_app_name");
        collisionRejected(BuildConfig.APPLICATION_ID+":drawable/app_name");
        pmCollisionRejected();
        missingProbeKeepsCause();
        zeroCookieFallsBack();
        uiFailureNotCached();
        System.out.println("PASS: "+passed+" module-resource JVM boundary scenarios");
        System.out.println("Boundary only: no real APK, Android/LSPosed, native or device validation.");
    }
}
'''


def main():
    compiler_jar = (cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '2.4.20', False)
                    or cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable'))
    version = compiler_jar.parents[1].name
    compiler = [compiler_jar]
    for artifact in ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable'):
        jar = cached('org.jetbrains.kotlin', artifact, version, False) or cached('org.jetbrains.kotlin', artifact, required=False)
        if jar:
            compiler.append(jar)
    for group, artifact in (('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
                            ('org.jetbrains.intellij.deps', 'trove4j'), ('org.jetbrains', 'annotations')):
        jar = cached(group, artifact, required=False)
        if jar:
            compiler.append(jar)
    runtime = [cached('org.jetbrains.kotlin', 'kotlin-stdlib', version)]
    annotations = cached('org.jetbrains', 'annotations', required=False)
    if annotations:
        runtime.append(annotations)
    directory = ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/agent'
    sources = [directory / name for name in ('ModuleResources.kt', 'ModuleResourceContext.kt', 'ModuleFallbackResources.kt')]
    if not all(source.is_file() for source in sources):
        raise SystemExit('Missing production resource source; no files changed')
    resources_text = sources[0].read_text(encoding='utf-8')
    if 'ProotEnvironment' in resources_text:
        raise SystemExit('ModuleResources must not pull in ProotEnvironment')
    host = (ROOT / 'app/src/main/java/dev/yoo/runtime/HostRuntime.java').read_text(encoding='utf-8')
    factory = host.split('private Context createModuleContext(Context hostContext)', 1)[1].split('private ClassLoader', 1)[0]
    if 'ModuleResourceContext.createModuleContext(hostContext)' not in factory or 'createPackageContext' in factory:
        raise SystemExit('HostRuntime factory must delegate to the pure resource context')
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    print('Compiling 3 real resource sources against disposable Android/framework/log/reflection boundaries.', flush=True)
    with tempfile.TemporaryDirectory(prefix='module-resource-context-tests-') as temporary:
        temporary = Path(temporary)
        classes = temporary / 'classes'
        classes.mkdir()
        boundaries = []
        for relative, source in FIXTURES.items():
            path = temporary / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(textwrap.dedent(source).strip()+'\n', encoding='utf-8')
            boundaries.append(path)
        suite = temporary / 'resourcecontext/Suite.java'
        suite.parent.mkdir(parents=True, exist_ok=True)
        suite.write_text(SUITE, encoding='utf-8')
        runtime_cp = os.pathsep.join(map(str, [classes]+runtime))

        def run(label, command):
            result = subprocess.run(command, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
            output = result.stdout
            for path, marker in ((temporary, '<temporary>'), (ROOT, '<project>'), (Path.home(), '<home>')):
                output = output.replace(str(path), marker)
            if output:
                print(output.rstrip(), flush=True)
            if result.returncode:
                raise SystemExit(f'{label} failed: exit {result.returncode}; no Gradle/network attempted')

        run('Compile Java boundaries', javac + ['-encoding', 'UTF-8', '--release', '17', '-d', str(classes)]
            + list(map(str, boundaries)))
        run('Compile production Kotlin', java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
            'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect', '-jvm-target', '17',
            '-module-name', 'module_resource_context_boundary', '-classpath', runtime_cp, '-d', str(classes)]
            + list(map(str, sources)))
        run('Compile resource scenario suite', javac + ['-encoding', 'UTF-8', '--release', '17',
            '-classpath', runtime_cp, '-d', str(classes), str(suite)])
        run('Run resource scenario suite', java + ['-Xmx256m', '-cp', runtime_cp, 'resourcecontext.Suite'])


if __name__ == '__main__':
    main()
