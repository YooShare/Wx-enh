package dev.yoo.hooks.api.message;

import dev.yoo.hooks.api.model.WeChatMessage;
import dev.yoo.hooks.api.model.WeChatQuoteMsg;
import java.util.Arrays;
import java.util.Objects;

/** Synthetic XML only: no user messages, CDN or WeChat runtime. */
public final class QuoteRegression {
    private static int checks;
    private static int failures;
    private static void equal(Object expected, Object actual, String name) {
        checks++;
        if (!Objects.equals(expected, actual)) {
            failures++;
            System.err.println("FAIL " + name);
        }
    }
    private static WeChatMessage message(String body, String source) {
        return new WeChatMessage(99L, 199L, 0x39000031, 0, 0, 1900000000000L,
                "synthetic@chatroom", "synthetic_sender:\n" + body, "", "", "", 0,
                source, "synthetic_self");
    }
    private static String quote(String title, String reference) {
        return "<msg><appmsg><title>" + title + "</title><type>57</type><refermsg>"
                + "<type>3</type><svrid>1234</svrid><fromusr>synthetic@chatroom</fromusr>"
                + "<chatusr>synthetic_sender</chatusr><displayname>合成</displayname>"
                + "<content>" + reference + "</content><createtime>1900000000</createtime>"
                + "</refermsg></appmsg></msg>";
    }
    private static void checkQuote(String xml, String title, String image, String name) {
        WeChatMessage m = message(xml, "");
        equal(true, m.isQuote(), name + " classification");
        equal(false, m.isText(), name + " is not text");
        WeChatQuoteMsg q = m.getQuoteMsg();
        equal(true, q != null, name + " parsed");
        if (q == null) return;
        equal(title, q.getTitle(), name + " current title");
        equal(3, q.getType(), name + " referenced image type");
        equal(1234L, q.getSvrId(), name + " referenced svr id");
        equal(image, q.getContent(), name + " image metadata preserved");
        equal("synthetic_sender", q.getSendTalker(), name + " sender");
        equal("synthetic@chatroom", q.getTalker(), name + " room");
    }
    public static void main(String[] args) {
        String image = "<msg><img md5=\"0123456789abcdef0123456789abcdef\" aeskey=\"synthetic\" "
                + "cdnbigimgurl=\"synthetic-file-id\" length=\"123\"/></msg>";
        String escaped = image.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
        checkQuote(quote("<![CDATA[/gpt synthetic]]>", escaped), "/gpt synthetic", image, "standard");
        checkQuote(quote("<![CDATA[/gpt first\nsecond]]>", escaped), "/gpt first\nsecond", image, "multiline CDATA");
        checkQuote(quote("/gpt <![CDATA[first]]><![CDATA[ second]]>", escaped), "/gpt first second", image, "split CDATA");
        checkQuote(quote("/gpt a &amp; b &#x1F642;", escaped), "/gpt a & b 🙂", image, "entities");
        String nested = "<msg><appmsg><title>not-a-command</title><type>5</type></appmsg></msg>";
        String nestedEscaped = nested.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
        checkQuote(quote("/gpt outer", nestedEscaped), "/gpt outer", nested, "nested fake title");
        String reordered = "<msg><appmsg><refermsg><type>3</type><svrid>1234</svrid>"
                + "<fromusr>synthetic@chatroom</fromusr><chatusr>synthetic_sender</chatusr>"
                + "<title>fake</title><content>" + escaped + "</content></refermsg>"
                + "<title>/gpt outer</title><type>57</type></appmsg></msg>";
        checkQuote(reordered, "/gpt outer", image, "reordered children");
        String unwrapped = quote("/gpt legacy", escaped).replace("<appmsg>", "").replace("</appmsg>", "");
        checkQuote(unwrapped, "/gpt legacy", image, "legacy msg without appmsg wrapper");
        checkQuote(quote("/gpt bare", escaped).replace("<msg>", "").replace("</msg>", ""),
                "/gpt bare", image, "bare appmsg fragment");
        checkQuote("<msg><title>/gpt direct</title><refermsg><type>3</type><svrid>1234</svrid>"
                + "<fromusr>synthetic@chatroom</fromusr><chatusr>synthetic_sender</chatusr><content>"
                + nested + "</content></refermsg></msg>", "/gpt direct", nested,
                "nested appmsg must not replace real container");
        equal(57, message(reordered, "").appMsgType(), "outer app type cannot come from refermsg");
        equal(false, message(reordered, "").isMusic(), "referenced image does not make reply music");
        equal(false, message(reordered, "").isFile(), "referenced type does not make reply file");
        equal("right", WeChatMessage.xmlTag("<![CDATA[<title>wrong</title>]]><title>right</title>", "title"), "CDATA is not markup");
        equal("right", WeChatMessage.xmlTag("<!--<title>wrong</title>--><title>right</title>", "title"), "comment is not markup");
        equal("literal &amp;", WeChatMessage.xmlTag("<title><![CDATA[literal &amp;]]></title>", "title"), "CDATA entities stay literal");
        equal("x<fake>y", WeChatMessage.xmlTag("<title>x<![CDATA[<fake>]]>y</title>", "title"), "mixed CDATA text");
        equal("", WeChatMessage.xmlTag("<!DOCTYPE msg [<!ENTITY x SYSTEM 'file:///synthetic'>]><title>&x;</title>", "title"), "external declaration rejected");
        String at = "<msgsource><atuserlist><![CDATA[synthetic_a,\nsynthetic_self;synthetic_b\tsynthetic_c]]></atuserlist></msgsource>";
        WeChatMessage m = message(quote("/gpt synthetic", escaped), at);
        equal(Arrays.asList("synthetic_a", "synthetic_self", "synthetic_b", "synthetic_c"), m.getAtUserList(), "all whitespace separators and order");
        equal(true, m.isAtMe(), "Bot mention decision");
        equal(false, message("/gpt @synthetic_self", "").isAtMe(), "typed label alone is not metadata");
        equal(WeChatMessage.AtMentionType.AT_ALL,
                WeChatMessage.classifyAtMention("<msgsource><atuserlist>notify@all</atuserlist></msgsource>", "", "synthetic_self"), "all mention unchanged");
        equal(WeChatMessage.AtMentionType.ANNOUNCEMENT_ALL,
                WeChatMessage.classifyAtMention("<msgsource><atuserlist>announcement@all</atuserlist></msgsource>", "", "synthetic_self"), "announcement unchanged");
        System.out.println("Quote and mention XML regression: checks=" + checks + "; failed=" + failures);
        if (failures != 0) throw new AssertionError("Synthetic quote regression failed");
    }
}
