package android.content;
import android.content.res.*;
import java.io.File;
import java.util.*;
public class Context {
  public static final int MODE_PRIVATE = 0;
  static final Map<String, SharedPreferences> P = new HashMap<>();
  public Context getApplicationContext() { return this; }
  public Resources getResources() { return new Resources(); }
  public AssetManager getAssets() { return new AssetManager(); }
  public File getFilesDir() { File f = new File(System.getProperty("files.dir")); f.mkdirs(); return f; }
  public SharedPreferences getSharedPreferences(String n, int m) { return P.computeIfAbsent(n, k -> new SharedPreferences()); }
}
