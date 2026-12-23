package android.content;
public class ContentResolver {
    public static int notified;
    public void notifyChange(android.net.Uri uri,android.database.ContentObserver observer){notified++;}
}
