package bsh;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Production lexer, parser and AST; evaluation inputs below are hardcoded and have no IO. */
public final class ClassicLexerFixture {
    private static int checks;
    private static int parses;
    private static int evaluations;

    public static Object call(java.util.concurrent.Callable<?> callable) throws Exception {
        return callable.call();
    }

    public static int apply(java.util.function.IntUnaryOperator operator) {
        return operator.applyAsInt(2);
    }

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static void parse(String source) throws Exception {
        Parser parser = new Parser(new StringReader(source));
        while (!parser.Line()) parser.popNode();
        parses++;
    }

    private static void value(Object expected, String source) throws Exception {
        ScriptSyntaxValidator.Result validation = ScriptSyntaxValidator.validate(source);
        check(validation.error == null, "production preprocessing parses: " + validation.error);
        parse(validation.parsedSource);
        Object actual = new Interpreter().eval(source);
        evaluations++;
        check(java.util.Objects.equals(expected, actual), "expected=" + expected + " actual=" + actual + " source=" + source);
    }

    private static void lex(String source, String... expected) {
        ParserTokenManager lexer = new ParserTokenManager(new JavaCharStream(new StringReader(source)));
        List<String> actual = new ArrayList<>();
        for (Token token = lexer.getNextToken(); token.kind != ParserConstants.EOF; token = lexer.getNextToken())
            actual.add(token.image);
        check(actual.equals(Arrays.asList(expected)), "tokens " + actual);
    }

    private static void comparisons() throws Exception {
        String[] expressions = {
            "a < b ? 1 : (a > b ? -1 : 0)",
            "a < b ? 1 : a > b ? -1 : 0",
            "(a < b) ? 1 : ((a > b) ? -1 : 0)",
            "a < b && b > a ? 1 : (a > b && b < a ? -1 : 0)",
            "a <= b ? (a >= b ? 0 : 1) : -1",
            "a < b ? (b > a ? 1 : 4) : (a > b ? (b < a ? -1 : 4) : 0)",
            "a < b ? 1 : (a > b ? -1 : Integer.compare(0, 0))",
        };
        double[][] inputs = {{0.2, 0.8}, {0.8, 0.2}, {0.5, 0.5}};
        int[] expected = {1, -1, 0};
        for (String expression : expressions) {
            String method = "int compare(double a, double b) { return " + expression + "; } ";
            for (int i = 0; i < inputs.length; i++)
                value(expected[i], method + "return compare(" + inputs[i][0] + "," + inputs[i][1] + ");");
        }
        value(1, "return 1 < 2 && 3 > 2 ? 1 : 0;");
        value(1, "return 1 < 2 ? 1 : 3 > 2 ? -1 : 0;");
        value(1, "int f(int a, int b, int c) { if (a < b && b > c) return 1; return 0; } return f(1,3,2);");
        lex("a < b ? 1 : (a > b ? -1 : 0);", "a", "<", "b", "?", "1", ":", "(", "a", ">", "b", "?", "-", "1", ":", "0", ")", ";");
        lex("a < b > c;", "a", "<", "b", ">", "c", ";");
        lex("List<String> names;", "List", "<", "String", ">", "names", ";");
    }

