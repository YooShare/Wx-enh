package grouplist

import dev.yoo.hooks.api.contact.WeChatChatroomApi
import dev.yoo.hooks.api.contact.WeChatContactApi
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.api.model.WeChatContact
import dev.yoo.hooks.api.runtime.WeChatDatabaseApi
import me.hd.wauxv.data.bean.info.GroupInfo

private fun contact(id: String, nickname: String = "name-$id", remark: String = "remark-$id") =
    WeChatContact(id, nickname, "alias-$id", remark, "avatar", "backup", "encrypted", "province", "city", 2, 1)

private fun row(id: String, owner: String = "owner-$id", members: String = "member-a;member-b", raw: String = "a;b") =
    linkedMapOf<String, Any>("chatroomname" to id, "memberlist" to members, "displayname" to raw, "roomowner" to owner)

private class Fixture(count: Int = 0) {
    val db = WeChatDatabaseApi()
    val contacts = WeChatContactApi()
    val errors = mutableListOf<String>()
    val api = WeChatChatroomApi(db, contacts) { errors.add(it) }
    val bridge = GroupListBridgeUnderTest()
    init {
        repeat(count) { index ->
            // Neither SQL row order nor lexical room order is the requested output order.
            val id = "fixture-${count - index}@chatroom"
            contacts.groups.add(contact(id))
            db.rows[id] = arrayListOf(row(id))
        }
        bind()
    }
    fun bind() {
        WeChatApis.contacts = contacts
        WeChatApis.chatrooms = api
    }
}

private fun assertCalls(f: Fixture, ids: List<String>, scans: Int = 1) {
    val unique = ids.distinct()
    val expected = (unique.size + 199) / 200
    check(f.contacts.groupReads == scans) { "Expected $scans contact scan(s), got ${f.contacts.groupReads}" }
    check(f.contacts.displayNameReads == 0) { "Per-group display-name reads returned" }
    check(f.db.scalarReads == 0) { "Per-group scalar SQL returned" }
    check(f.db.sql.size == expected) { "Expected $expected room batches, got ${f.db.sql.size}" }
    check(f.db.binds.flatten() == unique) { "Bind IDs were reordered, duplicated or expanded" }
    f.db.sql.forEachIndexed { index, sql ->
        val bind = f.db.binds[index]
        check(bind.size in 1..200) { "Unbounded SQL batch" }
        val expectedSql = "SELECT chatroomname, memberlist, displayname, roomowner " +
            "FROM chatroom WHERE chatroomname IN (" + List(bind.size) { "?" }.joinToString(",") + ")"
        check(sql == expectedSql) { "SQL projection/parameterization changed: $sql" }
        check(bind.none { sql.contains(it) }) { "An ID was interpolated into SQL" }
    }
}

