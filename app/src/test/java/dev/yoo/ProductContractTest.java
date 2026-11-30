package dev.yoo;

import dev.yoo.product.FeatureCatalog;
import dev.yoo.scan.ScanSourcePolicy;
import java.util.Arrays;
import java.util.HashSet;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProductContractTest {
    private Object[] args(int source, int scene) {
        Object[] a = new Object[16];
        for (int i = 0; i < a.length; i++) a[i] = new Object();
        a[2] = 91; a[3] = source; a[4] = scene;
        return a;
    }

    @Test public void catalogHasExactlyFourteenDistinctStableFeatures() {
        assertEquals(14, FeatureCatalog.visibleIds().size());
        assertEquals(14, new HashSet<>(FeatureCatalog.visibleIds()).size());
        for (String id : Arrays.asList("anti_recall", "sns_anti_recall", "qq_music_order",
                "scheduled_task", "quick_terminate", "script_plugin", "swipe_quote",
                "remove_moments_ads", "input_hint", "fake_scan_camera", "block_typing_report",
                "emoji_save", "call_media_limit", "profile_id")) {
            assertTrue(id, FeatureCatalog.contains(id));
        }
    }
    @Test public void catalogRejectsExcludedFeaturesAndUnknownValues() {
        for (String id : Arrays.asList(null, "", "plugin_agent_entry", "selected_messages",
                "moments_auto_like", "online_plugins", "scheduled_sns", "input_hint ")) {
            assertFalse(String.valueOf(id), FeatureCatalog.contains(id));
        }
    }
    @Test(expected = UnsupportedOperationException.class)
    public void catalogIsImmutable() { FeatureCatalog.visibleIds().add("extra"); }
    @Test public void albumSourceUsesCameraContract() {
        Object[] a = args(1, 34); assertTrue(ScanSourcePolicy.patch(a));
        assertEquals(0, a[3]); assertEquals(4, a[4]);
    }
    @Test public void longPressSourceUsesCameraContract() {
        Object[] a = args(4, 37); assertTrue(ScanSourcePolicy.patch(a));
        assertEquals(0, a[3]); assertEquals(4, a[4]);
    }
    @Test public void cameraAndOtherBusinessScenesStayUntouched() {
        for (int[] pair : new int[][] {{0,4},{1,4},{4,34},{1,37},{0,34},{2,37},{9,99}}) {
            Object[] a = args(pair[0], pair[1]); Object[] before = a.clone();
            assertFalse(ScanSourcePolicy.patch(a)); assertArrayEquals(before, a);
        }
    }
    @Test public void onlySourceAndA8KeySceneMayChange() {
        for (int[] pair : new int[][] {{1,34},{4,37}}) {
            Object[] a = args(pair[0], pair[1]); Object[] before = a.clone();
            assertTrue(ScanSourcePolicy.patch(a));
            for (int i = 0; i < a.length; i++) if (i != 3 && i != 4) assertSame(before[i], a[i]);
        }
    }
    @Test public void nullOrWrongSignaturesStayUntouched() {
        assertFalse(ScanSourcePolicy.patch(null));
        for (int length : new int[] {0,4,5,15,17,24}) {
            Object[] a = new Object[length]; Object[] before = a.clone();
            assertFalse(ScanSourcePolicy.patch(a)); assertArrayEquals(before, a);
        }
    }
    @Test public void nonIntArgumentsAreNotCoerced() {
        for (Object value : new Object[] {null, "1", 1L, 1.0, true}) {
            Object[] a = args(1,34); a[3] = value; Object[] before = a.clone();
            assertFalse(ScanSourcePolicy.patch(a)); assertArrayEquals(before, a);
        }
    }
    @Test public void applyingCameraPatchTwiceIsIdempotent() {
        Object[] a = args(1,34); assertTrue(ScanSourcePolicy.patch(a));
        Object[] once = a.clone(); assertFalse(ScanSourcePolicy.patch(a)); assertArrayEquals(once,a);
    }
}
