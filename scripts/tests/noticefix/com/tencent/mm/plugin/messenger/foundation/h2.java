package com.tencent.mm.plugin.messenger.foundation;

import com.tencent.mm.storage.g9;
import gp3.c4;

/** Each instance owns a different account-bound 8.0.80 storage fixture. */
public class h2 implements c4 {
    public g9 storage;
    public int storageGetterCalls;
    public h2(g9 storage) { this.storage = storage; }
    public g9 Oj() { storageGetterCalls++; return storage; }
}
