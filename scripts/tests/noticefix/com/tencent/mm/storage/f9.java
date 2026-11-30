package com.tencent.mm.storage;

import java.util.ArrayList;
import java.util.List;

/** 8.0.80 message-shaped fixture; not a model of WeChat ORM internals. */
public class f9 {
    public static int initialFlags;
    public static String failingSetter;
    public static RuntimeException setterFailure;
    public String field_talker = "";
    public String field_content = "";
    public long field_createTime;
    public long field_msgId;
    public long field_msgSvrId;
    public int field_isSend;
    public int field_status;
    public int field_type;
    public int field_flag = initialFlags;
    public long shareDisplayTime = 777L;
    public int displayTimeReads;
    public final List<String> setterCalls = new ArrayList<>();

    private void record(String name) {
        setterCalls.add(name);
        if (name.equals(failingSetter)) throw setterFailure;
    }
    public void j1(int value) { record("j1"); field_isSend = value; }
    public void t1(String value) { record("t1"); field_talker = value; }
    public void s1(int value) { record("s1"); field_status = value; }
    public void a1(String value) { record("a1"); field_content = value; }
    public void d1(long value) { record("d1"); field_createTime = value; }
    public void setType(int value) { record("setType"); field_type = value; }
    public int s0() { record("s0"); return field_flag; }
    public void f1(int value) { record("f1"); field_flag = value; }
    public long getCreateTime() { displayTimeReads++; return shareDisplayTime; }
    public static void reset() {
        initialFlags = 0;
        failingSetter = null;
        setterFailure = null;
    }
}
