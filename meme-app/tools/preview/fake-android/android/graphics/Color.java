package android.graphics;
public class Color {
  public static final int WHITE = 0xFFFFFFFF;
  public static int parseColor(String s){
    if (!s.startsWith("#")) throw new IllegalArgumentException("Unknown color");
    long v = Long.parseLong(s.substring(1), 16);
    if (s.length()==7) v |= 0xFF000000L; else if (s.length()!=9) throw new IllegalArgumentException("Unknown color");
    return (int)v;
  }
}
