package fixtures;

/** Synthetic host only. A locator must never execute any of these bodies. */
public final class Host {
    public static int constructed, services, storageGets, inserts, networkSends, clocks, overrides;
    public static Owner current;
    public interface ServiceBase {}
    public interface Token extends ServiceBase {}
    public interface OtherToken extends ServiceBase {}

    public static class Fields {
        public long field_msgId, field_msgSvrId, field_createTime;
        public String field_talker, field_content;
        public int field_isSend, field_status, field_type, field_flag = 32;
        public boolean dirty;
        public void received(int n) { field_isSend = n; dirty = true; }
        public void recipient(String n) { field_talker = n; dirty = true; }
        public void state(int n) { field_status = n; dirty = true; }
        public void body(String n) { field_content = n; dirty = true; }
        public void timestamp(long n) { field_createTime = n; dirty = true; }
        public void category(int n) { field_type = n; dirty = true; }
        public int flags() { return field_flag; }
        public void flagBits(int n) { field_flag = n; dirty = true; }
        public void wrongString(String n) { field_talker = n; }
        public void wrongInt(int n) { field_type = n; }
        public static void staticSetter(int n) { networkSends++; }
    }
    public static class Message extends Fields {
        public Message() { constructed++; }
        @Override public void body(String n) { overrides++; super.body(n); }
        @Override public void state(int n) { overrides++; super.state(n); }
    }
    public static class Incomplete { public Incomplete() { constructed++; } }
    public static class NoZeroCtor extends Fields { public NoZeroCtor(String s) { constructed++; } }
    public static abstract class AbstractMessage extends Fields {}
    public static class StaticFieldMessage extends Fields { public static long field_msgId; }
    public static class Storage {
        public Message last, stored;
        public long result = 117;
        public int lookups, seqLookups;
        public long appendRenamed(Message m) { inserts++; last = m; m.field_msgId = result; return result; }
        public long secondAppend(Message m) { networkSends++; return 9; }
        public Message serverLookup(String talker, long id) { lookups++; return stored; }
        public Message sequenceLookup(String talker, long id) { seqLookups++; return stored; }
        public long incomplete(Incomplete m) { networkSends++; return 0; }
        public long wrongParameters(Message m, boolean b) { networkSends++; return 0; }
        public static long staticAppend(Message m) { networkSends++; return 0; }
    }
    public static class Owner implements Token {
        public Storage storage = new Storage();
        public Storage renamedStorage() { storageGets++; return storage; }
        public static Storage staticStorage() { networkSends++; return null; }
    }
    public static class AmbiguousOwner implements Token, OtherToken {
        public Storage renamedStorage() { storageGets++; return null; }
    }
    public static class Registry {
        public static ServiceBase renamedRegistry(Class<?> token) {
            services++;
            if (token != Token.class) throw new AssertionError("wrong token");
            return current;
        }
        public static Object broadRegistry(Class<?> token) { networkSends++; return current; }
        public static long clockRenamed(String talker, long seconds) { clocks++; return seconds * 1000L + 3; }
        public static long secondClock(String talker, long seconds) { networkSends++; return seconds; }
        public static long contactSideEffectHelper(Message msg) { networkSends++; return 2; }
    }
    public void systemBusiness(String a, String b, String c) { networkSends++; }
    public void otherBusiness(String a, String b, String c) { networkSends++; }
    public static void wrongRoot(String a, String b, String c) { networkSends++; }
    public static void reset() {
        constructed = services = storageGets = inserts = networkSends = clocks = overrides = 0;
        current = new Owner();
    }
}
