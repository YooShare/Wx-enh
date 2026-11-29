package android.app;

/** JVM-only Activity lifetime fixture; no Android runtime is simulated. */
public class Activity {
    public boolean finishing;
    public boolean destroyed;

    public boolean isFinishing() { return finishing; }
    public boolean isDestroyed() { return destroyed; }
}
