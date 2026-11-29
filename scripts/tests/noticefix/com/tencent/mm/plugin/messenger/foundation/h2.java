package com.tencent.mm.plugin.messenger.foundation;

import com.tencent.mm.storage.f9;
import tn3.c4;

/** Each instance owns a different account-bound storage fixture. */
public class h2 implements c4 {
    public f9 storage;
    public int storageGetterCalls;
    public h2(f9 storage) { this.storage = storage; }
    public f9 lj() { storageGetterCalls++; return storage; }
}
