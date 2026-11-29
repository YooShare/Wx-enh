package h.Hchat.ui.miuix

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.Collections
import java.util.WeakHashMap

/** Application callbacks contain no Activity/page closure; they only clear matching picker owners. */
internal object WxEnhUiOwnerLifecycle {
    private val applications = Collections.newSetFromMap(WeakHashMap<Application, Boolean>())
    private val callback = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = clearOwner(activity)
    }

    @Synchronized
    fun ensure(activity: Activity) {
        val application = activity.application
        if (applications.add(application)) application.registerActivityLifecycleCallbacks(callback)
    }

    fun clearOwner(activity: Activity) {
        ScheduledTaskFilePickerBridge.clearOwner(activity)
        ScriptPluginDocumentBridge.clearOwner(activity)
        ConfigImportExportBridge.clearOwner(activity)
    }
}
