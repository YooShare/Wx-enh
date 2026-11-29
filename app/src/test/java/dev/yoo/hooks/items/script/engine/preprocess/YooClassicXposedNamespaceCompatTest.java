package dev.yoo.hooks.items.script.engine.preprocess;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

/** Source-token contracts only; does not execute plugins, ART, JNI or real hooks. */
public final class YooClassicXposedNamespaceCompatTest {
    private static final String OLD = "de.robv.android.xposed";
    private static final String CURRENT = "dev.yoo.compat.xposed";

    private static String rewrite(String source) { return YooNamespacePreprocess.rewrite(source); }
    private static void unchanged(String source) { assertEquals(source, rewrite(source)); }

    @Test public void explicitCoreClassImportsUseExistingFacadeOwners() {
        for (String owner : new String[] {"XC_MethodHook", "XposedBridge", "XposedHelpers"}) {
            assertEquals("import " + CURRENT + "." + owner + ";",
                    rewrite("import " + OLD + "." + owner + ";"));
        }
    }

    @Test public void hookParamAndUnhookNestedTypesAreMapped() {
        String old = "import " + OLD + ".XC_MethodHook.MethodHookParam; "
                + OLD + ".XC_MethodHook.Unhook handle;";
        String current = "import " + CURRENT + ".XC_MethodHook.MethodHookParam; "
                + CURRENT + ".XC_MethodHook.Unhook handle;";
        assertEquals(current, rewrite(old));
    }

    @Test public void replacementOwnerIsMapped() {
        assertEquals("new " + CURRENT + ".XC_MethodReplacement() {};",
                rewrite("new " + OLD + ".XC_MethodReplacement() {};"));
    }

    @Test public void callbackOwnerAndItsNestedParamAreMapped() {
        String old = "import " + OLD + ".callbacks.XCallback; "
                + OLD + ".callbacks.XCallback.Param p;";
        String current = "import " + CURRENT + ".callbacks.XCallback; "
                + CURRENT + ".callbacks.XCallback.Param p;";
        assertEquals(current, rewrite(old));
    }

    @Test public void exactCoreWildcardImportIsMapped() {
        assertEquals("import " + CURRENT + ".*;", rewrite("import " + OLD + ".*;"));
    }

    @Test public void exactCallbacksWildcardImportIsMapped() {
        assertEquals("import " + CURRENT + ".callbacks.*;",
                rewrite("import " + OLD + ".callbacks.*;"));
    }

    @Test public void staticImportsKeepMemberAndNestedSuffixes() {
        String old = "import static " + OLD + ".XposedBridge.log;\n"
                + "import static " + OLD + ".XposedHelpers.*;\n"
                + "import static " + OLD + ".callbacks.XCallback.PRIORITY_DEFAULT;";
        String current = "import static " + CURRENT + ".XposedBridge.log;\n"
                + "import static " + CURRENT + ".XposedHelpers.*;\n"
                + "import static " + CURRENT + ".callbacks.XCallback.PRIORITY_DEFAULT;";
        assertEquals(current, rewrite(old));
    }

    @Test public void qualifiedCallsAndAnonymousHookTypesAreMapped() {
        String old = OLD + ".XposedBridge.log(\"test\"); "
                + "new " + OLD + ".XC_MethodHook() { void afterHookedMethod("
                + OLD + ".XC_MethodHook.MethodHookParam p) {} };";
        String current = CURRENT + ".XposedBridge.log(\"test\"); "
                + "new " + CURRENT + ".XC_MethodHook() { void afterHookedMethod("
                + CURRENT + ".XC_MethodHook.MethodHookParam p) {} };";
        assertEquals(current, rewrite(old));
    }

    @Test public void whitespaceBetweenQualifiedTokensIsPreserved() {
        String old = "import de \t. robv\n. android \r\n. xposed . XC_MethodHook;";
        String current = "import dev \t. yoo\n. compat \r\n. xposed . XC_MethodHook;";
        assertEquals(current, rewrite(old));
    }

    @Test public void commentsBetweenQualifiedTokensAreCopiedVerbatim() {
        String old = "import de/* de.robv.android.xposed */.robv."
                + "/* keep user comment */android.xposed/* owner */.XC_MethodHook;";
        String current = "import dev/* de.robv.android.xposed */.yoo."
                + "/* keep user comment */compat.xposed/* owner */.XC_MethodHook;";
        assertEquals(current, rewrite(old));
    }

    @Test public void lineCommentsAndCrLfBetweenSegmentsArePreserved() {
        String old = "import de // de.robv.android.xposed.XposedBridge\r\n"
                + ".robv .android // another comment\n.xposed.callbacks . XCallback;";
        String current = "import dev // de.robv.android.xposed.XposedBridge\r\n"
                + ".yoo .compat // another comment\n.xposed.callbacks . XCallback;";
        assertEquals(current, rewrite(old));
    }

