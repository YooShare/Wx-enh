package cachefixture;

/** Its constructor-only parameter is deliberately hidden by one fixture loader. */
public final class ConstructorBoundary {
    public ConstructorBoundary(MissingConstructorType ignored) {}
    public String ping() { return "ok"; }
}
