package dev.yoo.hooks.api.message;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.util.Pair;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.lang.reflect.Method;

@RunWith(RobolectricTestRunner.class)
public final class WeChatMessageApiHchatWrapperTest {
    private static final class AppMessage {}
    private static final class MsgIdTalker {}

    private static final class AppMsgLogicFixtures {
        static Pair<Integer, Long> ten(
                AppMessage appMessage,
                String appId,
                String sourceDisplayName,
                String talker,
                String attachPath,
                byte[] thumb,
                String clientMsgId,
                String extension,
                String msgSource,
                long localId) {
            return Pair.create(0, localId);
        }

        static Pair<Integer, Long> twelve(
                AppMessage appMessage,
                String appId,
                String sourceDisplayName,
                String talker,
                String attachPath,
                byte[] thumb,
                String clientMsgId,
                String extension,
                String msgSource,
                MsgIdTalker msgIdTalker,
                boolean fromShare,
                String sourceOverride) {
            return Pair.create(0, 1L);
        }

        static Pair<Integer, Long> rawThirteen(
                AppMessage appMessage,
                String appId,
                String sourceDisplayName,
                String talker,
                String attachPath,
                byte[] thumb,
                String clientMsgId,
                String extension,
                String msgSource,
                MsgIdTalker msgIdTalker,
                boolean fromShare,
                String sourceOverride,
                String optionalTail) {
            return Pair.create(0, 1L);
        }
    }

    private Method method(String name, Class<?>... params) throws Exception {
        return AppMsgLogicFixtures.class.getDeclaredMethod(name, params);
    }

    private Class<?>[] commonPrefix() {
        return new Class<?>[]{AppMessage.class, String.class, String.class, String.class,
                String.class, byte[].class, String.class, String.class, String.class};
    }

    @Test
    public void resolverAcceptsOnlyHchatTenAndTwelveParameterShapes() throws Exception {
        Class<?>[] tenTypes = commonPrefix();
        Class<?>[] ten = java.util.Arrays.copyOf(tenTypes, 10);
        ten[9] = long.class;
        Class<?>[] twelve = java.util.Arrays.copyOf(tenTypes, 12);
        twelve[9] = MsgIdTalker.class;
        twelve[10] = boolean.class;
        twelve[11] = String.class;
        Class<?>[] thirteen = java.util.Arrays.copyOf(twelve, 13);
        thirteen[12] = String.class;

        assertTrue(WeChatMessageApi.isHchatAppMsgMethod(method("ten", ten)));
        assertTrue(WeChatMessageApi.isHchatAppMsgMethod(method("twelve", twelve)));
        assertFalse(WeChatMessageApi.isHchatAppMsgMethod(method("rawThirteen", thirteen)));
    }

    @Test
    public void tenParameterArgumentsMatchHchatOrderAndLongZeroTail() throws Exception {
        Class<?>[] params = java.util.Arrays.copyOf(commonPrefix(), 10);
        params[9] = long.class;
        Method method = method("ten", params);
        AppMessage parsed = new AppMessage();
        byte[] thumb = new byte[]{1, 2};
        Object[] args = WeChatMessageApi.buildHchatAppMsgArgs(method, parsed,
                "appid", "source-display", "room@chatroom", thumb,
                "Hchat_xml_1", "<msgsource/>", null);

        assertEquals(10, args.length);
        assertSame(parsed, args[0]);
        assertEquals("appid", args[1]);
        assertEquals("source-display", args[2]);
        assertEquals("room@chatroom", args[3]);
        assertEquals("", args[4]);
        assertSame(thumb, args[5]);
        assertEquals("Hchat_xml_1", args[6]);
        assertEquals("", args[7]);
        assertEquals("<msgsource/>", args[8]);
        assertEquals(0L, ((Number) args[9]).longValue());
    }

    @Test
    public void twelveParameterArgumentsMatchHchatMsgIdTalkerAndFlags() throws Exception {
        Class<?>[] params = java.util.Arrays.copyOf(commonPrefix(), 12);
        params[9] = MsgIdTalker.class;
        params[10] = boolean.class;
        params[11] = String.class;
        Method method = method("twelve", params);
        AppMessage parsed = new AppMessage();
        MsgIdTalker idTalker = new MsgIdTalker();
        Object[] args = WeChatMessageApi.buildHchatAppMsgArgs(method, parsed,
                "appid", "", "wxid_target", null,
                "Hchat_xml_2", "", idTalker);

        assertEquals(12, args.length);
        assertSame(parsed, args[0]);
        assertEquals("appid", args[1]);
        assertEquals("", args[2]);
        assertEquals("wxid_target", args[3]);
        assertEquals("", args[4]);
        assertNull(args[5]);
        assertEquals("Hchat_xml_2", args[6]);
        assertEquals("", args[7]);
        assertEquals("", args[8]);
        assertSame(idTalker, args[9]);
        assertEquals(Boolean.FALSE, args[10]);
        assertEquals("", args[11]);
    }
}
