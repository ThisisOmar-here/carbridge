package android.database;
import java.util.*;
public class MatrixCursor implements Cursor {
    public final List<Object[]> rows=new ArrayList<>();
    final int length;
    public MatrixCursor(String[] columns){length=columns.length;}
    public void addRow(Object[] row){if(row.length!=length)throw new AssertionError();rows.add(row);}
}
