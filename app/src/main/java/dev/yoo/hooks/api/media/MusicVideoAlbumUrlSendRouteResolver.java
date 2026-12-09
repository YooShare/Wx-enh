package dev.yoo.hooks.api.media;

import dev.yoo.utils.KavaReflector;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Resolves the WXMusicVideoObject AppMsgLogic overload carrying its album URL metadata. */
final class MusicVideoAlbumUrlSendRouteResolver {
    interface Logger {
        void log(String message);
    }

    static final class Route {
        final Method method;
        final Constructor<?> appInfoConstructor;
        final Field appAlbumUrlField;

        Route(Method method, Constructor<?> appInfoConstructor, Field appAlbumUrlField) {
            this.method = method;
            this.appInfoConstructor = appInfoConstructor;
            this.appAlbumUrlField = appAlbumUrlField;
        }
    }

    private MusicVideoAlbumUrlSendRouteResolver() {}

    static Route resolve(Method baseMethod, Class<?> appInfoClass, Logger logger) {
        if (baseMethod == null || appInfoClass == null) return null;
        String targetContext = " owner=" + baseMethod.getDeclaringClass().getName()
                + " base=" + baseMethod.toGenericString();
        try {
            Class<?> messageClass = baseMethod.getParameterTypes()[0];
            Field albumUrlField = KavaReflector.findField(appInfoClass, "c");
            if (albumUrlField == null || albumUrlField.getType() != String.class) {
                log(logger, "定位音乐视频 AppInfo 专辑图 URL 字段失败" + targetContext);
                return null;
            }
            Constructor<?> appInfoConstructor = KavaReflector.findConstructor(appInfoClass);
            if (appInfoConstructor == null) {
                log(logger, "定位音乐视频 AppInfo 构造器失败" + targetContext);
                return null;
            }

            Method match = null;
            for (Method candidate : KavaReflector.declaredMethods(baseMethod.getDeclaringClass())) {
                if (candidate.getReturnType() != int.class || !KavaReflector.isStatic(candidate)) continue;
                Class<?>[] params = candidate.getParameterTypes();
                if (params.length != 9 || params[0] != messageClass
                        || params[1] != String.class || params[2] != String.class || params[3] != String.class
                        || params[4] != int.class || params[5] != String.class || params[6] != String.class
                        || params[7] != int.class || params[8] != appInfoClass) continue;
                if (match != null) {
                    log(logger, "音乐视频封面元数据发送入口存在多个精确匹配，已失败关闭" + targetContext);
                    return null;
                }
                match = KavaReflector.accessible(candidate);
            }
            if (match == null) {
                log(logger, "未找到音乐视频封面元数据发送入口" + targetContext);
                return null;
            }
            return new Route(match, appInfoConstructor, albumUrlField);
        } catch (Throwable error) {
            log(logger, "解析音乐视频封面元数据发送入口异常: " + error.getClass().getSimpleName() + targetContext);
            return null;
        }
    }

    private static void log(Logger logger, String message) {
        if (logger != null) logger.log(message);
    }
}
