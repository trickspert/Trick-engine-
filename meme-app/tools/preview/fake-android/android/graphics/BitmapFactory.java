package android.graphics;
import java.io.File;
public class BitmapFactory {
  public static Bitmap decodeFile(String p){ try { return new Bitmap(toArgb(javax.imageio.ImageIO.read(new File(p)))); } catch(Exception e){ return null; } }
  static java.awt.image.BufferedImage toArgb(java.awt.image.BufferedImage i){
    java.awt.image.BufferedImage o=new java.awt.image.BufferedImage(i.getWidth(),i.getHeight(),java.awt.image.BufferedImage.TYPE_INT_ARGB);
    o.getGraphics().drawImage(i,0,0,null); return o; }
  public static Bitmap decodeResource(android.content.res.Resources r, int id){
    try {
      for (java.lang.reflect.Field f : Class.forName("com.trick.chessmemes.R$drawable").getFields())
        if (f.getInt(null)==id) return decodeFile(System.getProperty("app.dir")+"/res/drawable-nodpi/"+f.getName()+".png");
    } catch(Exception e){ throw new RuntimeException(e); }
    throw new RuntimeException("no drawable "+id);
  }
}
