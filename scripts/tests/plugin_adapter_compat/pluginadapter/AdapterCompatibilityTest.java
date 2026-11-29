package pluginadapter;

import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import me.yun.bsh.rust.BshEngine;
import org.junit.Test;
import static org.junit.Assert.*;

/** Actual Java host dispatch through the production Rust interpreter, not a mock evaluator. */
public class AdapterCompatibilityTest {
    private static final String IMPORTS = "import pluginadapter.AdapterFixture.BaseAdapter;"
            + "import pluginadapter.AdapterFixture.View; import pluginadapter.AdapterFixture.ViewGroup;";
    static final String TYPED_BODY = "public int getCount() { return 3; }"
            + "public Object getItem(int position) { return \"item-\" + position; }"
            + "public long getItemId(int position) { return 70L + position; }"
            + "public View getView(int position, View recycled, ViewGroup parent) { return new View(\"row-\" + position); }";
    static final String LOOSE_BODY = "getCount() { return 3; }"
            + "getItem(position) { return \"item-\" + position; }"
            + "getItemId(position) { return 70L + position; }"
            + "getView(position, recycled, parent) { return new View(\"row-\" + position); }";

    @Test public void typedHchatAdapterDispatchesThroughInheritedAdapterInterface() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval(IMPORTS + "BaseAdapter adapter = new BaseAdapter() {" + TYPED_BODY + "};");
            assertEquals("3|item-1|71|row-1|false", engine.eval("pluginadapter.AdapterFixture.attach(adapter);"));
            assertEquals("3|row-0", engine.eval("pluginadapter.AdapterFixture.attachAsSpinner(adapter);"));
        }
    }

    @Test public void waStyleUntypedAdapterDispatchesThroughInheritedInterface() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval(IMPORTS + "adapter = new BaseAdapter() {" + LOOSE_BODY + "};");
            assertEquals("3|item-1|71|row-1|false", engine.eval("pluginadapter.AdapterFixture.attach(adapter);"));
            assertEquals("3|row-0", engine.eval("pluginadapter.AdapterFixture.attachAsSpinner(adapter);"));
        }
    }
    @Test public void namedHchatAdapterUsesSameInterfaceDispatch() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval(IMPORTS + "class NamedAdapter extends BaseAdapter {" + TYPED_BODY + "} adapter = new NamedAdapter();");
            assertEquals("3|item-1|71|row-1|false", engine.eval("pluginadapter.AdapterFixture.attach(adapter);"));
        }
    }
    @Test public void runnableCallbackCanAttachAdapterViaExternalJavaDispatch() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval(IMPORTS + "Object seen = null; adapter = new BaseAdapter() {" + LOOSE_BODY + "};"
                    + "Runnable callback = new Runnable() { public void run() { seen = pluginadapter.AdapterFixture.attach(adapter); } };");
            Object callback = engine.get("callback");
            assertTrue(callback instanceof Runnable);
            ((Runnable) callback).run();
            assertEquals("3|item-1|71|row-1|false", engine.get("seen"));
        }
    }
    @Test public void oldAstAdapterKeepsInheritedPublicContract() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            byte[] ast = BshEngine.compileAst(IMPORTS + "adapter = new BaseAdapter() {" + TYPED_BODY + "};"
                    + "pluginadapter.AdapterFixture.attach(adapter);");
            javax.crypto.spec.SecretKeySpec key = new javax.crypto.spec.SecretKeySpec(new byte[16], "AES");
            assertEquals("3|item-1|71|row-1|false", engine.evalSnapshot(
                    dev.yoo.hooks.items.script.engine.RustScriptSnapshot.encode(ast, key), key));
        }
    }
    @Test public void sameArityTypedOverloadsAndArrayReturnAreAllGenerated() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval("adapter = new pluginadapter.AdapterFixture.OverloadedBase() {"
                    + "public String select(String value) { return \"string-\" + value; }"
                    + "public String select(Integer value) { return \"integer-\" + value; }"
                    + "public String[] copy(String[] values) { return values; } }; ");
            assertEquals("string-x|integer-7|b", engine.eval("pluginadapter.AdapterFixture.overloads(adapter);"));
        }
    }
    @Test public void singleLooseWaMethodCanImplementBothSameArityHostOverloads() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval("adapter = new pluginadapter.AdapterFixture.OverloadedBase() {"
                    + "select(value) { return value instanceof String ? \"string-\" + value : \"integer-\" + value; }"
                    + "copy(values) { return values; } }; ");
            assertEquals("string-x|integer-7|b", engine.eval("pluginadapter.AdapterFixture.overloads(adapter);"));
        }
    }
    @Test public void covariantReturnInterfaceDescriptorsAreBothImplemented() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval("adapter = new pluginadapter.AdapterFixture.CovariantBase() { public String value() { return \"covariant\"; } }; ");
            assertEquals("covariant|covariant", engine.eval("pluginadapter.AdapterFixture.covariant(adapter);"));
        }
    }
    @Test public void inheritedInterfaceDefaultRemainsUnlessScriptOverrides() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval("first = new pluginadapter.AdapterFixture.DefaultBase() { size() { return 2; } };"
                    + "second = new pluginadapter.AdapterFixture.DefaultBase() { size() { return 4; } label() { return \"script\"; } };");
            assertEquals("2|default-value", engine.eval("pluginadapter.AdapterFixture.defaultCall(first);"));
            assertEquals("4|script", engine.eval("pluginadapter.AdapterFixture.defaultCall(second);"));
            engine.eval("third = new pluginadapter.AdapterFixture.RedeclaredDefaultBase() { size() { return 5; } label() { return \"class-abstract\"; } };"
                    + "fourth = new pluginadapter.AdapterFixture.RedeclaredInterfaceBase() { size() { return 6; } label() { return \"interface-abstract\"; } };");
            assertEquals("5|class-abstract", engine.eval("pluginadapter.AdapterFixture.defaultCall(third);"));
            assertEquals("6|interface-abstract", engine.eval("pluginadapter.AdapterFixture.defaultCall(fourth);"));
            assertEquals(Boolean.FALSE, engine.eval("pluginadapter.AdapterFixture.declares(third.getClass(), \"__super_label_0\");"));
            assertEquals(Boolean.FALSE, engine.eval("pluginadapter.AdapterFixture.declares(fourth.getClass(), \"__super_label_0\");"));
            engine.eval("fifth = new pluginadapter.AdapterFixture.DefaultBase() { size() { return 8; } label() { return super.label() + \"-super\"; } };");
            assertEquals("8|default-value-super", engine.eval("pluginadapter.AdapterFixture.defaultCall(fifth);"));
        }
    }
    @Test public void concreteSuperclassForwarderStillSupportsSuperCall() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval("adapter = new pluginadapter.AdapterFixture.ConcreteParent() { public String describe(String value) { return super.describe(value) + \"-child\"; } }; ");
            assertEquals("parent-x-child", engine.eval("pluginadapter.AdapterFixture.concrete(adapter);"));
        }
    }
    @Test public void finalMethodOnNearestParentIsNotReintroducedFromAncestor() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval("adapter = new pluginadapter.AdapterFixture.FinalBase() { public String fixed(String value) { return \"script\"; } }; ");
            assertEquals("final-x", engine.eval("pluginadapter.AdapterFixture.invokeFinal(adapter);"));
            assertEquals(Boolean.FALSE, engine.eval("pluginadapter.AdapterFixture.declares(adapter.getClass(), \"fixed\", String.class);"));
        }
    }
    @Test public void diamondInterfacesEmitOneDescriptorAndNoAbstractSuperForwarder() throws Exception {
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.eval(IMPORTS + "adapter = new pluginadapter.AdapterFixture.DiamondAdapter() {" + TYPED_BODY + "};");
            assertEquals("3|item-1|71|row-1|false", engine.eval("pluginadapter.AdapterFixture.attach(adapter);"));
            assertEquals(Boolean.FALSE, engine.eval("pluginadapter.AdapterFixture.declares(adapter.getClass(), \"__super_getCount_0\");"));
        }
    }
}

