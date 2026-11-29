package dev.yoo.hooks.items.script.engine.preprocess;

import org.junit.Test;
import static org.junit.Assert.*;

public final class YooNamespacePreprocessTest {
    private String rewrite(String source) { return YooNamespacePreprocess.rewrite(source); }
    @Test public void directMessageImport() {
        assertEquals("import dev.yoo.hooks.api.model.WeChatMessage;", rewrite("import h.Hchat.hooks.api.model.WeChatMessage;"));
    }
    @Test public void wildcardAndStaticImports() {
        assertEquals("import dev.yoo.hooks.api.model.*; import static dev.yoo.hooks.api.core.WeChatApis.*;",
                rewrite("import h.Hchat.hooks.api.model.*; import static h.Hchat.hooks.api.core.WeChatApis.*;"));
    }
    @Test public void typedCallbacks() {
        assertEquals("void onHandleMsg(dev.yoo.hooks.api.model.WeChatMessage msg) {}",
                rewrite("void onHandleMsg(h.Hchat.hooks.api.model.WeChatMessage msg) {}"));
    }
    @Test public void newNamespaceIsUnchanged() {
        String text = "import dev.yoo.hooks.api.model.WeChatMessage;";
        assertEquals(text, rewrite(text));
    }
    @Test public void idempotent() {
        String once = rewrite("import h.Hchat.preferences.HchatStorage;");
        assertEquals(once, rewrite(once));
    }
    @Test public void stringsAndCharactersStayOriginal() {
        String text = "String s=\"h.Hchat.hooks.api.model.WeChatMessage\"; char c='h';";
        assertEquals(text, rewrite(text));
        assertEquals("Class.forName(\"h.Hchat.hooks.api.model.WeChatMessage\");",
                rewrite("Class.forName(\"h.Hchat.hooks.api.model.WeChatMessage\");"));
        assertEquals("String s=\"h.Hchat data in user text\";",
                rewrite("String s=\"h.Hchat data in user text\";"));
    }
    @Test public void escapedQuotesStayOriginal() {
        String text = "String s=\"\\\"h.Hchat.Test\\\"\"; import h.Hchat.Test;";
        assertEquals("String s=\"\\\"h.Hchat.Test\\\"\"; import dev.yoo.Test;", rewrite(text));
    }
    @Test public void lineCommentsStayOriginal() {
        assertEquals("// h.Hchat.Test\nimport dev.yoo.Test;", rewrite("// h.Hchat.Test\nimport h.Hchat.Test;"));
    }
    @Test public void blockCommentsStayOriginal() {
        assertEquals("/* h.Hchat.Test */ dev.yoo.Test t;", rewrite("/* h.Hchat.Test */ h.Hchat.Test t;"));
    }
    @Test public void unrelatedIdentifiersStayOriginal() {
        String text = "other.h.Hchat.Test; h.Hchatty.Test; myh.Hchat.Test;";
        assertEquals(text, rewrite(text));
    }
    @Test public void renamedStorageAndExtraTypeNames() {
        assertEquals("import dev.yoo.preferences.YooStorage; YooStorage.preferences(c,n); dev.yoo.hooks.items.yooextra.YooExtraSettings.KEY;", 
                rewrite("import h.Hchat.preferences.HchatStorage; HchatStorage.preferences(c,n); h.Hchat.hooks.items.hchatextra.HchatExtraSettings.KEY;"));
    }
    @Test public void privateInterpreterTokens() {
        assertEquals("__yoo_runtime.eval(__yoo_interpreter);", rewrite("__hchat_runtime.eval(__hchat_interpreter);"));
    }
    @Test public void lineCountAndUserValuesStayOriginal() {
        String source = "// Hchat\nimport h.Hchat.Test;\nString s=\"Hchat/脚本插件\";\n";
        String result = rewrite(source);
        assertEquals(source.chars().filter(c -> c == '\n').count(), result.chars().filter(c -> c == '\n').count());
        assertTrue(result.contains("\"Hchat/脚本插件\""));
    }
    @Test public void textBlocksAndEmptySource() {
        String text = "String s=\"\"\"\nh.Hchat.Test\n\"\"\"; import h.Hchat.Test;";
        assertEquals("String s=\"\"\"\nh.Hchat.Test\n\"\"\"; import dev.yoo.Test;", rewrite(text));
        assertEquals("", rewrite(""));
    }
}
