package android.util;

import fixture.MenuProbe;
import java.util.ArrayList;
import java.util.TreeMap;

public class SparseArray {
    private final TreeMap<Integer, Object> values = new TreeMap<>();
    public int size() { return values.size(); }
    public Object get(int key) { MenuProbe.sparseReads++; return values.get(key); }
    public Object valueAt(int index) { MenuProbe.sparseReads++; return new ArrayList<>(values.values()).get(index); }
    public void put(int key, Object value) { values.put(key, value); }
    public void remove(int key) { values.remove(key); }
}
