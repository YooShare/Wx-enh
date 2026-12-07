package dev.yoo.hooks.api.core

import dev.yoo.hooks.api.model.WeChatContact

/** In-memory API boundary: never opens a database, account, APK, or sender. */
data class FixtureLabel(
    val labelId: String,
    val labelName: String,
    val userNameList: List<String>
)

class FixtureContactApi(
    var friends: List<WeChatContact> = emptyList(),
    var groups: List<WeChatContact> = emptyList(),
    var officials: List<WeChatContact> = emptyList(),
    var customerServices: List<WeChatContact> = emptyList(),
    var labels: List<FixtureLabel> = emptyList()
) {
    var isAvailable: Boolean = true
    var customerError: Throwable? = null
    var friendReads = 0
    var groupReads = 0
    var officialReads = 0
    var customerReads = 0
    var labelReads = 0

    fun getPickerContacts(): List<WeChatContact> {
        friendReads++
        return friends
    }

    fun getPickerGroups(): List<WeChatContact> {
        groupReads++
        return groups
    }

    fun getPickerOfficialAccounts(): List<WeChatContact> {
        officialReads++
        return officials
    }

    fun getPickerCustomerServiceContacts(): List<WeChatContact> {
        customerReads++
        customerError?.let { throw it }
        return customerServices
    }

    fun getContactLabelList(): List<FixtureLabel> {
        labelReads++
        return labels
    }

    fun reads(): List<Int> = listOf(friendReads, groupReads, officialReads, customerReads, labelReads)
}

class FixtureConversations(val usernames: List<String>) {
    fun getRecentConversationUsernames(limit: Int): List<String> = usernames.take(limit)
}

object FixtureContactGroup {
    fun contacts(): FixtureContactApi? = WeChatApis.contactApi
}

object WeChatApis {
    var contactApi: FixtureContactApi? = null
    var conversationApi: FixtureConversations? = null

    fun contact(): FixtureContactGroup = FixtureContactGroup
    fun conversations(): FixtureConversations? = conversationApi
}
