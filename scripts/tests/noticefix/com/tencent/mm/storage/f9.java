package com.tencent.mm.storage;

/** Native-shaped storage instance, with explicit acknowledgement and lookup controls. */
public class f9 {
    public long insertResult = 9137L;
    public RuntimeException insertFailure;
    public int insertCalls;
    public e9 lastInserted;
    public e9 storedMessage;
    public int lookupCalls;
    public String lastLookupTalker;
    public long lastLookupServerId;

    public long yb(e9 message) {
        insertCalls++;
        lastInserted = message;
        if (insertFailure != null) throw insertFailure;
        if (insertResult > 0L) message.field_msgId = insertResult;
        return insertResult;
    }
    public e9 O3(String talker, long serverId) {
        lookupCalls++;
        lastLookupTalker = talker;
        lastLookupServerId = serverId;
        return storedMessage;
    }
}
