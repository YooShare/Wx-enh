package cachefixture;

/** Defined repeatedly by isolated fixture loaders; identical FQN is intentional. */
public final class LoaderTarget {
    public LoaderTarget() {}
    public Class<?> identity() { return getClass(); }
    public String echo(String value) { return value; }
}
