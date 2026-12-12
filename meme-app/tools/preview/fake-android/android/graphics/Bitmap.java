package android.graphics;
import java.awt.image.BufferedImage;
public class Bitmap {
  public enum Config { ARGB_8888 }
  public enum CompressFormat { PNG }
  final BufferedImage img;
  java.util.Map<Integer, BufferedImage> filtered = new java.util.HashMap<>();
  Bitmap(BufferedImage i){img=i;}
  public int getWidth(){return img.getWidth();} public int getHeight(){return img.getHeight();}
  public static Bitmap createBitmap(int w,int h,Config c){ return new Bitmap(new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB)); }
  public boolean compress(CompressFormat f,int q,java.io.OutputStream o){ try { javax.imageio.ImageIO.write(img,"png",o); return true;} catch(Exception e){return false;} }
  BufferedImage lit(LightingColorFilter f){
    return filtered.computeIfAbsent(f.mul*31+f.add, k -> {
      BufferedImage o = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_ARGB);
      for (int y=0;y<img.getHeight();y++) for (int x=0;x<img.getWidth();x++){
        int c=img.getRGB(x,y), a=c>>>24; int r=0;
        for (int s=0;s<24;s+=8){ int ch=(c>>s)&255; int m=(f.mul>>s)&255, ad=(f.add>>s)&255; r|=Math.min(255,ch*m/255+ad)<<s; }
        o.setRGB(x,y,(a<<24)|r);
      }
      return o;
    });
  }
}
