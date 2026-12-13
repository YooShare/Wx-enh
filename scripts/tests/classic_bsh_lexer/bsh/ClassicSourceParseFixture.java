package bsh;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

/** External source contents reach only Parser and production preprocessors. */
public final class ClassicSourceParseFixture {
    private static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static int parse(String source) throws Exception {
        Parser parser = new Parser(new StringReader(source));
        int nodes = 0;
        while (!parser.Line()) { parser.popNode(); nodes++; }
        return nodes;
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) throw new IllegalArgumentException("Source paths required");
        System.out.println("SAFETY external sources: parse to EOF only; no Interpreter/eval, initialization, config or data");
        for (String argument : args) {
            Path path = Path.of(argument);
            byte[] before = Files.readAllBytes(path);
            String source = new String(before, StandardCharsets.UTF_8);
            int rawNodes = parse(source);
            ScriptSyntaxValidator.Result result = ScriptSyntaxValidator.validate(
                dev.yoo.hooks.items.script.engine.preprocess.YooNamespacePreprocess.rewrite(source));
            if (result.error != null) throw new AssertionError(path + ": " + result.error);
            int processedNodes = parse(result.parsedSource);
            if (!java.util.Arrays.equals(before, Files.readAllBytes(path)))
                throw new AssertionError("Source changed while parsing: " + path);
            System.out.println("PASS external source " + path.getFileName() + " rawNodes=" + rawNodes
                + " processedNodes=" + processedNodes + " sha256=" + sha(before)
                + " chars=" + source.length() + " originalLineNumbers=" + result.originalLineNumbers);
        }
        System.out.println("PASS external parse-only files=" + args.length);
    }
}