    private static void generics() throws Exception {
        value(2, "List<String> names = new ArrayList<String>(); names.add(\"a\"); names.add(\"b\"); return names.size();");
        value(1, "List<String> names = new ArrayList<>(); names.add(\"a\"); return names.size();");
        value(1, "java.util.List<java.lang.String> names = new java.util.ArrayList<java.lang.String>(); names.add(\"a\"); return names.size();");
        value(1, "int count(List<String> names) { return names.size(); } return count(Arrays.asList(\"a\"));");
        value(1, "List<String> echo(List<String> names) { return names; } return echo(Arrays.asList(\"a\")).size();");
        value(1, "int count(final List<String> names) { return names.size(); } return count(Arrays.asList(\"a\"));");
        value(1, "Map<String, List<Integer>> values = new HashMap<String, List<Integer>>(); values.put(\"x\", Arrays.asList(3)); return values.get(\"x\").size();");
        value(3, "Map<String, Map<String, List<Integer>>> values = new HashMap<>(); values.put(\"x\", new HashMap<>()); values.get(\"x\").put(\"y\", Arrays.asList(3)); return values.get(\"x\").get(\"y\").get(0);");
        value(1, "List<Map<String, List<Integer>>> values = new ArrayList<Map<String, List<Integer>>>(); values.add(new HashMap<String, List<Integer>>()); return values.size();");
        value(2, "int count(List<? extends Number> values) { return values.size(); } return count(Arrays.asList(1,2));");
        value(1, "int count(List<? super Integer> values) { return values.size(); } return count(Arrays.asList(1));");
        value(1, "int count(List<?> values) { return values.size(); } return count(Arrays.asList(1));");
        value(1, "List<String[]> values = new ArrayList<String[]>(); values.add(new String[]{\"a\"}); return values.size();");
        for (String primitive : new String[]{"boolean", "byte", "char", "double", "float", "int", "long", "short"})
            value(1, "List<" + primitive + "[]> values = new ArrayList<" + primitive
                    + "[]>(); values.add(new " + primitive + "[0]); return values.size();");
        value(1, "List<int[][]> values = new ArrayList<int[][]>(); values.add(new int[0][0]); return values.size();");
        value(1, "Map<String,byte[]> values = new HashMap<String,byte[]>(); values.put(\"a\",new byte[0]); return values.size();");
        value(1, "Map<String,List<int[]>> values = new HashMap<>(); values.put(\"a\",new ArrayList<int[]>()); return values.size();");
        value(0, "return Collections.<byte[]>emptyList().size();");
        value(1, "Object source = Arrays.asList(1); List<Integer> values = (List<Integer>) source; return values.size();");
        value(1, "int result = 0; for (List<Integer> row : Arrays.asList(Arrays.asList(1))) result += row.size(); return result;");
        value(1, "import bsh.ClassicLexerFixture; return ClassicLexerFixture.call(new java.util.concurrent.Callable<Integer>() { public Integer call() { return 1; } });");
        value(0, "return Collections.<String>emptyList().size();");
        value(0, "return Collections.<Map<String,List<Integer>>>emptyList().size();");
        value(0, "return new ArrayList<String>().<String>toArray(new String[0]).length;");
        value(1, "List<String> copy(List<String> values, int n=1) { return values; } return copy(Arrays.asList(\"a\")).size();");
        value(1, "Map<String,Integer> copy(Map<String,Integer> values, int n=1) { return values; } Map<String,Integer> values=new HashMap<>(); values.put(\"a\",1); return copy(values).size();");
        String[] parseOnly = {
            "class Box<T> { Box() {} List<T> values; }",
            "class Box<T extends Number> { Box() {} List<T> values; }",
            "interface Values<T> extends java.util.List<T> {}",
            "class Names extends ArrayList<String> { Names() {} }",
            "<T> int count(List<T> values) { return values.size(); }",
            "List < String > spaced = new ArrayList < String > ();",
            "Map<String, List<Integer> > spaced = new HashMap<String, List<Integer> >();",
            "List<String>[] values;",
            "int count(List<String>... values) { return values.length; }",
        };
        for (String source : parseOnly) { parse(source); check(true, "generic parse"); }
        lex("Map<String,List<Integer>> a; a >> 1; a >>> 2;", "Map", "<", "String", ",", "List", "<", "Integer", ">>", "a", ";", "a", ">>", "1", ";", "a", ">>>", "2", ";");
    }

    private static void operatorsAndExistingSyntax() throws Exception {
        value(4, "return 16 >> 2;");
        value(4, "return 16 >>> 2;");
        value(16, "return 4 << 2;");
        value(Long.MAX_VALUE, "return -1 >>> 1;"); // Classic promotes integral binary operations to long.
        value(4, "int x = 16; x >>= 2; return x;");
        value(4, "int x = 16; x >>>= 2; return x;");
        value(16, "int x = 4; x <<= 2; return x;");
        value(true, "return 4 >= 4 && 4 <= 4;");
        value(true, "return 4 @gteq 4 && 4 @lteq 4;");
        value(1, "double a=0.2, b=0.8; return a @lt b ? 1 : (a @gt b ? -1 : 0);");
        value(9, "int add(int a, int b=4) { return a+b; } return add(5);");
        value(3, "import bsh.ClassicLexerFixture; return ClassicLexerFixture.apply((java.util.function.IntUnaryOperator) x -> x+1);");
        value(1, "int one() { return 1; } return one();");
        value(1, "int one() { return 1 } return one();");
        value(1, "// < b ? 1 : (a >\nreturn 1;");
        value("< b ? 1 : (a >", "return \"< b ? 1 : (a >\";");
        lex("a >= b; a <= b; a >> b; a >>> b; a >>= b; a >>>= b;", "a", ">=", "b", ";", "a", "<=", "b", ";", "a", ">>", "b", ";", "a", ">>>", "b", ";", "a", ">>=", "b", ";", "a", ">>>=", "b", ";");
        Parser reusable = new Parser(new StringReader("int first=1;"));
        reusable.Line(); // Deliberately leave a node on the JJTree stack.
        reusable.ReInit(new StringReader("int second=2;"));
        while (!reusable.Line()) reusable.popNode();
        check(reusable.popNode() == null, "ReInit discards previous AST nodes");
    }

    public static void main(String[] args) throws Exception {
        comparisons();
        generics();
        operatorsAndExistingSyntax();
        System.out.println("PASS classic lexer/parser: assertions=" + checks + " parses=" + parses + " evaluations=" + evaluations);
    }
}
