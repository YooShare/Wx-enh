package dev.yoo.hooks.items.selectedmessages

import dev.yoo.compat.CustomerServiceContactContract
import dev.yoo.hooks.api.core.FixtureContactApi
import dev.yoo.hooks.api.core.FixtureConversations
import dev.yoo.hooks.api.core.FixtureLabel
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.api.model.WeChatContact
import dev.yoo.ui.miuix.VoiceForwardMiuixDialog.ContactItem
import dev.yoo.utils.HLog

private const val FRIEND = "fixture-friend"
private const val GROUP = "fixture-group@chatroom"
private const val OFFICIAL = "gh_fixture_official"
private const val SERVICE = "fixture-session@kefu.openim"
private var completed = 0

private fun contact(
    id: String,
    nickname: String = "",
    remark: String = "",
    alias: String = "",
    avatar: String = "",
    backup: String = ""
): WeChatContact = WeChatContact(id, nickname, alias, remark, avatar, backup, "", "", "", 0, 1)

private fun fixture(): FixtureContactApi {
    val api = FixtureContactApi(
        // Deliberately contaminate old sources, as historical contact/cache rows can do.
        friends = listOf(contact(FRIEND, "好友原名", "好友备注", "fixture_alias"), contact(SERVICE, "旧好友源")),
        groups = listOf(contact(GROUP, "群原名", "群备注"), contact(GROUP, "重复群")),
        officials = listOf(contact(OFFICIAL, "公众号原名"), contact(SERVICE, "旧公众号源")),
        customerServices = listOf(
            contact(SERVICE, "客服会话", "客服备注", "fixture_service_alias", "fixture-avatar-primary", "fixture-avatar-backup"),
            contact(SERVICE, "重复客服")
        ),
        labels = listOf(
            FixtureLabel("work", "工作", listOf(FRIEND)),
            FixtureLabel("work-duplicate", "工作", listOf(FRIEND)),
            FixtureLabel("service-label", "客服误带标签", listOf(SERVICE))
        )
    )
    WeChatApis.contactApi = api
    WeChatApis.conversationApi = FixtureConversations(listOf(SERVICE, GROUP, FRIEND, OFFICIAL))
    return api
}

private fun clearRepository() {
    for (name in listOf("allContacts", "friendContacts")) {
        SelectedMessageContactRepository::class.java.getDeclaredField(name).apply {
            isAccessible = true
            set(null, null)
        }
    }
    WeChatApis.contactApi = null
    WeChatApis.conversationApi = null
    HLog.errors.clear()
}

private fun installFriendCache(items: List<ContactItem>) {
    val repository = SelectedMessageContactRepository::class.java
    val cacheType = repository.declaredClasses.single { it.simpleName == "CachedContacts" }
    val cache = cacheType.declaredConstructors.single().apply { isAccessible = true }
        .newInstance(items, System.currentTimeMillis())
    repository.getDeclaredField("friendContacts").apply {
        isAccessible = true
        set(null, cache)
    }
}

private fun List<ContactItem>.ids(): List<String> = map { it.id }

private fun case(name: String, test: () -> Unit) {
    clearRepository()
    test()
    completed++
    println("PASS repository: $name")
}

