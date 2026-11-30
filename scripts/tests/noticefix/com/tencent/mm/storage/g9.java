package com.tencent.mm.storage;

/** 8.0.80 storage-shaped fixture with distinct server-ID and message-sequence lookups. */
public class g9 {
    public long insertResult = 9137L;
    public RuntimeException insertFailure;
    public int insertCalls;
    public f9 lastInserted;
    public f9 storedMessage;
    public f9 sequenceMessage;
    public int lookupCalls;
    public int sequenceLookupCalls;
    public String lastLookupTalker;
    public long lastLookupServerId;

    public long Zb(f9 message) {
        insertCalls++;
        lastInserted = message;
        if (insertFailure != null) throw insertFailure;
        if (insertResult > 0L) message.field_msgId = insertResult;
        return insertResult;
    }
    public f9 U3(String talker, long serverId) {
        lookupCalls++;
        lastLookupTalker = talker;
        lastLookupServerId = serverId;
        return storedMessage;
    }
    /** Deliberate same-signature decoy: O3 queries msgSeq, not msgSvrId, in 8.0.80. */
    public f9 O3(String talker, long messageSequence) {
        sequenceLookupCalls++;
        return sequenceMessage;
    }
}
