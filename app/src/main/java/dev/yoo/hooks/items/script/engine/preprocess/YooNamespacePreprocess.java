package dev.yoo.hooks.items.script.engine.preprocess;

/** Read-time compatibility for Java source plugins; user files stay byte-for-byte unchanged. */
public final class YooNamespacePreprocess {
    private static final String LEGACY_PACKAGE = "h.Hchat";
    private static final String LEGACY_PRODUCT_PACKAGE = "dev.wxenh";
    private static final String[] LEGACY_XPOSED_PACKAGE = {"de", "robv", "android", "xposed"};
    private static final String[] CURRENT_XPOSED_PACKAGE = {"dev", "yoo", "compat", "xposed"};
    private YooNamespacePreprocess() {}

    public static String rewrite(String source) {
        if (source == null) throw new NullPointerException("source");
        StringBuilder out = new StringBuilder(source.length());
        int length = source.length();
        boolean importing = false;
        boolean afterDot = false;
        for (int i = 0; i < length;) {
            char ch = source.charAt(i);
            int xposedEnd;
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
                afterDot = false;
            } else if ((xposedEnd = appendLegacyXposedPackage(source, i, importing, afterDot, out)) > i) {
                i = xposedEnd;
                afterDot = false;
            } else if (matchesPackage(source, i, LEGACY_PACKAGE)) {
                out.append("dev.yoo");
                i += LEGACY_PACKAGE.length();
                afterDot = false;
            } else if (matchesPackage(source, i, LEGACY_PRODUCT_PACKAGE)) {
                out.append("dev.yoo");
                i += LEGACY_PRODUCT_PACKAGE.length();
                afterDot = false;
            } else if (Character.isJavaIdentifierStart(ch)) {
                int end = i + 1;
                while (end < length && Character.isJavaIdentifierPart(source.charAt(end))) end++;
                String token = source.substring(i, end);
                if (token.equals("import")) importing = true;
                if (token.startsWith("__hchat_")) token = "__yoo_" + token.substring(8);
                else if (token.equals("hchatextra")) token = "yooextra";
                else if (token.equals("HchatStorage") || token.equals("HchatMediaDownloader")
                        || token.equals("HchatExtraSettings") || token.equals("HchatExtraFeature")
                        || token.equals("HchatExtraCacheKey") || token.equals("HchatAgentIconDrawable")) {
                    token = "Yoo" + token.substring(5);
                }
                out.append(rewriteProductToken(token)); i = end;
                afterDot = false;
            } else {
                if (ch == ';') importing = false;
                if (!Character.isWhitespace(ch)) afterDot = ch == '.';
                out.append(ch); i++;
            }
        }
        return out.toString();
    }

    /**
     * Alias only classic owners for which the module has an API102 facade. The
     * package segments have the same arity, so whitespace/comments between them
     * can be copied verbatim rather than rewriting or deleting plugin comments.
     */
    private static int appendLegacyXposedPackage(
            String source, int offset, boolean importing, boolean afterDot, StringBuilder out) {
        if (afterDot || source.charAt(offset) != 'd'
                || offset > 0 && (Character.isJavaIdentifierPart(source.charAt(offset - 1))
                || source.charAt(offset - 1) == '.')) return offset;
        int[] starts = new int[LEGACY_XPOSED_PACKAGE.length];
        int[] ends = new int[LEGACY_XPOSED_PACKAGE.length];
        int cursor = offset;
        for (int part = 0; part < LEGACY_XPOSED_PACKAGE.length; part++) {
            starts[part] = cursor;
            int end = identifierEnd(source, cursor);
            if (!source.substring(cursor, end).equals(LEGACY_XPOSED_PACKAGE[part])) return offset;
            ends[part] = end;
            if (part + 1 < LEGACY_XPOSED_PACKAGE.length) {
                cursor = qualifiedPartStart(source, end);
                if (cursor < 0) return offset;
            }
        }
        int ownerStart = qualifiedPartStart(source, ends[ends.length - 1]);
        if (ownerStart < 0) return offset;
        boolean known;
        if (isWildcardImport(source, ownerStart, importing)) {
            known = true;
        } else {
            int ownerEnd = identifierEnd(source, ownerStart);
            String owner = source.substring(ownerStart, ownerEnd);
            switch (owner) {
                case "XC_MethodHook":
                case "XC_MethodReplacement":
                case "XposedBridge":
                case "XposedHelpers":
                    known = true;
                    break;
                case "callbacks":
                    int callbackStart = qualifiedPartStart(source, ownerEnd);
                    known = callbackStart >= 0
                            && (isWildcardImport(source, callbackStart, importing)
                            || source.substring(callbackStart, identifierEnd(source, callbackStart))
                            .equals("XCallback"));
                    break;
                default:
                    known = false;
            }
        }
        if (!known) return offset;
        for (int part = 0; part < starts.length; part++) {
            if (part > 0) out.append(source, ends[part - 1], starts[part]);
            out.append(CURRENT_XPOSED_PACKAGE[part]);
        }
        return ends[ends.length - 1];
    }

    private static int identifierEnd(String source, int start) {
        if (start >= source.length() || !Character.isJavaIdentifierStart(source.charAt(start))) return start;
        int end = start + 1;
        while (end < source.length() && Character.isJavaIdentifierPart(source.charAt(end))) end++;
        return end;
    }

    /** Return the next identifier/star position only after an actual dot token. */
    private static int qualifiedPartStart(String source, int afterPart) {
        int dot = skipTrivia(source, afterPart);
        if (dot >= source.length() || source.charAt(dot) != '.') return -1;
        int next = skipTrivia(source, dot + 1);
        return next < source.length() ? next : -1;
    }

    private static boolean isWildcardImport(String source, int start, boolean importing) {
        if (!importing || start >= source.length() || source.charAt(start) != '*') return false;
        int end = skipTrivia(source, start + 1);
        return end < source.length() && source.charAt(end) == ';';
    }

    private static int skipTrivia(String source, int start) {
        int cursor = start;
        while (cursor < source.length()) {
            char ch = source.charAt(cursor);
            if (Character.isWhitespace(ch)) {
                cursor++;
            } else if (ch == '/' && cursor + 1 < source.length() && source.charAt(cursor + 1) == '/') {
                int end = source.indexOf('\n', cursor + 2);
                cursor = end < 0 ? source.length() : end + 1;
            } else if (ch == '/' && cursor + 1 < source.length() && source.charAt(cursor + 1) == '*') {
                int end = source.indexOf("*/", cursor + 2);
                cursor = end < 0 ? source.length() : end + 2;
            } else {
                break;
            }
        }
        return cursor;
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
