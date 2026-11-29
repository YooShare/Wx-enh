package dev.yoo.hooks.api.model;
/** Host boundary for observing namespace resolution, not a substitute for production WeChat APIs. */
public class CompatibilityFixture {
    public static final String VALUE = "mapped-class";
    public String answer() { return "mapped-instance"; }
    public static class Nested { public static final int VALUE = 42; }
}