fun main() {
    var passed = 0
    fun test(name: String, action: () -> Unit) {
        action()
        passed++
        println("PASS: $name")
    }

    test("no-arg batches 0/1/199/200/201/1000 groups with one contact scan") {
        for (count in listOf(0, 1, 199, 200, 201, 1000)) {
            val f = Fixture(count)
            val rooms = f.api.getChatrooms()
            check(rooms.map { it.chatroomId } == f.contacts.groups.map { it.wxId })
            check(rooms.all { it.owner == "owner-${it.chatroomId}" && it.memberIds == listOf("member-a", "member-b") })
            assertCalls(f, f.contacts.groups.map { it.wxId })
        }
    }

    test("caller snapshot avoids every additional contact scan") {
        val f = Fixture(1000)
        val snapshot = f.contacts.groups.toList()
        val rooms = f.api.getChatrooms(snapshot)
        check(rooms.size == 1000)
        check(rooms.map { it.chatroomId } == snapshot.map { it.wxId })
        assertCalls(f, snapshot.map { it.wxId }, scans = 0)
    }

    test("real GroupInfo class, field values, order, owner, members and remarks survive") {
        val f = Fixture(3)
        val first = f.contacts.groups[0].wxId
        f.db.rows[first] = arrayListOf(row(first, " owner as stored ", "member-a;;member-b;member-a;", "raw names\u0000unchanged"))
        val infos = f.bridge.getGroupList()
        check(infos.map { it.roomId } == f.contacts.groups.map { it.wxId })
        val info: GroupInfo = infos[0]
        check(info.javaClass.name == "me.hd.wauxv.data.bean.info.GroupInfo")
        check(info.name == "name-$first" && info.nickname == "name-$first")
        check(info.remarkName == "remark-$first" && info.displayName == "remark-$first (name-$first)")
        check(info.owner == " owner as stored ")
        check(info.memberList == listOf("member-a", "member-b", "member-a"))
        check(info.memberCount == 3 && info.memberCount() == 3)
        check(info.rawDisplayNames == "raw names\u0000unchanged")
        assertCalls(f, f.contacts.groups.map { it.wxId })
    }

    test("Map exit preserves exact keys, value types, values and group order") {
        val f = Fixture(201)
        val maps = f.bridge.getGroupListInfo()
        val keys = listOf("roomId", "name", "nickname", "remarkName", "displayName", "owner", "memberCount", "memberList", "rawDisplayNames")
        check(maps.map { it["roomId"] } == f.contacts.groups.map { it.wxId })
        maps.forEach { map ->
            val id = map["roomId"] as String
            check(map is LinkedHashMap<*, *> && map.keys.toList() == keys)
            check(map["name"] == "name-$id" && map["nickname"] == "name-$id")
            check(map["remarkName"] == "remark-$id" && map["displayName"] == "remark-$id (name-$id)")
            check(map["owner"] == "owner-$id" && map["memberCount"] is Int && map["memberCount"] == 2)
            check(map["memberList"] == listOf("member-a", "member-b") && map["rawDisplayNames"] == "a;b")
        }
        assertCalls(f, f.contacts.groups.map { it.wxId })
    }

    test("empty and whitespace names retain old nonempty rules; missing rooms fall back") {
        val f = Fixture()
        val empty = contact("empty@chatroom", "", "Only remark")
        val space = contact("space@chatroom", "  ", "Space remark")
        val missing = contact("missing@im.chatroom", "Missing room name", "Missing remark")
        f.contacts.groups.addAll(listOf(empty, space, missing))
        f.db.rows[empty.wxId] = arrayListOf(row(empty.wxId))
        f.db.rows[space.wxId] = arrayListOf(row(space.wxId))
        val infos = f.bridge.getGroupList()
        check(infos[0].name == empty.wxId && infos[0].nickname == empty.wxId)
        check(infos[0].displayName == "Only remark (${empty.wxId})")
        check(infos[1].name == "  " && infos[1].displayName == "Space remark (  )")
        check(infos[2].name == "Missing room name" && infos[2].remarkName == "Missing remark")
        check(infos[2].owner == "" && infos[2].memberList.isEmpty() && infos[2].rawDisplayNames == "")
        assertCalls(f, listOf(empty.wxId, space.wxId, missing.wxId))
        val mapFixture = Fixture()
        mapFixture.contacts.groups.add(space)
        mapFixture.db.rows[space.wxId] = arrayListOf(row(space.wxId))
        check(mapFixture.bridge.getGroupListInfo().single()["displayName"] == "Space remark")
    }

    test("null/non-group contacts fail closed; repeated IDs query once but retain output duplicates") {
        val f = Fixture()
        val valid = contact("valid@chatroom")
        val enterprise = contact("enterprise@im.chatroom")
        val snapshot = listOf(null, contact(""), contact("ordinary-friend"), valid, enterprise, valid, contact("gh_fixture"))
        f.db.rows[valid.wxId] = arrayListOf(row(valid.wxId))
        f.db.rows[enterprise.wxId] = arrayListOf(row(enterprise.wxId))
        val rooms = f.api.getChatrooms(snapshot)
        check(rooms.map { it.chatroomId } == listOf(valid.wxId, enterprise.wxId, valid.wxId))
        check(snapshot[0] == null && snapshot.size == 7)
        assertCalls(f, listOf(valid.wxId, enterprise.wxId), scans = 0)
    }

    test("duplicate SQL rows use first; unknown and cross-batch rows never replace a room") {
        val f = Fixture(201)
        val id = f.contacts.groups[0].wxId
        val later = f.contacts.groups[200].wxId
        f.db.rows[id] = arrayListOf(row(id, "first-owner"), row(id, "second-owner"))
        f.db.injected.add(row("not-requested@chatroom", "injected-owner"))
        f.db.injected.add(row(later, "wrong-batch-owner"))
        f.db.injected.add(linkedMapOf<String, Any>("roomowner" to "missing-id"))
        val rooms = f.api.getChatrooms()
        check(rooms.size == 201 && rooms.first().owner == "first-owner")
        check(rooms.last().owner == "owner-$later")
        assertCalls(f, f.contacts.groups.map { it.wxId })
    }

    test("failed or empty SQL batches use old fallback and never issue per-room retries") {
        val f = Fixture(401)
        f.db.throwBatch = 1
        val rooms = f.api.getChatrooms()
        rooms.forEachIndexed { index, room ->
            check(room.name == "name-${room.chatroomId}")
            if (index in 200..399) check(room.owner == "" && room.memberIds.isEmpty() && room.rawDisplayNames == "")
            else check(room.owner == "owner-${room.chatroomId}")
        }
        check(f.errors.size == 1)
        assertCalls(f, f.contacts.groups.map { it.wxId })
        val empty = Fixture(201)
        empty.db.emptyBatch = 0
        val fallback = empty.api.getChatrooms()
        check(fallback.take(200).all { it.owner == "" && it.memberIds.isEmpty() })
        check(fallback.last().owner.isNotEmpty() && empty.errors.isEmpty())
        assertCalls(empty, empty.contacts.groups.map { it.wxId })
    }

    test("fresh account snapshots replace prior results without mutating source or old DTOs") {
        val a = Fixture(1)
        val reusedBridge = a.bridge
        val old = reusedBridge.getGroupList().single()
        val aRows = a.db.rows.mapValues { (_, rows) -> rows.map { it.toMap() } }
        val b = Fixture()
        val sameId = old.roomId
        b.contacts.groups.add(contact(sameId, "account-b-name", "account-b-remark"))
        b.db.rows[sameId] = arrayListOf(row(sameId, "account-b-owner", "account-b-member", "account-b-raw"))
        val fresh = reusedBridge.getGroupList().single()
        check(fresh.name == "account-b-name" && fresh.owner == "account-b-owner")
        check(fresh.remarkName == "account-b-remark" && fresh.memberList == listOf("account-b-member"))
        check(old.name == "name-$sameId" && old.owner == "owner-$sameId")
        check(old.memberList == listOf("member-a", "member-b") && a.db.rows == aRows)
        assertCalls(a, listOf(sameId))
        assertCalls(b, listOf(sameId))
        b.db.rows[sameId] = arrayListOf(row(sameId, "new-owner", "new-member", "new-raw"))
        check(reusedBridge.getGroupListInfo().single()["owner"] == "new-owner")
        check(b.contacts.groupReads == 2 && b.db.sql.size == 2)
    }

    test("unavailable APIs and empty snapshots never broaden candidate queries") {
        val f = Fixture()
        check(f.api.getChatrooms(null).isEmpty())
        check(f.api.getChatrooms(emptyList()).isEmpty())
        val unknown = WeChatChatroomApi(f.db, null, null)
        check(unknown.getChatrooms().isEmpty())
        check(unknown.getChatrooms(listOf(contact("unknown@chatroom"))).isEmpty())
        WeChatApis.contacts = null
        check(f.bridge.getGroupList().isEmpty())
        WeChatApis.contacts = f.contacts
        WeChatApis.chatrooms = null
        check(f.bridge.getGroupListInfo().isEmpty())
        assertCalls(f, emptyList())
        val unavailable = WeChatChatroomApi(null, f.contacts, null)
        val fallback = unavailable.getChatrooms(listOf(contact("valid@chatroom"))).single()
        check(fallback.owner == "" && fallback.memberIds.isEmpty())
    }

    test("returned real GroupInfo member lists stay read-only and detached from later calls") {
        val f = Fixture(1)
        val first = f.bridge.getGroupList().single()
        var rejected = false
        try { (first.memberList as MutableList<String>).add("not-allowed") }
        catch (_: UnsupportedOperationException) { rejected = true }
        check(rejected && first.memberList == listOf("member-a", "member-b"))
        f.db.rows[first.roomId] = arrayListOf(row(first.roomId, members = "new-member"))
        val next = f.bridge.getGroupList().single()
        check(next.memberList == listOf("new-member") && first.memberList == listOf("member-a", "member-b"))
        check(f.db.sql.size == 2 && f.contacts.groupReads == 2)
    }

    check(passed == 11)
    println("PASS: all 11 group-list contracts; G=1000 => 1 contact scan + 5 bounded room queries, 0 per-room name reads")
}
