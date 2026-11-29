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
    @Test public void productNamespaceImports() {
        assertEquals("import dev.yoo.product.*; import static dev.yoo.product.FeatureCatalog.*;",
                rewrite("import dev.wxenh.product.*; import static dev.wxenh.product.FeatureCatalog.*;"));
    }
    @Test public void qualifiedProductReferences() {
        assertEquals("dev.yoo.feature.music.QQMusicClient c; dev.yoo.ui.FeatureUiPolicy.hasDetails(id);",
                rewrite("dev.wxenh.feature.music.QQMusicClient c; dev.wxenh.ui.FeatureUiPolicy.hasDetails(id);"));
    }
    @Test public void formerYooProductTypeNames() {
        assertEquals("import dev.yoo.YooHostScope; dev.yoo.hooks.items.script.YooLocalPluginFiles.readSource(c,id);",
                rewrite("import dev.yoo.WxEnhHostScope; dev.yoo.hooks.items.script.WxEnhLocalPluginFiles.readSource(c,id);"));
    }
    @Test public void lowerCamelGlassExtensionName() {
        assertEquals("Modifier.yooGlassSurface()", rewrite("Modifier.wxEnhGlassSurface()"));
    }
    @Test public void exactProductSymbols() {
        String old = "WxEnhModule WxEnhHostScope WxEnhTheme WxEnhSettingsHome WxEnhSettingsTheme "
                + "WxEnhUiOwnerLifecycle WxEnhLocalPluginPolicy WxEnhLocalPluginFiles WxEnhLocalPluginPage "
                + "WxEnhLocalPluginRoute WxEnhLocalPluginEditor WxEnhGlassPageScaffold WxEnhGlassSwitchRow "
                + "WxEnhGlassActionButton wxEnhFeatureGroups";
        String current = "YooModule YooHostScope YooTheme YooSettingsHome YooSettingsTheme "
                + "YooUiOwnerLifecycle YooLocalPluginPolicy YooLocalPluginFiles YooLocalPluginPage "
                + "YooLocalPluginRoute YooLocalPluginEditor YooGlassPageScaffold YooGlassSwitchRow "
                + "YooGlassActionButton yooFeatureGroups";
        assertEquals(current, rewrite(old));
    }
    @Test public void unrelatedProductIdentifiersStayOriginal() {
        String text = "other.dev.wxenh.Type; mydev.wxenh.Type; dev.wxenhance.Type; "
                + "dev.wxenh_extra.Type; WxEnhUserPlugin WxEnhModuleExtra MyWxEnhModule;";
        assertEquals(text, rewrite(text));
    }
    @Test public void productUserTextCommentsAndReflectionStayOriginal() {
        String text = "// dev.wxenh.runtime.WxEnhModule\r\n"
                + "/* WxEnhTheme dev.wxenh.ui */\r\n"
                + "Class.forName(\"dev.wxenh.runtime.WxEnhModule\"); "
                + "String user=\"WxEnhLocalPluginFiles\"; char c='W';";
        assertEquals(text, rewrite(text));
    }
    @Test public void productTextBlocksStayOriginal() {
        String text = "String s=\"\"\"\ndev.wxenh.ui.WxEnhTheme\n\"\"\"; import dev.wxenh.runtime.WxEnhModule;";
        assertEquals("String s=\"\"\"\ndev.wxenh.ui.WxEnhTheme\n\"\"\"; import dev.yoo.runtime.YooModule;", rewrite(text));
    }
    @Test public void mixedNamespacesRemainIdempotentAndKeepLines() {
        String source = "import h.Hchat.preferences.HchatStorage;\r\n"
                + "import dev.wxenh.runtime.WxEnhModule;\r\n"
                + "import dev.yoo.WxEnhHostScope;\r\nString user=\"Hchat/Wx-enh/Yoo\";\r\n";
        String once = rewrite(source);
        assertEquals(once, rewrite(once));
        assertEquals(source.chars().filter(c -> c == '\n').count(), once.chars().filter(c -> c == '\n').count());
        assertEquals(source.chars().filter(c -> c == '\r').count(), once.chars().filter(c -> c == '\r').count());
        assertTrue(once.contains("import dev.yoo.runtime.YooModule;"));
        assertTrue(once.contains("\"Hchat/Wx-enh/Yoo\""));
    }
}
