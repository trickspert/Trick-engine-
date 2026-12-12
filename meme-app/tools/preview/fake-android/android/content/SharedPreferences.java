package android.content;
import java.util.*;
public class SharedPreferences {
  final Map<String,Object> m = new HashMap<>();
  public boolean getBoolean(String k, boolean d){ Object o=m.get(k); return o==null?d:(Boolean)o; }
  public int getInt(String k, int d){ Object o=m.get(k); return o==null?d:(Integer)o; }
  public float getFloat(String k, float d){ Object o=m.get(k); return o==null?d:(Float)o; }
  public Editor edit(){ return new Editor(); }
  public class Editor {
    public Editor putBoolean(String k, boolean v){ m.put(k,v); return this; }
    public Editor putInt(String k, int v){ m.put(k,v); return this; }
    public Editor putFloat(String k, float v){ m.put(k,v); return this; }
    public void apply(){}
  }
}
