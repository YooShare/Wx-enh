package dev.yoo.hooks.items.script.engine.preprocess;

/** Read-time compatibility for Java source plugins; user files stay byte-for-byte unchanged. */
public final class YooNamespacePreprocess {
    private static final String LEGACY_PACKAGE = "h.Hchat";
    private static final String LEGACY_PRODUCT_PACKAGE = "dev.wxenh";
    private YooNamespacePreprocess() {}

    public static String rewrite(String source) {
        if (source == null) throw new NullPointerException("source");
        StringBuilder out = new StringBuilder(source.length());
        int length = source.length();
        for (int i = 0; i < length;) {
            char ch = source.charAt(i);
            if (ch == '/' && i + 1 < length && source.charAt(i + 1) == '/') {
                int end = source.indexOf('\n', i + 2);
                if (end < 0) end = length;
                out.append(source, i, end); i = end;
            } else if (ch == '/' && i + 1 < length && source.charAt(i + 1) == '*') {
                int end = source.indexOf("*/", i + 2);
                end = end < 0 ? length : end + 2;
                out.append(source, i, end); i = end;
            } else if (ch == '\"' || ch == '\'') {
                int end = i + 1;
                if (ch == '\"' && i + 2 < length && source.startsWith("\"\"\"", i)) {
                    int close = source.indexOf("\"\"\"", i + 3);
                    end = close < 0 ? length : close + 3;
                } else {
                    while (end < length) {
                        char next = source.charAt(end++);
                        if (next == '\\' && end < length) end++;
                        else if (next == ch) break;
                    }
                }
                // Quoted plugin text/data may be user content, so never rewrite string literals.
                out.append(source, i, end); i = end;
            } else if (matchesPackage(source, i, LEGACY_PACKAGE)) {
                out.append("dev.yoo");
                i += LEGACY_PACKAGE.length();
            } else if (matchesPackage(source, i, LEGACY_PRODUCT_PACKAGE)) {
                out.append("dev.yoo");
                i += LEGACY_PRODUCT_PACKAGE.length();
            } else if (Character.isJavaIdentifierStart(ch)) {
                int end = i + 1;
                while (end < length && Character.isJavaIdentifierPart(source.charAt(end))) end++;
                String token = source.substring(i, end);
                if (token.startsWith("__hchat_")) token = "__yoo_" + token.substring(8);
                else if (token.equals("hchatextra")) token = "yooextra";
                else if (token.equals("HchatStorage") || token.equals("HchatMediaDownloader")
                        || token.equals("HchatExtraSettings") || token.equals("HchatExtraFeature")
                        || token.equals("HchatExtraCacheKey") || token.equals("HchatAgentIconDrawable")) {
                    token = "Yoo" + token.substring(5);
                }
                out.append(rewriteProductToken(token)); i = end;
            } else {
                out.append(ch); i++;
            }
        }
        return out.toString();
    }

    private static boolean matchesPackage(String source, int offset, String prefix) {
        int end = offset + prefix.length();
        return source.startsWith(prefix, offset)
                && (offset == 0 || (!Character.isJavaIdentifierPart(source.charAt(offset - 1))
                        && source.charAt(offset - 1) != '.'))
                && (end == source.length() || source.charAt(end) == '.');
    }

    /** Only known module symbols are aliases; unrelated user-defined names are not branded. */
    private static String rewriteProductToken(String token) {
        switch (token) {
            case "WxEnhModule": return "YooModule";
            case "WxEnhHostScope": return "YooHostScope";
            case "WxEnhTheme": return "YooTheme";
            case "WxEnhSettingsHome": return "YooSettingsHome";
            case "WxEnhSettingsTheme": return "YooSettingsTheme";
            case "WxEnhUiOwnerLifecycle": return "YooUiOwnerLifecycle";
            case "WxEnhLocalPluginPolicy": return "YooLocalPluginPolicy";
            case "WxEnhLocalPluginFiles": return "YooLocalPluginFiles";
            case "WxEnhLocalPluginPage": return "YooLocalPluginPage";
            case "WxEnhLocalPluginRoute": return "YooLocalPluginRoute";
            case "WxEnhLocalPluginEditor": return "YooLocalPluginEditor";
            case "WxEnhGlassPageScaffold": return "YooGlassPageScaffold";
            case "WxEnhGlassSwitchRow": return "YooGlassSwitchRow";
            case "WxEnhGlassActionButton": return "YooGlassActionButton";
            case "wxEnhGlassSurface": return "yooGlassSurface";
            case "wxEnhFeatureGroups": return "yooFeatureGroups";
            default: return token;
        }
    }
}
