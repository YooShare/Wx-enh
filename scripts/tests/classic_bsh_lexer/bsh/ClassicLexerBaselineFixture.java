package bsh;

import java.io.StringReader;

/** Old parser/lexer run with their paired old constants, in a separate JVM. */
public final class ClassicLexerBaselineFixture {
    public static void main(String[] args) throws Exception {
        String broken = "int compare(double a, double b) { return a < b ? 1 : (a > b ? -1 : 0); }";
        Parser parser = new Parser(new StringReader(broken));
        boolean rejected = false;
        try { while (!parser.Line()) parser.popNode(); }
        catch (ParseException expected) { rejected = true; }
        if (!rejected) throw new AssertionError("test1 no longer reproduces parenthesized failure");
        Interpreter engine = new Interpreter();
        Object actual = engine.eval("compare(double a, double b) { return a < b ? 1 : a > b ? -1 : 0; } return compare(0.2, 0.8);");
        if (!(actual instanceof Number) || ((Number) actual).doubleValue() != 0.2)
            throw new AssertionError("test1 silent wrong-value baseline changed: " + actual);
        if (!Long.valueOf(Long.MAX_VALUE).equals(engine.eval("return -1 >>> 1;")))
            throw new AssertionError("test1 integral shift semantics changed");
        for (String source : new String[]{"List<int[]> values;", "Map<String,byte[]> values;"}) {
            parser = new Parser(new StringReader(source));
            while (!parser.Line()) parser.popNode();
        }
        System.out.println("PASS test1 contrast: original rejects; unparenthesized returns 0.2 instead of 1; unsigned shift retains long promotion; primitive-array generics parse (5 assertions)");
    }
}