    @Test public void ordinaryStringsAndReflectionNamesStayOriginal() {
        unchanged("String value=\"" + OLD + ".XposedBridge\"; "
                + "Class.forName(\"" + OLD + ".XC_MethodHook$Unhook\"); "
                + "findClass(\"h.Hchat.hooks.api.core.WeChatApis\");");
    }

    @Test public void escapedQuotesAndBackslashesDoNotExposeStringContents() {
        String literal = "String text=\"\\\"" + OLD + ".XC_MethodHook\\\"\\\\path\"; ";
        assertEquals(literal + "import " + CURRENT + ".XposedHelpers;",
                rewrite(literal + "import " + OLD + ".XposedHelpers;"));
    }

    @Test public void multilineTextBlockRemainsOriginal() {
        String literal = "String data=\"\"\"\nimport " + OLD + ".*;\n" + OLD
                + ".callbacks.XCallback\n\"\"\"; ";
        assertEquals(literal + CURRENT + ".XposedBridge.class;",
                rewrite(literal + OLD + ".XposedBridge.class;"));
    }

    @Test public void fullCommentsIncludingImportWordsStayOriginal() {
        unchanged("// import " + OLD + ".*;\n/* " + OLD
                + ".XC_MethodHook; import " + OLD + ".callbacks.*; */");
    }

    @Test public void characterLiteralsRemainOriginal() {
        String chars = "char dot='.'; char escaped='\\\''; char slash='\\\\'; ";
        assertEquals(chars + "import " + CURRENT + ".*;",
                rewrite(chars + "import " + OLD + ".*;"));
    }

    @Test public void unknownClassicOwnersAreNotAliased() {
        for (String owner : new String[] {"IXposedHookLoadPackage", "XposedInit", "XposedHelpersExtra",
                "XC_MethodHookExtra", "XC_LayoutInflated", "HostPackage"}) {
            unchanged("import " + OLD + "." + owner + ";");
            unchanged(OLD + "." + owner + ".member;");
        }
    }

    @Test public void unknownCallbackOwnersAndPackagesAreNotAliased() {
        unchanged("import " + OLD + ".callbacks.XC_LoadPackage; "
                + OLD + ".callbacks.XCallbackExtra a; "
                + OLD + ".callback.XCallback b; "
                + OLD + ".other.*;");
    }

    @Test public void packageAndIdentifierLookalikesStayOriginal() {
        unchanged("myde.robv.android.xposed.XposedHelpers; "
                + "other.de.robv.android.xposed.XposedHelpers; "
                + "other . de.robv.android.xposed.XposedHelpers; "
                + "other . /* keep */ de.robv.android.xposed.XposedHelpers; "
                + "de.robv.android.xposedextra.XposedHelpers; "
                + "de.robv.android.extra.xposed.XposedHelpers; "
                + "$de.robv.android.xposed.XposedHelpers;");
    }

    @Test public void wildcardIsMappedOnlyInExactTerminatedImport() {
        unchanged(OLD + ".*; " + OLD + ".callbacks.*;");
        unchanged("import " + OLD + ".*.Unknown; import " + OLD + ".callbacks.*.Unknown;");
        unchanged("import " + OLD + ".* suffix; import " + OLD + ".callbacks.* suffix;");
        unchanged("import " + OLD + ".* ");
    }

    @Test public void mixedImportsAreIdempotentAndKeepLineEndings() {
        String source = "import " + OLD + ".XC_MethodHook;\r\nimport h.Hchat.hooks.api.core.WeChatApis;\r\n"
                + "import dev.wxenh.runtime.WxEnhModule;\r\nimport " + OLD + ".callbacks.*;\r\n";
        String once = rewrite(source);
        assertEquals(once, rewrite(once));
        assertEquals(source.chars().filter(c -> c == '\n').count(), once.chars().filter(c -> c == '\n').count());
        assertEquals(source.chars().filter(c -> c == '\r').count(), once.chars().filter(c -> c == '\r').count());
    }

    @Test public void currentOwnersAndImportStateAfterSemicolonAreStable() {
        unchanged("import " + CURRENT + ".*; import " + CURRENT + ".callbacks.XCallback; "
                + OLD + ".*; " + OLD + ".callbacks.*;");
        unchanged("import java.io.File; " + OLD + ".*;");
    }

    @Test public void existingLegacyNameAndHiddenVariableMappingsStillApply() {
        assertEquals("import dev.yoo.preferences.YooStorage; __yoo_runtime.eval(__yoo_interpreter); "
                        + "import " + CURRENT + ".XposedBridge;",
                rewrite("import h.Hchat.preferences.HchatStorage; __hchat_runtime.eval(__hchat_interpreter); "
                        + "import " + OLD + ".XposedBridge;"));
    }

    @Test public void emptyAndTruncatedQualifiedNamesAreSafe() {
        unchanged("");
        for (String suffix : new String[] {"", ".", ".callbacks", ".callbacks.", ".Unknown", ".XC_MethodHookExtra"}) {
            unchanged(OLD + suffix);
        }
        unchanged("de/* never closed");
        unchanged("de.robv.android.xposed./* never closed");
        unchanged("import de.robv.android.xposed.callbacks./* never closed");
    }
}
