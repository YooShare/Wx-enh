package dev.yoo.hooks.api.contact;

import dev.yoo.compat.CustomerServiceContactContract;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Lightweight current-folder query; no message bodies, host reflection or persistent cache. */
final class CustomerServiceContactReader {
    private static final String FOLDER = "opencustomerservicemsg";

    interface Query {
        List<Map<String, Object>> read(String sql, String[] args) throws Exception;
    }

    static final class Plan {
        final String sql;
        final String[] args;
        Plan(String sql, String[] args) { this.sql = sql; this.args = args; }
    }

    private CustomerServiceContactReader() {}

    static List<Map<String, Object>> read(Query database) throws Exception {
        Set<String> conversations = columns(database, "rconversation");
        if (!conversations.contains("username") || !conversations.contains("parentref")) {
            // A missing/unsupported folder schema only disables this additional source.
            return Collections.emptyList();
        }
        Plan plan = plan(conversations, columns(database, "OpenIMKefuContact"), columns(database, "rcontact"));
        List<Map<String, Object>> rows = database.read(plan.sql, plan.args);
        Map<String, Map<String, Object>> contacts = new LinkedHashMap<>();
        if (rows != null) for (Map<String, Object> row : rows) {
            Object value = row == null ? null : row.get("username");
            if (!(value instanceof String) || !CustomerServiceContactContract.isCustomerService((String) value)) continue;
            contacts.putIfAbsent((String) value, row);
        }
        return new ArrayList<>(contacts.values());
    }

    static Plan plan(Set<String> conversations, Set<String> profiles, Set<String> contacts) {
        boolean profile = profiles.contains("username");
        boolean contact = contacts.contains("username");
        String profileName = field(profile, profiles, "k", "nickname");
        String contactName = field(contact, contacts, "r", "nickname");
        String nickname = "COALESCE(NULLIF(" + profileName + ",''),NULLIF(" + contactName + ",''),c.username)";
        String sql = "SELECT c.username AS username, " + nickname + " AS nickname, "
                + field(contact, contacts, "r", "alias") + " AS alias, "
                + field(contact, contacts, "r", "conRemark") + " AS conRemark, "
                + field(profile, profiles, "k", "bigHeadImg") + " AS avatarUrl, "
                + field(profile, profiles, "k", "smallHeadImg") + " AS avatarBackupUrl, "
                + "'' AS encryptUsername, 0 AS type FROM rconversation c ";
        if (profile) sql += "LEFT JOIN OpenIMKefuContact k ON k.username=c.username ";
        if (contact) sql += "LEFT JOIN rcontact r ON r.username=c.username ";
        sql += "WHERE c.parentRef=? AND c.username LIKE ? ";
        List<String> order = new ArrayList<>();
        if (conversations.contains("flag")) order.add("c.flag DESC");
        if (conversations.contains("conversationtime")) order.add("c.conversationTime DESC");
        order.add("c.username");
        sql += "ORDER BY " + String.join(", ", order);
        return new Plan(sql, new String[]{FOLDER, "%@kefu.openim"});
    }

    private static String field(boolean joined, Set<String> columns, String table, String name) {
        return joined && columns.contains(name.toLowerCase(java.util.Locale.ROOT))
                ? "COALESCE(" + table + "." + name + ",'')" : "''";
    }

    private static Set<String> columns(Query database, String table) throws Exception {
        Set<String> names = new HashSet<>();
        // Table names are fixed in this class, never interpolated from a selected username.
        List<Map<String, Object>> schema = database.read("PRAGMA table_info(" + table + ")", null);
        if (schema != null) for (Map<String, Object> column : schema) {
            Object name = column.get("name");
            if (name instanceof String) names.add(((String) name).toLowerCase(java.util.Locale.ROOT));
        }
        return names;
    }
}
