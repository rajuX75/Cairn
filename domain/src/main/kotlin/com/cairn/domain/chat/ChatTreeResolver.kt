package com.cairn.domain.chat

import com.cairn.domain.model.ChatMessage
import com.cairn.domain.model.VisibleChatMessage
import javax.inject.Inject

/**
 * Pure Kotlin solver for Cairn's parent-linked conversation message tree.
 * Guards against cycles and orphaned references so UI rendering never breaks.
 */
class ChatTreeResolver @Inject constructor() {

    fun resolveVisibleBranch(messages: List<ChatMessage>, activeLeafId: String?): List<VisibleChatMessage> {
        if (messages.isEmpty()) return emptyList()

        val byId = messages.associateBy { it.id }
        val childrenByParent = messages
            .sortedWith(compareBy<ChatMessage> { it.createdAtMillis }.thenBy { it.id })
            .groupBy { it.parentId }

        val targetLeaf = activeLeafId?.let { byId[it] }
            ?: messages.maxWithOrNull(compareBy<ChatMessage> { it.createdAtMillis }.thenBy { it.id })
            ?: return emptyList()

        val path = mutableListOf<ChatMessage>()
        val visited = mutableSetOf<String>()
        var cursor: ChatMessage? = targetLeaf
        while (cursor != null && visited.add(cursor.id)) {
            path += cursor
            cursor = cursor.parentId?.let { byId[it] }
        }
        path.reverse()

        return path.map { node ->
            val siblings = childrenByParent[node.parentId].orEmpty()
            val idx = siblings.indexOfFirst { it.id == node.id }.coerceAtLeast(0)
            VisibleChatMessage(
                message = node,
                siblingIndex = idx,
                siblingCount = siblings.size.coerceAtLeast(1),
                siblingIds = siblings.map { it.id },
            )
        }
    }

    fun resolveLeafForBranch(messages: List<ChatMessage>, startNodeId: String): String? {
        val byId = messages.associateBy { it.id }
        if (startNodeId !in byId) return null

        val childrenByParent = messages
            .sortedWith(compareBy<ChatMessage> { it.createdAtMillis }.thenBy { it.id })
            .groupBy { it.parentId }

        var currentId = startNodeId
        val visited = mutableSetOf(currentId)
        var next = childrenByParent[currentId]?.lastOrNull()
        while (next != null && visited.add(next.id)) {
            currentId = next.id
            next = childrenByParent[currentId]?.lastOrNull()
        }
        return currentId
    }

    fun collectSubtreeIds(messages: List<ChatMessage>, rootMessageId: String): List<String> {
        val childrenByParent = messages.groupBy { it.parentId }
        val result = mutableListOf<String>()
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        queue.addLast(rootMessageId)
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (visited.add(id)) {
                result += id
                childrenByParent[id].orEmpty().forEach { child ->
                    queue.addLast(child.id)
                }
            }
        }
        return result
    }

    fun resolveLeafAfterDelete(
        remainingMessages: List<ChatMessage>,
        deletedNode: ChatMessage?,
        previousActiveLeafId: String?,
    ): String? {
        if (remainingMessages.isEmpty()) return null
        val remainingIds = remainingMessages.mapTo(mutableSetOf()) { it.id }
        if (previousActiveLeafId != null && previousActiveLeafId in remainingIds) {
            return previousActiveLeafId
        }
        val parentId = deletedNode?.parentId
        if (parentId != null && parentId in remainingIds) {
            return resolveLeafForBranch(remainingMessages, parentId)
        }
        return remainingMessages.maxWithOrNull(
            compareBy<ChatMessage> { it.createdAtMillis }.thenBy { it.id },
        )?.id
    }
}
