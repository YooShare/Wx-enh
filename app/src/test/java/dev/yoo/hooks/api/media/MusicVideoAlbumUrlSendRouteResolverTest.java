package dev.yoo.hooks.api.media;

import org.junit.Test;

import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class MusicVideoAlbumUrlSendRouteResolverTest {
    public static final class HostMediaMessage {}
    public static final class HostAppInfo {
        public String c;
    }
    public static final class HostAppMsgLogic {
        public static int send(HostMediaMessage message,
                               String appId,
                               String source,
                               String talker,
                               int scene,
                               String session,
                               String reserved,
                               int flags,
                               HostAppInfo appInfo) {
            return 0;
        }

        public static Integer boxedReturn(HostMediaMessage message,
                                          String appId,
                                          String source,
                                          String talker,
                                          int scene,
                                          String session,
                                          String reserved,
                                          int flags,
                                          HostAppInfo appInfo) {
            return 0;
        }

        public static int wrongOrder(HostMediaMessage message,
                                     String appId,
                                     String source,
                                     String talker,
                                     int scene,
                                     String session,
                                     int flags,
                                     String reserved,
                                     HostAppInfo appInfo) {
            return 0;
        }
    }

    @Test
    public void resolvesOnlyTheExactStaticTypedAppMsgOverload() throws Exception {
        Method base = HostAppMsgLogic.class.getDeclaredMethod("boxedReturn",
                HostMediaMessage.class, String.class, String.class, String.class,
                int.class, String.class, String.class, int.class, HostAppInfo.class);

        MusicVideoAlbumUrlSendRouteResolver.Route route = MusicVideoAlbumUrlSendRouteResolver.resolve(
                base, HostAppInfo.class, null);

        assertNotNull(route);
        assertEquals("send", route.method.getName());
        assertEquals(HostAppInfo.class, route.appInfoConstructor.getDeclaringClass());
        assertEquals("c", route.appAlbumUrlField.getName());
        HostAppInfo appInfo = new HostAppInfo();
        try {
            route.appAlbumUrlField.set(appInfo, "https://cover.example/album.jpg");
        } catch (IllegalAccessException error) {
            throw new AssertionError(error);
        }
        assertEquals("https://cover.example/album.jpg", appInfo.c);
    }

    @Test
    public void rejectsWrongOverloadShape() throws Exception {
        Method base = NoMatchingAppMsgLogic.class.getDeclaredMethod("base",
                HostMediaMessage.class, String.class, String.class, String.class,
                int.class, String.class);

        assertNull(MusicVideoAlbumUrlSendRouteResolver.resolve(base, HostAppInfo.class, null));
    }

    @Test
    public void rejectsAmbiguousExactOverloads() throws Exception {
        Method base = AmbiguousAppMsgLogic.class.getDeclaredMethod("base",
                HostMediaMessage.class, String.class, String.class, String.class,
                int.class, String.class);

        assertNull(MusicVideoAlbumUrlSendRouteResolver.resolve(base, HostAppInfo.class, null));
    }

    public static final class AmbiguousAppMsgLogic {
        public static int base(HostMediaMessage message,
                               String appId,
                               String source,
                               String talker,
                               int scene,
                               String session) {
            return 0;
        }

        public static int sendFirst(HostMediaMessage message,
                                    String appId,
                                    String source,
                                    String talker,
                                    int scene,
                                    String session,
                                    String reserved,
                                    int flags,
                                    HostAppInfo appInfo) {
            return 0;
        }

        public static int sendSecond(HostMediaMessage message,
                                     String appId,
                                     String source,
                                     String talker,
                                     int scene,
                                     String session,
                                     String reserved,
                                     int flags,
                                     HostAppInfo appInfo) {
            return 0;
        }
    }

    public static final class NoMatchingAppMsgLogic {
        public static int base(HostMediaMessage message,
                               String appId,
                               String source,
                               String talker,
                               int scene,
                               String session) {
            return 0;
        }

        public static int wrongOrder(HostMediaMessage message,
                                     String appId,
                                     String source,
                                     String talker,
                                     int scene,
                                     String session,
                                     int flags,
                                     String reserved,
                                     HostAppInfo appInfo) {
            return 0;
        }
    }
}
