package dev.yoo.hooks.items.chattime

import android.view.View
import android.widget.TextView
import dev.yoo.utils.KavaReflector
import java.lang.reflect.Field
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap

/** Type-checked, bounded message extraction; no version-specific obfuscated fields or resource IDs. */
internal object ChatTimeStyleAccess {
    private val allFields = ConcurrentHashMap<Class<*>, List<Field>>()
    private val messagePaths = ConcurrentHashMap<Class<*>, List<List<Field>>>()

    fun fields(type: Class<*>): List<Field> = allFields.getOrPut(type) {
        buildList {
            var current: Class<*>? = type
            while (current != null && current != Any::class.java) {
                addAll(KavaReflector.declaredFields(current).filterNot(KavaReflector::isStatic))
                current = current.superclass
            }
        }
    }

    fun root(holder: Any?): View? = holder?.let {
        KavaReflector.readField(ChatTimeStyleLocator.rootField(it.javaClass), it) as? View
    }

    fun timeView(root: View, holder: Any?): TextView? {
        for (candidate in listOf(root.tag, holder).filterNotNull().distinct()) {
            val field = fields(candidate.javaClass).singleOrNull {
                it.name == "timeTV" && TextView::class.java.isAssignableFrom(it.type)
            } ?: continue
            val view = KavaReflector.readField(field, candidate) as? TextView ?: continue
            if (withinRoot(view, root)) return view
        }
        return null
    }

    fun withinRoot(view: View, root: View): Boolean {
        var current: View? = view
        repeat(32) {
            if (current === root) return true
            current = current?.parent as? View ?: return false
        }
        return false
    }

    fun boundCreateTime(owner: Any?, args: Array<Any?>?): Long? {
        // Both APKs read adapter.getData()[position] inside the native binder. The item
        // argument can lag behind that list during a payload/data change; snapshot the same source.
        if (owner != null) {
            val adapterField = fields(owner.javaClass).singleOrNull { ChatTimeStyleLocator.isChatAdapter(it.type) }
            val adapter = KavaReflector.readField(adapterField, owner)
            val getter = adapter?.let { KavaReflector.findMethodRecursive(it.javaClass, "getData") }
            val data = KavaReflector.invoke(getter, adapter) as? List<*>
            val position = args?.getOrNull(2) as? Int
            if (data != null && position != null) return createTime(data.getOrNull(position))
        }
        return createTime(args?.getOrNull(1))
    }

    fun createTime(item: Any?): Long? {
        if (item == null) return null
        val paths = messagePaths.getOrPut(item.javaClass) { paths(item.javaClass, emptyList(), emptySet()) }
        val identities = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        val messages = paths.mapNotNull { path ->
            var value: Any? = item
            for (field in path) value = value?.let { KavaReflector.readField(field, it) }
            value
        }.filter(identities::add)
        // An ambiguous carrier must not borrow a timestamp from an unrelated message.
        if (messages.size != 1) return null
        val message = messages.single()
        val method = KavaReflector.findMethodRecursive(message.javaClass, "getCreateTime")
        val raw = (KavaReflector.invoke(method, message) as? Number)?.toLong() ?: return null
        return when {
            raw <= 0L -> null
            raw < 10_000_000_000L -> raw * 1000L
            else -> raw
        }
    }

    private fun paths(type: Class<*>, path: List<Field>, visited: Set<Class<*>>): List<List<Field>> {
        if (isMessage(type)) return listOf(path)
        if (path.size >= 2 || type in visited) return emptyList()
        if (type.name.startsWith("java.") || type.name.startsWith("android.")) return emptyList()
        return fields(type).take(64).flatMap { field ->
            if (field.type.isPrimitive || field.type.isArray) emptyList()
            else paths(field.type, path + field, visited + type)
        }.take(16)
    }

    private fun isMessage(type: Class<*>): Boolean {
        if (!type.name.startsWith("com.tencent.mm.storage.")) return false
        val time = KavaReflector.findMethodRecursive(type, "getCreateTime") ?: return false
        val id = KavaReflector.findMethodRecursive(type, "getMsgId") ?: return false
        return time.returnType == java.lang.Long.TYPE && id.returnType == java.lang.Long.TYPE
    }
}
