package dev.yoo.hooks.api.runtime;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.text.TextUtils;

import dev.yoo.dexkit.DexCacheIdentity;
import dev.yoo.hooks.api.model.WeChatVersionInfo;
import dev.yoo.utils.KavaReflector;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 微信版本与当前实际加载的补丁、ClassLoader 结构指纹。 */
public final class WeChatVersionApi {
    public interface Logger { void log(String message); }

    private static final Pattern CLIENT_VER_PATTERN =
            Pattern.compile("(?:patch\\.client\\.ver|clientVersion|CLIENT_VERSION)\\s*[=:]\\s*(0x[0-9a-fA-F]+|\\d+)");
    private static final Pattern TINKER_ID_PATTERN =
            Pattern.compile("(?:NEW_TINKER_ID|TINKER_ID)\\s*[=:]\\s*([^,}\\s]+)");
    private static final Pattern PATCH_ID_PATTERN =
            Pattern.compile("(?:^|[/\\\\])((?:patch-)[^/\\\\\\s\\\"\\],;]+)");
    private static final Pattern OBJECT_ID_PATTERN = Pattern.compile("@[0-9a-fA-F]+");
    private static final long METADATA_LOG_INTERVAL_NS = 60_000_000_000L;

    private final Context hostContext;
    private final ClassLoader classLoader;
    private final Logger logger;
    private volatile WeChatVersionInfo cached;
    private long metadataLogAt;

    public WeChatVersionApi(Context hostContext, ClassLoader classLoader, Logger logger) {
        this.hostContext = hostContext;
        this.classLoader = classLoader;
        this.logger = logger;
    }

    public boolean isAvailable() { return hostContext != null; }

    public WeChatVersionInfo current() {
        WeChatVersionInfo fresh = build(hostContext, classLoader);
        WeChatVersionInfo value = cached;
        if (value == null || !TextUtils.equals(value.cacheKey, fresh.cacheKey)) {
            cached = fresh;
            value = fresh;
        }
        if (TextUtils.isEmpty(value.clientVersion)) logUnknownMetadata();
        return value;
    }

    public String packageName() { return current().packageName; }
    public String versionName() { return current().versionName; }
    public long versionCode() { return current().versionCode; }
    public String clientVersion() { return current().clientVersion; }
    public String tinkerId() { return current().tinkerId; }
    public String patchId() { return current().patchId; }
    public String cacheKey() { return current().cacheKey; }
    public boolean hasTinkerPatch() { return current().hasTinkerPatch(); }

    public static WeChatVersionInfo build(Context context, ClassLoader loader) {
        return build(context, loader, DexCacheIdentity.FEATURE_SCHEMA);
    }

    private static WeChatVersionInfo build(Context context, ClassLoader loader, String featureSchema) {
        String packageName = context != null ? context.getPackageName() : "";
        String versionName = "";
        long versionCode = 0L;
        long sourceLastModified = 0L;
        if (context != null) {
            try {
                PackageInfo info = context.getPackageManager().getPackageInfo(packageName, 0);
                versionName = safe(info.versionName);
                versionCode = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
            } catch (Throwable error) { rethrowCancellation(error); }
            try {
                ApplicationInfo info = context.getApplicationInfo();
                if (info != null && !TextUtils.isEmpty(info.sourceDir)) {
                    sourceLastModified = new File(info.sourceDir).lastModified();
                }
            } catch (Throwable error) { rethrowCancellation(error); }
        }

        LoaderSnapshot snapshot = snapshot(loader);
        String clientVersion = readBuildConfigClientVersion(loader);
        if (TextUtils.isEmpty(clientVersion)) clientVersion = match(CLIENT_VER_PATTERN, snapshot.loadedText);
        String tinkerId = match(TINKER_ID_PATTERN, snapshot.loadedText);
        // Only a path actually present in the running loader identifies a loaded patch.
        // Pending/newest directories on disk are deliberately never consulted.
        LinkedHashSet<String> patches = new LinkedHashSet<>();
        for (String path : snapshot.paths) {
            String patch = match(PATCH_ID_PATTERN, path);
            if (!TextUtils.isEmpty(patch)) patches.add(patch);
        }
        if (patches.isEmpty()) {
            String patch = match(PATCH_ID_PATTERN, snapshot.loadedText);
            if (!TextUtils.isEmpty(patch)) patches.add(patch);
        }
        String patchId = String.join(",", patches);
        String loaderFingerprint = sha256(snapshot.structure);
        String cacheKey = buildCacheKey(packageName, versionName, versionCode, clientVersion,
                tinkerId, patchId, sourceLastModified, loaderFingerprint, featureSchema);
        return new WeChatVersionInfo(packageName, versionName, versionCode, clientVersion,
                tinkerId, patchId, sourceLastModified, loaderFingerprint, cacheKey);
    }

    public static String buildCacheKey(Context context, ClassLoader loader) {
        return build(context, loader).cacheKey;
    }

    public static String buildCacheKey(Context context, ClassLoader loader, String featureSchema) {
        return build(context, loader, featureSchema).cacheKey;
    }

    private static String buildCacheKey(String packageName, String versionName, long versionCode,
                                        String clientVersion, String tinkerId, String patchId,
                                        long sourceLastModified, String loaderFingerprint, String featureSchema) {
        StringBuilder key = new StringBuilder(DexCacheIdentity.FORMAT);
        appendPart(key, packageName);
        appendPart(key, versionName);
        appendPart(key, String.valueOf(versionCode));
        appendPart(key, clientVersion);
        appendPart(key, tinkerId);
        appendPart(key, patchId);
        appendPart(key, String.valueOf(sourceLastModified));
        appendPart(key, loaderFingerprint);
        appendPart(key, DexCacheIdentity.FEATURE_SCHEMA);
        appendPart(key, featureSchema);
        return key.toString();
    }

