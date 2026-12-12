package android.graphics;
public class Paint {
  public static final int ANTI_ALIAS_FLAG=1, FILTER_BITMAP_FLAG=2;
  public enum Style { FILL, STROKE, FILL_AND_STROKE }
  public enum Cap { BUTT, ROUND, SQUARE }
  int color=0xFF000000; Style style=Style.FILL; float stroke=0; Cap cap=Cap.BUTT; Shader shader; ColorFilter filter;
  public Paint(){} public Paint(int flags){}
  public void setColor(int c){color=c;} public int getColor(){return color;}
  public void setAlpha(int a){ a=Math.max(0,Math.min(255,a)); color=(color&0xFFFFFF)|(a<<24);} public int getAlpha(){return color>>>24;}
  public void setStyle(Style s){style=s;} public void setStrokeWidth(float w){stroke=w;} public void setStrokeCap(Cap c){cap=c;}
  public Shader setShader(Shader s){shader=s;return s;} public ColorFilter setColorFilter(ColorFilter f){filter=f;return f;}
}
