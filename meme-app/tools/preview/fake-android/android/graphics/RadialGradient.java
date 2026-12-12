package android.graphics;
public class RadialGradient extends Shader {
  public RadialGradient(float x,float y,float r,int[] cs,float[] pos,TileMode m){
    java.awt.Color[] c = new java.awt.Color[cs.length];
    for (int i=0;i<cs.length;i++) c[i]=new java.awt.Color(cs[i],true);
    awt = new java.awt.RadialGradientPaint(x,y,r,pos,c);
  }
}