    private static void appendPart(StringBuilder target, String value) {
        String part = safe(value);
        target.append('|').append(part.length()).append(':').append(part);
    }

    private static LoaderSnapshot snapshot(ClassLoader loader) {
        LoaderSnapshot result = new LoaderSnapshot();
        StringBuilder structure = new StringBuilder("loader-structure-v2");
        StringBuilder loadedText = new StringBuilder();
        Set<ClassLoader> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ClassLoader current = loader;
        int depth = 0;
        while (current != null && depth++ < 32 && seen.add(current)) {
            appendPart(structure, current.getClass().getName());
            String text = "";
            try { text = stableText(String.valueOf(current)); }
            catch (Throwable error) { rethrowCancellation(error); }
            appendPart(structure, text);
            loadedText.append('\n').append(text);
            Object pathList = KavaReflector.readField(current, "pathList");
            Object elements = KavaReflector.readField(pathList, "dexElements");
            if (elements instanceof Object[]) {
                for (Object element : (Object[]) elements) {
                    if (element == null) continue;
                    appendPart(structure, element.getClass().getName());
                    boolean hasPath = false;
                    for (String field : new String[]{"path", "file", "zip"}) {
                        Object path = KavaReflector.readField(element, field);
                        if (path instanceof File || path instanceof String) {
                            addPath(result, structure, String.valueOf(path));
                            hasPath = true;
                        }
                    }
                    Object dexFile = KavaReflector.readField(element, "dexFile");
                    if (dexFile != null) {
                        try {
                            java.lang.reflect.Method getName = KavaReflector.findMethod(dexFile.getClass(), "getName");
                            Object name = getName != null ? KavaReflector.invokeOrThrow(getName, dexFile) : null;
                            if (name instanceof String) {
                                addPath(result, structure, (String) name);
                                hasPath = true;
                            }
                        } catch (Throwable error) { rethrowCancellation(error); }
                    }
                    if (!hasPath) appendPart(structure, stableText(String.valueOf(element)));
                }
            }
            // Also supports JVM URLClassLoader fixtures and non-Android loader implementations.
            try {
                java.lang.reflect.Method getURLs = KavaReflector.findMethod(current.getClass(), "getURLs");
                Object urls = getURLs != null ? KavaReflector.invokeOrThrow(getURLs, current) : null;
                if (urls instanceof Object[]) {
                    for (Object url : (Object[]) urls) addPath(result, structure, String.valueOf(url));
                }
            } catch (Throwable error) { rethrowCancellation(error); }
            try { current = current.getParent(); }
            catch (Throwable error) { rethrowCancellation(error); current = null; }
        }
        appendPart(structure, current == null ? "boot" : "cycle-or-depth-limit");
        result.structure = structure.toString();
        result.loadedText = loadedText.toString();
        return result;
    }

    private static void addPath(LoaderSnapshot snapshot, StringBuilder structure, String path) {
        snapshot.paths.add(path);
        appendPart(structure, path);
        File file = new File(path);
        appendPart(structure, file.isFile() ? file.length() + ":" + file.lastModified() : "unknown");
    }

    private static String stableText(String text) {
        // Object.toString addresses change at every cold start; ordered loader classes and paths do not.
        return OBJECT_ID_PATTERN.matcher(safe(text)).replaceAll("@object");
    }

    private static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte value : digest) result.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
            return result.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static String readBuildConfigClientVersion(ClassLoader loader) {
        if (loader == null) return "";
        Class<?> config = KavaReflector.loadClass("com.tencent.mm.boot.BuildConfig", loader);
        if (config == null) return "";
        for (String field : new String[]{"CLIENT_VERSION_ARM64", "CLIENT_VERSION", "CLIENT_VERSION_INT", "CLIENTVERSION"}) {
            Object value = KavaReflector.readField(KavaReflector.findDeclaredField(config, field), (Object) null);
            if (value != null && !TextUtils.isEmpty(String.valueOf(value).trim())) return String.valueOf(value).trim();
        }
        return "";
    }

    private static String match(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(safe(text));
        return matcher.find() ? matcher.group(1) : "";
    }

    private static String safe(String value) { return value != null ? value : ""; }

    private static void rethrowCancellation(Throwable error) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = error; cause != null && seen.add(cause); cause = cause.getCause()) {
            if (cause instanceof CancellationException) throw (CancellationException) cause;
            if (cause instanceof InterruptedException) {
                Thread.currentThread().interrupt();
                CancellationException cancelled = new CancellationException("运行时身份读取已中断");
                cancelled.initCause(error);
                throw cancelled;
            }
        }
    }

    private synchronized void logUnknownMetadata() {
        long now = System.nanoTime();
        if (metadataLogAt != 0L && now - metadataLogAt < METADATA_LOG_INTERVAL_NS) return;
        metadataLogAt = now;
        if (logger != null) logger.log("[WeChatVersionApi] clientVersion元数据未知，缓存仍按当前包体和已加载ClassLoader结构隔离");
    }

    private static final class LoaderSnapshot {
        final LinkedHashSet<String> paths = new LinkedHashSet<>();
        String structure;
        String loadedText;
    }
}
