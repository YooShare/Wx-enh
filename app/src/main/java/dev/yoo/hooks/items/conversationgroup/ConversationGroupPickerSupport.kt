package dev.yoo.hooks.items.conversationgroup

import android.content.Context

data class ConversationGroupPickerFilter(
    val id: String,
    val name: String,
    val conversationIds: Set<String>
)

object ConversationGroupPickerSupport {
    @JvmStatic
    fun filters(context: Context, availableIds: Collection<String>): List<ConversationGroupPickerFilter> {
        if (!ConversationGroupStore.isEnabled(context)) return emptyList()
        val groups = ConversationGroupStore.load(context)
        return filters(groups, availableIds)
    }

    @JvmStatic
    fun filters(
        groups: List<ConversationGroup>,
        availableIds: Collection<String>
    ): List<ConversationGroupPickerFilter> {
        val candidates = availableIds.asSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .filterNot { it.startsWith("wxid_yoo_group_") }
            .toSet()
        if (candidates.isEmpty()) return emptyList()

        if (groups.isEmpty()) return emptyList()
        val byId = groups.associateBy { it.id }
        return groups.mapNotNull { group ->
            val ids = descendantConversationIds(groups, group.id).intersect(candidates)
            if (ids.isEmpty()) return@mapNotNull null
            ConversationGroupPickerFilter(
                id = group.id,
                name = groupPath(group.id, byId),
                conversationIds = ids
            )
        }
    }

    private fun descendantConversationIds(
        groups: List<ConversationGroup>,
        rootId: String
    ): Set<String> {
        val byParent = groups.groupBy { it.parentId }
        val byId = groups.associateBy { it.id }
        val result = linkedSetOf<String>()
        val visited = hashSetOf<String>()
        fun collect(id: String) {
            if (!visited.add(id)) return
            byId[id]?.conversationIds.orEmpty()
                .forEach { if (it.isNotBlank()) result.add(it) }
            byParent[id].orEmpty().forEach { collect(it.id) }
        }
        collect(rootId)
        return result
    }

    private fun groupPath(groupId: String, byId: Map<String, ConversationGroup>): String {
        val names = ArrayDeque<String>()
        val visited = hashSetOf<String>()
        var current = byId[groupId]
        while (current != null && visited.add(current.id)) {
            names.addFirst(current.name)
            current = current.parentId?.let(byId::get)
        }
        return names.joinToString(" / ").ifBlank { byId[groupId]?.name.orEmpty() }
    }
}
