package android.database;

/** The public Cursor operations used by the actual query/cursorValue and Store. */
public interface Cursor {
    int FIELD_TYPE_NULL=0, FIELD_TYPE_INTEGER=1, FIELD_TYPE_FLOAT=2,
            FIELD_TYPE_STRING=3, FIELD_TYPE_BLOB=4;
    String[] getColumnNames();
    int getColumnIndex(String name);
    boolean moveToFirst();
    boolean moveToNext();
    int getType(int index);
    long getLong(int index);
    int getInt(int index);
    double getDouble(int index);
    String getString(int index);
    byte[] getBlob(int index);
    void close();
}
