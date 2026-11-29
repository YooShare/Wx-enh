package h.Hchat;

import org.junit.Test;
import static org.junit.Assert.*;

public class WxEnhHostScopeTest {
    @Test public void mainProcessIsIncludedWithoutBeingAnAppBrandProcess() {
        assertTrue(WxEnhHostScope.isSupportedProcess("com.tencent.mm"));
        assertFalse(WxEnhHostScope.isAppBrandProcess("com.tencent.mm"));
    }

    @Test public void includesExactlyTheFiveManifestDeclaredAppBrandProcesses() {
        for (int index = 0; index <= 4; index++) {
            String process = "com.tencent.mm:appbrand" + index;
            assertTrue(WxEnhHostScope.isSupportedProcess(process));
            assertTrue(WxEnhHostScope.isAppBrandProcess(process));
        }
    }

    @Test public void unrelatedAndPrefixCollidingProcessesStayOutsideTheScope() {
        for (String process : new String[] { null, "", "com.tencent.mm:push",
                "com.tencent.mm:tools", "com.tencent.mm:appbrand", "com.tencent.mm:appbrand5",
                "com.tencent.mm:appbrand01", "com.tencent.mm:appbrand0:other",
                "com.tencent.mm:appbrand0other", "other.com.tencent.mm", "other:appbrand0" }) {
            assertFalse(String.valueOf(process), WxEnhHostScope.isSupportedProcess(process));
            assertFalse(String.valueOf(process), WxEnhHostScope.isAppBrandProcess(process));
        }
    }
}
