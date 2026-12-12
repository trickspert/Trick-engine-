package android.content.res;
import java.io.*;
public class AssetManager {
  static File root(){ return new File(System.getProperty("app.dir"), "assets"); }
  public String[] list(String p) throws IOException { return new File(root(), p).list(); }
  public InputStream open(String p) throws IOException { return new FileInputStream(new File(root(), p)); }
}
