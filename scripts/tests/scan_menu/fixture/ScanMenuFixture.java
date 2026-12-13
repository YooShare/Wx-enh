package fixture;

import android.util.SparseArray;
import android.widget.BaseAdapter;
import android.widget.AdapterView;
import android.widget.PopupWindow;
import android.view.View;
import bsh.Interpreter;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.io.StringReader;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;

/** Only extracted menu declarations are evaluated; no plugin top level, database or network. */
public final class ScanMenuFixture {
    private static int checks;
    private static String baseline, optimized;
    public static int dialogs;
    public static final ArrayList<String> logs = new ArrayList<>();
    public static XC_MethodHook.MethodHookParam activeClick;
    public static boolean dialogSawIntercept;
    public static final int HISTORY = 2147483001;
    public static void log(String text) { logs.add(text); }
    public static void showDialog() {
        dialogs++;
        dialogSawIntercept = activeClick != null && activeClick.returnEarly;
    }
    public static class Item5 {
        public int id;
        public String title, subtitle;
        public int icon, flags;
        public Item5(int id, String title, String subtitle, int icon, int flags) {
            this.id = id; this.title = title; this.subtitle = subtitle; this.icon = icon; this.flags = flags;
        }
    }
    public static class Item6 {
        public Integer id;
        public String title, subtitle;
        public Integer icon, flags;
        public String tail;
        public Item6(Integer id, String title, String subtitle, Integer icon, Integer flags, String tail) {
            this.id = id; this.title = title; this.subtitle = subtitle; this.icon = icon; this.flags = flags; this.tail = tail;
        }
    }
    public static class InheritedItem extends Item5 {
        public InheritedItem(int id, String title, String subtitle, int icon, int flags) { super(id, title, subtitle, icon, flags); }
    }
    public static class Wrapper {
        public String unrelated = "wrapper";
        public Object item;
        public Wrapper(Object item) { this.item = item; }
    }
    public static class Wrapper6 {
        public Item6 item;
        public Wrapper6(Item6 item) { this.item = item; }
    }
    public static class NoItemConstructor {
        public int id = 10;
        public String title = "scan";
        public NoItemConstructor() {}
    }
    public static class NoWrapperConstructor {
        public Item5 item;
        public NoWrapperConstructor(Item5 item, int ignored) { this.item = item; }
    }
    public static class Host {
        public Object unrelated = "ignore";
        public SparseArray menu;
        public BaseAdapter adapter = new BaseAdapter();
        public PopupWindow popup = new PopupWindow();
        public Object relocated;
        public Host(SparseArray menu) { this.menu = menu; }
        public void onItemClick(AdapterView parent, View view, int index, long id) {}
    }
    public static class EvilHost extends Host {
        public EvilHost(SparseArray menu) { super(menu); }
        @Override public boolean equals(Object other) { return true; }
        @Override public int hashCode() { return 0; }
    }
    public static class Layer {
        public Object child;
        public Layer(Object child) { this.child = child; }
    }
    public static class AliasRoot {
        public Object a, b;
        public AliasRoot(Object shared) { a = new Layer(new Layer(shared)); b = shared; }
    }
    public static class MultiAdapterHost {
        public Layer first;
        public Layer second;
        public MultiAdapterHost(BaseAdapter adapter) { first = new Layer(adapter); second = new Layer(adapter); }
    }
    public static class Graph {
        public Object a,b,c,d,e,f,g,h,i,j,k,l,m,n,o,p;
        public Graph(Object value) { a=b=c=d=e=f=g=h=i=j=k=l=m=n=o=p=value; }
        public Graph() {}
        public void branches(int depth) {
            if (depth <= 0) return;
            a = branch(depth); b = branch(depth); c = branch(depth); d = branch(depth);
            e = branch(depth); f = branch(depth); g = branch(depth); h = branch(depth);
            i = branch(depth); j = branch(depth); k = branch(depth); l = branch(depth);
            m = branch(depth); n = branch(depth); o = branch(depth); p = branch(depth);
        }
        private static Graph branch(int depth) { Graph node = new Graph(); node.branches(depth - 1); return node; }
    }
    public static class ForbiddenContext extends android.content.Context { public SparseArray hidden = menu(); }
    public static class ForbiddenView extends View { public SparseArray hidden = menu(); }
    public static class ContextHost extends android.content.Context {
        public SparseArray menu = menu();
        public BaseAdapter adapter = new BaseAdapter();
        public Host lifecycleChild = new Host(menu());
    }
    public static class FrameworkHost {
        public Object a = new ForbiddenContext();
        public Object b = new ForbiddenView();
        public Object c = new Object[]{new Host(menu())};
    }
    public static class BudgetHost { public SparseArray a, b; }
    public static class WideItem {
        public String s01="",s02="",s03="",s04="",s05="",s06="",s07="",s08="",s09="",s10="";
        public String s11="",s12="",s13="",s14="",s15="",s16="",s17="",s18="",s19="",s20="";
        public String s21="",s22="",s23="",s24="",s25="",s26="",s27="",s28="",s29="",s30="";
        public int id = 10;
    }
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message + " logs=" + logs);
    }
    private static int number(Object value) { return ((Number) value).intValue(); }
    private static SparseArray menu() {
        SparseArray arr = new SparseArray();
        arr.put(0, new Wrapper(new Item5(1, "start", "", 2000001, 0)));
        arr.put(1, new Wrapper(new Item5(10, "scan", "", 2000010, 0)));
        return arr;
    }
    private static Interpreter interpreter(String text) throws Exception {
        Interpreter interpreter = new Interpreter();
        interpreter.eval(text);
        return interpreter;
    }
    private static Object eval(Interpreter interpreter, String code, Object arg) throws Exception {
        interpreter.set("testArg", arg);
        return interpreter.eval(code);
    }
    private static void append(Interpreter interpreter, Object host) throws Exception {
        eval(interpreter, "appendHomePlusEntry(testArg);", host);
    }
    private static int id(Interpreter interpreter, Object wrapper) throws Exception {
        return number(eval(interpreter, "return readPlusItemId(getPlusItemFromWrapper(testArg));", wrapper));
    }
    private static void injectionAndReplacement() throws Exception {
        Interpreter interpreter = interpreter(optimized);
        Host first = new Host(menu());
        append(interpreter, first);
        check(first.menu.size() == 3 && id(interpreter, first.menu.get(2)) == HISTORY, "injection id");
        check(first.adapter.notifications == 1, "one notification");
        Object item = ((Wrapper) first.menu.get(2)).item;
        check(item instanceof Item5 && ((Item5) item).icon == 2000010, "id10 icon preserved");
        check(((Item5) item).title.equals("扫码记录"), "history title preserved");
        MenuProbe.reset();
        append(interpreter, first);
        check(first.menu.size() == 3 && first.adapter.notifications == 1, "repeat open no duplicate or notify");
        check(MenuProbe.fields == 0 && MenuProbe.constructors == 0, "warm metadata no enumeration");
        SparseArray old = first.menu;
        first.menu = menu();
        first.adapter = new BaseAdapter();
        append(interpreter, first);
        check(first.menu != old && first.menu.size() == 3 && first.adapter.notifications == 1, "current arr and adapter replacement");
        check(old.size() == 3, "old menu untouched");
        Host second = new Host(menu());
        append(interpreter, second);
        check(second.menu.size() == 3 && second.adapter.notifications == 1, "host switch reacquires");
        first.menu = menu();
        append(interpreter, first);
        check(first.menu.size() == 3, "multiple host paths retained");
        first.menu = null;
        check(eval(interpreter, "return getCachedPlusMenuData(testArg);", first) == null, "null current field is not old arr");
        first.menu = menu();
        append(interpreter, first);
        check(first.menu.size() == 3, "null miss retries");
        Host late = new Host(null);
        append(interpreter, late);
        late.menu = menu();
        append(interpreter, late);
        check(late.menu.size() == 3, "initial miss is not permanent");
        Layer root = new Layer(new Layer(new Host(menu())));
        append(interpreter, root);
        Host nested = (Host) ((Layer) root.child).child;
        check(nested.menu.size() == 3, "nested current path");
        Host replacement = new Host(menu());
        ((Layer) root.child).child = replacement;
        append(interpreter, root);
        check(replacement.menu.size() == 3 && replacement.adapter.notifications == 1, "intermediate object replacement");
        Host sameTitle = new Host(menu());
        ((Item5) ((Wrapper) sameTitle.menu.get(1)).item).title = "扫码记录";
        append(interpreter, sameTitle);
        check(sameTitle.menu.size() == 3, "same title different id does not suppress injection");
        ((Item5) ((Wrapper) sameTitle.menu.get(2)).item).id = 2;
        append(interpreter, sameTitle);
        check(sameTitle.menu.size() == 4 && id(interpreter, sameTitle.menu.get(3)) == HISTORY, "item id is reread not cached");
        Host maximum = new Host(menu());
        for (int i=2;i<40;i++) maximum.menu.put(i,new Wrapper(new Item5(2,"normal","",2000010,0)));
        append(interpreter,maximum);
        check(maximum.menu.size() == 41 && id(interpreter,maximum.menu.get(40)) == HISTORY,"40 item array can receive history");
        append(interpreter,maximum);
        check(maximum.menu.size() == 41 && maximum.adapter.notifications == 1,"41 item menu recognizes history without reinjection");
        EvilHost identityFirst = new EvilHost(menu()), identitySecond = new EvilHost(menu());
        append(interpreter,identityFirst); append(interpreter,identitySecond);
        check(identityFirst.menu.size() == 3 && identitySecond.menu.size() == 3,"host cache uses identity not equals");
        Host fallback = new Host(menu());
        ((Item5)((Wrapper)fallback.menu.get(1)).item).id=2;
        append(interpreter,fallback);
        check(((Item5)((Wrapper)fallback.menu.get(2)).item).icon == 2000001,"without id10 original first wrapper icon remains fallback");
        System.out.println("PASS injection replacement_multiple_hosts_same_title_mutable_id nested_path late_miss");
    }
    private static void constructorsAndClassLoaders(Path loaderFile) throws Exception {
        Interpreter interpreter = interpreter(optimized);
        SparseArray arr = new SparseArray();
        arr.put(0, new Wrapper6(new Item6(1, "start", "", 2100001, 0, "")));
        arr.put(1, new Wrapper6(new Item6(10, "scan", "", 2100010, 0, "")));
        Host six = new Host(arr);
        append(interpreter, six);
        check(arr.size() == 3 && ((Wrapper6) arr.get(2)).item.icon == 2100010, "six argument boxed constructor and wrapper");
        Object inherited = eval(interpreter, "return newPlusMenuItem(testArg, 2200010);", new InheritedItem(10,"scan","",2200010,0));
        check(inherited instanceof InheritedItem && ((InheritedItem) inherited).id == HISTORY, "inherited item fields");
        NoItemConstructor unsupported = new NoItemConstructor();
        MenuProbe.reset();
        check(eval(interpreter, "return newPlusMenuItem(testArg, 0);", unsupported) == null, "negative item constructor");
        int count = MenuProbe.constructors;
        check(eval(interpreter, "return newPlusMenuItem(testArg, 0);", unsupported) == null && MenuProbe.constructors == count,
                "negative item constructor cached");
        NoWrapperConstructor badWrapper = new NoWrapperConstructor(new Item5(1,"x","",0,0), 0);
        interpreter.set("testItem", new Item5(HISTORY,"history","",0,0));
        MenuProbe.reset();
        check(eval(interpreter, "return newPlusMenuWrapper(testArg, testItem);", badWrapper) == null, "negative wrapper constructor");
        count = MenuProbe.constructors;
        check(eval(interpreter, "return newPlusMenuWrapper(testArg, testItem);", badWrapper) == null && MenuProbe.constructors == count,
                "negative wrapper constructor cached");
        byte[] code = Files.readAllBytes(loaderFile);
        ClassLoader first = new ClassLoader(null) { @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (name.equals("fixture.LoaderItem")) return defineClass(name, code, 0, code.length); throw new ClassNotFoundException(name);
        }};
        ClassLoader second = new ClassLoader(null) { @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (name.equals("fixture.LoaderItem")) return defineClass(name, code, 0, code.length); throw new ClassNotFoundException(name);
        }};
        Class<?> one = first.loadClass("fixture.LoaderItem"), two = second.loadClass("fixture.LoaderItem");
        Object sampleOne = one.getConstructor(int.class,String.class,String.class,int.class,int.class).newInstance(10,"scan","",2000010,0);
        Object sampleTwo = two.getConstructor(int.class,String.class,String.class,int.class,int.class).newInstance(10,"scan","",2000010,0);
        Object outputOne = eval(interpreter, "return newPlusMenuItem(testArg, 2000010);", sampleOne);
        Object outputTwo = eval(interpreter, "return newPlusMenuItem(testArg, 2000010);", sampleTwo);
        check(outputOne.getClass() == one && outputTwo.getClass() == two && one != two, "constructor caches use Class identity including loader");
        check(number(eval(interpreter,"return readPlusItemId(testArg);", outputTwo)) == HISTORY, "field metadata isolated by loader");
        System.out.println("PASS constructors_5_6_boxed inherited_fields negative_constructor_cache classloader_identity");
    }
    private static void graphsAndNotify() throws Exception {
        Interpreter interpreter = interpreter(optimized);
        Graph bottom = new Graph();
        Graph middle = new Graph(bottom);
        Graph root = new Graph(middle);
        bottom.a = root;
        MenuProbe.reset();
        check(eval(interpreter, "return findPlusMenuData(testArg, 0);", root) == null, "cycle no menu");
        check(MenuProbe.graphReads == 48 && MenuProbe.graphDuplicateReads == 0, "each identity field scanned once");
        int optimizedFields = MenuProbe.fields, optimizedReads = MenuProbe.reads;
        Interpreter old = interpreter(baseline);
        MenuProbe.reset();
        check(eval(old, "return findPlusMenuData(testArg, 0);", root) == null, "baseline graph no menu");
        System.out.println("METRIC shared_cycle baseline " + MenuProbe.counts() + " optimized field_enumerations=" + optimizedFields + " field_reads=" + optimizedReads);
        check(MenuProbe.reads > optimizedReads * 100, "shared graph reads reduced");
        Host depthHost = new Host(menu());
        AliasRoot alias = new AliasRoot(new Layer(depthHost));
        check(eval(old,"return findPlusMenuData(testArg, 0);",alias) == depthHost.menu,
                "baseline finds menu through later shallower alias");
        check(eval(interpreter,"return findPlusMenuData(testArg, 0);",alias) == depthHost.menu,
                "visited min depth permits later shallower alias");
        eval(interpreter,"notifyPlusMenuAdapter(testArg, 0);",alias);
        check(depthHost.adapter.notifications == 1,"adapter reachable via shallower alias notified once");
        Graph huge = new Graph(); huge.branches(3);
        MenuProbe.reset();
        check(eval(interpreter, "return findPlusMenuData(testArg, 0);", huge) == null, "huge graph no menu");
        check(MenuProbe.reads <= 768 && MenuProbe.graphDuplicateReads == 0, "shared field budget bounds graph");
        System.out.println("METRIC huge_graph " + MenuProbe.counts() + " budget_fields=768");
        BudgetHost candidates = new BudgetHost();
        candidates.a = new SparseArray(); candidates.b = new SparseArray();
        for (int i = 0; i < 40; i++) { candidates.a.put(i,new Wrapper(new WideItem())); candidates.b.put(i,new Wrapper(new WideItem())); }
        MenuProbe.reset();
        check(eval(interpreter, "return findPlusMenuData(testArg, 0);", candidates) == null, "wide invalid items no menu");
        check(MenuProbe.reads <= 768, "candidate wrapper and item reads share budget");
        System.out.println("METRIC wide_candidates " + MenuProbe.counts() + " budget_fields=768");
        Host incomplete = new Host(menu());
        for (int i=2; i<36; i++) incomplete.menu.put(i,new Wrapper(new WideItem()));
        incomplete.menu.put(36,new Wrapper(new Item5(HISTORY,"扫码记录","",2000010,0)));
        int before = incomplete.menu.size();
        MenuProbe.reset();
        append(interpreter,incomplete);
        check(incomplete.menu.size() == before && incomplete.adapter.notifications == 0,
                "budget exhausted before tail history fails closed");
        check(MenuProbe.reads <= 768, "incomplete menu remains within shared budget");
        System.out.println("METRIC incomplete_with_tail_history " + MenuProbe.counts() + " appended=0");
        for (int i=2;i<36;i++) incomplete.menu.put(i,new Wrapper(new Item5(2,"normal","",2000010,0)));
        append(interpreter,incomplete);
        check(incomplete.menu.size() == before, "later simple menu retries and finds original history");
        Host noTitle = new Host(menu());
        noTitle.menu.put(2,new Wrapper(new Item5(HISTORY,"","",2000010,0)));
        check(Boolean.FALSE.equals(eval(old,"return hasPlusHistoryEntry(testArg);",noTitle.menu)),
                "baseline history with no title is not recognized as item");
        check(Boolean.FALSE.equals(eval(interpreter,"return hasPlusHistoryEntry(testArg);",noTitle.menu)),
                "empty-title history semantics match original wrapper detection");
        Host onlyHistory = new Host(new SparseArray());
        onlyHistory.menu.put(0,new Wrapper(new Item5(HISTORY,"扫码记录","",2000010,0)));
        append(interpreter,onlyHistory);
        check(onlyHistory.menu.size() == 1 && onlyHistory.adapter.notifications == 0,
                "one recognized history item suffices without two normal entries");
        MenuProbe.reset();
        check(eval(interpreter, "return findPlusMenuData(testArg, 0);", new FrameworkHost()) == null, "Context View arrays skipped");
        check(MenuProbe.reads == 3, "framework object fields never read");
        ContextHost contextRoot = new ContextHost();
        append(interpreter, contextRoot);
        check(contextRoot.menu.size() == 3 && contextRoot.adapter.notifications == 1, "business root Context direct menu remains supported");
        check(contextRoot.lifecycleChild.menu.size() == 2, "root Context does not recurse lifecycle child");
        BaseAdapter shared = new BaseAdapter();
        MultiAdapterHost multi = new MultiAdapterHost(shared);
        eval(interpreter, "notifyPlusMenuAdapter(testArg, 0);", multi);
        check(shared.notifications == 1, "shared adapter notified once");
        shared.notifications = 0;
        eval(old, "notifyPlusMenuAdapter(testArg, 0);", multi);
        check(shared.notifications == 2, "baseline repeated notification reproduced");
        System.out.println("METRIC shared_adapter baseline_notifications=2 optimized_notifications=1");
        System.out.println("PASS graph_identity cycles node_field_budgets framework_skip notify_once");
    }
    private static void warmMetrics() throws Exception {
        Interpreter old = interpreter(baseline), current = interpreter(optimized);
        Host a = new Host(menu()), b = new Host(menu());
        append(old, a); append(current, b);
        MenuProbe.reset();
        for (int i = 0; i < 5; i++) append(old, a);
        int oldFields = MenuProbe.fields, oldReads = MenuProbe.reads, oldSparse = MenuProbe.sparseReads;
        String oldCounts = MenuProbe.counts();
        MenuProbe.reset();
        for (int i = 0; i < 5; i++) append(current, b);
        System.out.println("METRIC warm_open_5 baseline " + oldCounts + " optimized " + MenuProbe.counts());
        check(MenuProbe.fields == 0 && MenuProbe.constructors == 0, "five warm opens reuse all metadata");
        check(MenuProbe.reads < oldReads && MenuProbe.sparseReads < oldSparse && oldFields > 0, "warm duplicate work reduced");
    }
    private static XC_MethodHook.MethodHookParam click(Host host, int index) throws Throwable {
        XC_MethodHook.MethodHookParam param = new XC_MethodHook.MethodHookParam();
        param.thisObject = host; param.args = new Object[]{new AdapterView(),new View(),index,0L};
        activeClick = param;
        XposedBridge.last.invokeBefore(param);
        activeClick = null;
        return param;
    }
    private static void clickSemantics() throws Throwable {
        Interpreter interpreter = interpreter(optimized);
        Host built = new Host(menu()); append(interpreter, built);
        Method method = Host.class.getMethod("onItemClick",AdapterView.class,View.class,int.class,long.class);
        check(Boolean.TRUE.equals(eval(interpreter,"return hookPlusMenuClickOnce(testArg);", method)), "original click hook installs");
        dialogs=0; dialogSawIntercept=false;
        XC_MethodHook.MethodHookParam own = click(built,2);
        check(own.returnEarly && own.result == null && dialogs == 1 && dialogSawIntercept, "history intercept precedes dialog synchronously");
        check(built.popup.dismissals == 1, "popup dismissed");
        XC_MethodHook.MethodHookParam other = click(built,1);
        check(!other.returnEarly && dialogs == 1, "ordinary menu click passes original");
        Host helper = new Host(built.menu);
        XC_MethodHook.MethodHookParam different = click(helper,2);
        check(different.returnEarly && dialogs == 2 && helper.popup.dismissals == 1, "different click helper reacquires path");
        helper.menu = menu();
        XC_MethodHook.MethodHookParam replaced = click(helper,1);
        check(!replaced.returnEarly && dialogs == 2, "click current replacement arr");
        check(!click(helper,-1).returnEarly && !click(helper,999).returnEarly, "invalid indices pass original");
        Host moved = new Host(menu()); append(interpreter,moved);
        SparseArray realMenu = moved.menu;
        moved.menu = new SparseArray(); moved.menu.put(0,"not a menu");
        moved.relocated = new Host(realMenu);
        XC_MethodHook.MethodHookParam relocated = click(moved,2);
        check(relocated.returnEarly && dialogs == 3,"invalid cached SparseArray triggers current graph reacquisition");
        Host maximum = new Host(menu());
        for (int i=2;i<40;i++) maximum.menu.put(i,new Wrapper(new Item5(2,"normal","",2000010,0)));
        append(interpreter,maximum);
        check(click(maximum,40).returnEarly && dialogs == 4,"history in 41 item menu remains clickable");
        System.out.println("PASS exact_click_hook sync_intercept normal_passthrough different_helper arr_replace popup_dismiss");
    }
    private static void weakAndClear() throws Exception {
        Interpreter interpreter = interpreter(optimized);
        Host host = new Host(menu()); append(interpreter,host);
        ArrayList<?> paths = (ArrayList<?>) interpreter.get("plusMenuHostPaths");
        check(paths.size() == 1, "one host cache entry");
        Object[] entry = (Object[]) paths.get(0);
        check(entry[0] instanceof WeakReference && ((WeakReference<?>)entry[0]).get() == host, "weak host reference only");
        for (int i=1; i<=2; i++) for (Object field : (ArrayList<?>) entry[i]) check(field instanceof Field, "path contains metadata only");
        ((WeakReference<?>)entry[0]).clear();
        interpreter.set("testArg",null);
        eval(interpreter,"return getCachedPlusMenuData(testArg);",new Host(menu()));
        check(paths.isEmpty(), "dead weak host pruned");
        for (int i=0;i<12;i++) append(interpreter,new Host(menu()));
        check(paths.size() <= 8, "host paths bounded");
        interpreter.eval("clearPlusMenuCaches();");
        check(paths.isEmpty(), "clear removes weak paths");
        for (String name : new String[]{"plusMenuDeclaredFields","plusMenuClassFields","plusMenuItemConstructors","plusMenuWrapperConstructors"})
            check(((Map<?,?>)interpreter.get(name)).isEmpty(), "clear metadata " + name);
        System.out.println("PASS weak_host metadata_only_paths bounded_cache unload_clear");
    }
    public static void main(String[] args) throws Throwable {
        baseline = Files.readString(Path.of(args[0])); optimized = Files.readString(Path.of(args[1]));
        injectionAndReplacement(); constructorsAndClassLoaders(Path.of(args[2]));
        graphsAndNotify(); warmMetrics(); clickSemantics(); weakAndClear();
        System.out.println("PASS scan_menu checks=" + checks + " actual_classic=true synthetic_android=true user_initialization=false");
    }
}
