package pluginadapter;

/** Synthetic Android-shaped public contracts; never creates an Android View or a real ListView. */
public final class AdapterFixture {
    private AdapterFixture() {}
    public interface Adapter {
        int getCount();
        Object getItem(int position);
        long getItemId(int position);
        View getView(int position, View recycled, ViewGroup parent);
        boolean isEmpty();
    }
    public interface ListAdapter extends Adapter {
        boolean areAllItemsEnabled();
        boolean isEnabled(int position);
    }
    public interface SpinnerAdapter extends Adapter {
        View getDropDownView(int position, View recycled, ViewGroup parent);
    }
    public static class View {
        public final String label;
        public View(String label) { this.label = label; }
    }
    public static class ViewGroup extends View { public ViewGroup() { super("parent"); } }
    /** Like BaseAdapter, the four required Adapter methods are not redeclared by this class. */
    public abstract static class BaseAdapter implements ListAdapter, SpinnerAdapter {
        public BaseAdapter() {}
        public boolean isEmpty() { return getCount() == 0; }
        public boolean areAllItemsEnabled() { return true; }
        public boolean isEnabled(int position) { return true; }
        public View getDropDownView(int position, View recycled, ViewGroup parent) {
            return getView(position, recycled, parent);
        }
    }
    /** Models host virtual dispatch made during lv.setAdapter(adapter), not a script direct call. */
    public static String attach(ListAdapter value) {
        int count = value.getCount();
        Object item = value.getItem(1);
        long id = value.getItemId(1);
        View view = value.getView(1, null, new ViewGroup());
        return count + "|" + item + "|" + id + "|" + view.label + "|" + value.isEmpty();
    }
    public static String attachAsSpinner(SpinnerAdapter value) {
        return value.getCount() + "|" + value.getDropDownView(0, null, new ViewGroup()).label;
    }
    public interface Overloaded {
        String select(String value);
        String select(Integer value);
        String[] copy(String[] values);
    }
    public abstract static class OverloadedBase implements Overloaded { public OverloadedBase() {} }
    public static String overloads(Overloaded value) {
        return value.select("x") + "|" + value.select(Integer.valueOf(7)) + "|" + value.copy(new String[]{"a", "b"})[1];
    }
    public interface Wide { Object value(); }
    public interface Narrow extends Wide { String value(); }
    public abstract static class CovariantBase implements Narrow { public CovariantBase() {} }
    public static String covariant(CovariantBase value) { return ((Wide) value).value() + "|" + ((Narrow) value).value(); }
    public interface WithDefault { default String label() { return "default-value"; } int size(); }
    public abstract static class DefaultBase implements WithDefault { public DefaultBase() {} }
    public abstract static class RedeclaredDefaultBase implements WithDefault {
        public RedeclaredDefaultBase() {}
        public abstract String label();
    }
    public interface RedeclaredDefault extends WithDefault { String label(); }
    public abstract static class RedeclaredInterfaceBase implements RedeclaredDefault { public RedeclaredInterfaceBase() {} }
    public static String defaultCall(WithDefault value) { return value.size() + "|" + value.label(); }
    public static class ConcreteParent {
        public ConcreteParent() {}
        public String describe(String value) { return "parent-" + value; }
    }
    public static class FinalParent {
        public FinalParent() {}
        public String fixed(String value) { return "ancestor-" + value; }
    }
    public static class FinalBase extends FinalParent {
        public FinalBase() {}
        public final String fixed(String value) { return "final-" + value; }
    }
    public static String invokeFinal(FinalBase value) { return value.fixed("x"); }
    public static String concrete(ConcreteParent value) { return value.describe("x"); }
    public interface DiamondLeft extends Adapter {}
    public interface DiamondRight extends Adapter {}
    public abstract static class DiamondAdapter extends BaseAdapter implements DiamondLeft, DiamondRight { public DiamondAdapter() {} }
    public static boolean declares(Class<?> type, String name, Class<?>... params) {
        try { type.getDeclaredMethod(name, params); return true; } catch (NoSuchMethodException missing) { return false; }
    }
}

