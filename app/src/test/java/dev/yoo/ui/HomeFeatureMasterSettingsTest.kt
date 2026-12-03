package dev.yoo.ui

import android.content.SharedPreferences
import dev.yoo.hooks.items.moments.SnsAntiRecallSettings
import dev.yoo.hooks.items.swipequote.SwipeQuoteSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class HomeFeatureMasterSettingsTest {
    @Test fun swipeMasterDefaultsToLegacyChildStateWithoutWritingMigration() {
        val empty = preferences()
        assertFalse(SwipeQuoteSettings.homeEnabled(empty))
        assertFalse(empty.contains(SwipeQuoteSettings.KEY_HOME_ENABLE))

        val legacyChildren = preferences(
            SwipeQuoteSettings.KEY_ENABLE to false,
            SwipeQuoteSettings.KEY_REPEAT_ENABLE to true,
            SwipeQuoteSettings.KEY_REPEAT_MENU_ENABLE to false
        )
        assertTrue(SwipeQuoteSettings.homeEnabled(legacyChildren))
        assertFalse(legacyChildren.contains(SwipeQuoteSettings.KEY_HOME_ENABLE))
    }

    @Test fun explicitSwipeMasterGatesChildrenAndOverridesDerivedLegacyState() {
        val disabled = preferences(
            SwipeQuoteSettings.KEY_HOME_ENABLE to false,
            SwipeQuoteSettings.KEY_ENABLE to true,
            SwipeQuoteSettings.KEY_REPEAT_ENABLE to true
        )
        val enabled = preferences(SwipeQuoteSettings.KEY_HOME_ENABLE to true)

        assertFalse(SwipeQuoteSettings.homeEnabled(disabled))
        assertTrue(SwipeQuoteSettings.homeEnabled(enabled))
    }

    @Test fun momentsMasterDefaultsToEitherLegacyRecallPathWithoutWritingMigration() {
        val empty = preferences()
        assertFalse(SnsAntiRecallSettings.homeEnabled(empty))
        assertFalse(empty.contains(SnsAntiRecallSettings.KEY_HOME_ENABLE))

        val legacyComment = preferences(
            SnsAntiRecallSettings.KEY_ENABLE to false,
            SnsAntiRecallSettings.KEY_COMMENT_ENABLE to true
        )
        assertTrue(SnsAntiRecallSettings.homeEnabled(legacyComment))
        assertFalse(legacyComment.contains(SnsAntiRecallSettings.KEY_HOME_ENABLE))
    }

    @Test fun explicitMomentsMasterGatesBothLegacyRecallPaths() {
        val disabled = preferences(
            SnsAntiRecallSettings.KEY_HOME_ENABLE to false,
            SnsAntiRecallSettings.KEY_ENABLE to true,
            SnsAntiRecallSettings.KEY_COMMENT_ENABLE to true
        )
        val enabled = preferences(SnsAntiRecallSettings.KEY_HOME_ENABLE to true)

        assertFalse(SnsAntiRecallSettings.homeEnabled(disabled))
        assertTrue(SnsAntiRecallSettings.homeEnabled(enabled))
    }

    private fun preferences(vararg entries: Pair<String, Any>): SharedPreferences {
        val values = entries.toMap()
        return Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)
        ) { _, method, args ->
            when (method.name) {
                "contains" -> values.containsKey(args!![0] as String)
                "getBoolean" -> values[args!![0] as String] as? Boolean ?: args[1] as Boolean
                "getString" -> values[args!![0] as String] as? String ?: args[1] as String?
                "toString" -> "FeatureMasterPreferences"
                "hashCode" -> System.identityHashCode(values)
                "equals" -> false
                else -> throw UnsupportedOperationException(method.name)
            }
        } as SharedPreferences
    }
}