fun main() {
    case("all recipients retain recent order and deduplicate actual IDs") {
        val api = fixture()
        val loaded = SelectedMessageContactRepository.load(friendsOnly = false)
        check(loaded.ids() == listOf(SERVICE, GROUP, FRIEND, OFFICIAL)) { loaded.ids() }
        check(api.reads() == listOf(1, 1, 1, 1, 1)) { api.reads() }
        check(HLog.errors.isEmpty())
    }
    case("customer display name aliases avatars and actual identity survive mapping") {
        fixture()
        val item = SelectedMessageContactRepository.load(false).single { it.id == SERVICE }
        check(item.label == "客服备注 (客服会话)") { item.label }
        check(item.searchAliases == listOf("客服备注", "客服会话", "fixture_service_alias"))
        check(item.avatarUrl == "fixture-avatar-primary")
        check(item.avatarBackupUrl == "fixture-avatar-backup")
        check(!item.group && !item.official)
        check(item.labels.isEmpty())
    }
    case("ordinary friend group official names and friend labels stay intact") {
        fixture()
        val loaded = SelectedMessageContactRepository.load(false).associateBy { it.id }
        check(loaded.getValue(FRIEND).label == "好友备注 (好友原名)")
        check(loaded.getValue(FRIEND).labels == listOf("工作"))
        check(loaded.getValue(GROUP).group)
        check(loaded.getValue(GROUP).label == "群备注(群原名)")
        check(loaded.getValue(OFFICIAL).official)
        check(loaded.getValue(OFFICIAL).label == "公众号原名")
    }
    case("fresh friends-only never reads customer group or official sources") {
        val api = fixture().apply { customerError = AssertionError("must not request customer source") }
        check(SelectedMessageContactRepository.load(true).ids() == listOf(FRIEND))
        check(api.reads() == listOf(1, 0, 0, 0, 1)) { api.reads() }
        check(HLog.errors.isEmpty())
    }
    case("friends-only derived from all cache excludes customers without reloading") {
        val api = fixture()
        val all = SelectedMessageContactRepository.load(false)
        val reads = api.reads()
        check(SelectedMessageContactRepository.cached(true)?.ids() == listOf(FRIEND))
        check(SelectedMessageContactRepository.load(true).ids() == listOf(FRIEND))
        check(SelectedMessageContactRepository.load(false) === all)
        check(api.reads() == reads)
    }
    case("standalone reused friend cache rejects customer group and official entries") {
        val api = fixture()
        installFriendCache(listOf(
            ContactItem(SERVICE, "客服旧缓存", false),
            ContactItem(GROUP, "群旧缓存", true),
            ContactItem(FRIEND, "好友旧缓存", false),
            ContactItem(OFFICIAL, "公众号旧缓存", false, official = true)
        ))
        check(SelectedMessageContactRepository.cached(true)?.ids() == listOf(FRIEND))
        check(SelectedMessageContactRepository.load(true).ids() == listOf(FRIEND))
        check(api.reads() == listOf(0, 0, 0, 0, 0))
    }
    case("fresh friend cache remains isolated and valid on reuse") {
        val api = fixture()
        check(SelectedMessageContactRepository.load(true).ids() == listOf(FRIEND))
        val reads = api.reads()
        api.friends = listOf(contact(SERVICE, "后来旧源客服"))
        check(SelectedMessageContactRepository.load(true).ids() == listOf(FRIEND))
        check(api.reads() == reads)
        check(SelectedMessageContactRepository.cached(false) == null)
    }
    case("customer API throwable preserves all ordinary recipients and reports failure") {
        val failure = IllegalStateException("fixture customer schema unavailable")
        val api = fixture().apply { customerError = failure }
        val loaded = SelectedMessageContactRepository.load(false)
        check(loaded.ids() == listOf(GROUP, FRIEND, OFFICIAL)) { loaded.ids() }
        check(api.customerReads == 1)
        check(HLog.errors.single().throwable === failure)
        check("客服会话" in HLog.errors.single().message)
    }
    case("empty customer source preserves ordinary recipients without errors") {
        fixture().customerServices = emptyList()
        check(SelectedMessageContactRepository.load(false).ids() == listOf(GROUP, FRIEND, OFFICIAL))
        check(HLog.errors.isEmpty())
    }
    case("blank IDs do not become picker entries") {
        fixture().apply {
            customerServices = listOf(contact("", "空目标")) + customerServices
        }
        check(SelectedMessageContactRepository.load(false).ids() == listOf(SERVICE, GROUP, FRIEND, OFFICIAL))
    }
    case("missing customer profile name falls back to actual talker ID") {
        WeChatApis.contactApi = FixtureContactApi(customerServices = listOf(contact(SERVICE)))
        val item = SelectedMessageContactRepository.load(false).single()
        check(item.id == SERVICE && item.label == SERVICE)
        check(item.searchAliases.isEmpty())
        check(item.avatarUrl.isEmpty() && item.avatarBackupUrl.isEmpty())
    }
    case("unavailable API returns empty before touching any source") {
        val api = fixture().apply { isAvailable = false }
        check(SelectedMessageContactRepository.load(false).isEmpty())
        check(api.reads() == listOf(0, 0, 0, 0, 0))
    }
    case("missing API returns empty without an account boundary") {
        check(SelectedMessageContactRepository.load(false).isEmpty())
        check(HLog.errors.isEmpty())
    }
    case("real classifier rejects other openim names partial and whitespace IDs") {
        check(CustomerServiceContactContract.isCustomerService(SERVICE))
        for (invalid in listOf(null, "", "@kefu.openim", "fixture@openim", FRIEND, GROUP, OFFICIAL,
            " $SERVICE", "$SERVICE ", "$SERVICE.extra", "fixture@KEFU.OPENIM")) {
            check(!CustomerServiceContactContract.isCustomerService(invalid)) { "invalid fixture accepted: $invalid" }
        }
    }
    println("Repository JVM contracts fully executed: $completed cases; skipped=0")
}
