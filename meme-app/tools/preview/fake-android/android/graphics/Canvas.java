package android.graphics;
import java.awt.*;
import java.awt.geom.*;
import java.util.ArrayDeque;
public class Canvas {
  final Graphics2D g; final int w,h;
  final ArrayDeque<Object[]> stack = new ArrayDeque<>();
  public Canvas(Bitmap b){ g=b.img.createGraphics(); w=b.getWidth(); h=b.getHeight();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); }
  public int save(){ stack.push(new Object[]{g.getTransform(), g.getClip()}); return stack.size(); }
  public void restore(){ Object[] s=stack.pop(); g.setTransform((AffineTransform)s[0]); g.setClip((Shape)s[1]); }
  public void translate(float x,float y){ g.translate(x,y); }
  public void rotate(float d,float px,float py){ g.rotate(Math.toRadians(d),px,py); }
  public boolean clipRect(float l,float t,float r,float b){ g.clip(new Rectangle2D.Float(l,t,r-l,b-t)); return true; }
  public boolean clipRect(RectF r){ return clipRect(r.left,r.top,r.right,r.bottom); }
  public void drawColor(int c){ AffineTransform t=g.getTransform(); g.setTransform(new AffineTransform()); g.setComposite(AlphaComposite.SrcOver); g.setColor(new java.awt.Color(c,true)); g.fillRect(0,0,w,h); g.setTransform(t); }
  void apply(Paint p){
    g.setComposite(AlphaComposite.SrcOver);
    if (p.shader!=null) g.setPaint(p.shader.awt); else g.setColor(new java.awt.Color(p.color,true));
    int cap = p.cap==Paint.Cap.ROUND?BasicStroke.CAP_ROUND:p.cap==Paint.Cap.SQUARE?BasicStroke.CAP_SQUARE:BasicStroke.CAP_BUTT;
    g.setStroke(new BasicStroke(Math.max(1f,p.stroke),cap,BasicStroke.JOIN_ROUND));
  }
  void shape(Shape s, Paint p){ apply(p); if (p.style!=Paint.Style.STROKE) g.fill(s); if (p.style!=Paint.Style.FILL) g.draw(s); }
  public void drawRect(float l,float t,float r,float b,Paint p){ shape(new Rectangle2D.Float(l,t,r-l,b-t),p); }
  public void drawRect(RectF r,Paint p){ drawRect(r.left,r.top,r.right,r.bottom,p); }
  public void drawCircle(float x,float y,float r,Paint p){ shape(new Ellipse2D.Float(x-r,y-r,2*r,2*r),p); }
  public void drawOval(RectF r,Paint p){ shape(new Ellipse2D.Float(r.left,r.top,r.right-r.left,r.bottom-r.top),p); }
  public void drawRoundRect(RectF r,float rx,float ry,Paint p){ shape(new RoundRectangle2D.Float(r.left,r.top,r.right-r.left,r.bottom-r.top,2*rx,2*ry),p); }
  public void drawLine(float x1,float y1,float x2,float y2,Paint p){ apply(p); g.draw(new Line2D.Float(x1,y1,x2,y2)); }
  public void drawArc(RectF r,float start,float sweep,boolean center,Paint p){ shape(new Arc2D.Float(r.left,r.top,r.right-r.left,r.bottom-r.top,-start,-sweep,center?Arc2D.PIE:Arc2D.OPEN),p); }
  public void drawPath(Path path,Paint p){ shape(path.p,p); }
  public void drawBitmap(Bitmap b,Rect s,RectF d,Paint p){
    java.awt.image.BufferedImage im = p!=null && p.filter instanceof LightingColorFilter ? b.lit((LightingColorFilter)p.filter) : b.img;
    float a = p==null?1:(p.color>>>24)/255f;
    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,a));
    AffineTransform t=g.getTransform();
    g.translate(d.left,d.top); g.scale((d.right-d.left)/(s.right-s.left),(d.bottom-d.top)/(s.bottom-s.top));
    g.drawImage(im,0,0,s.right-s.left,s.bottom-s.top,s.left,s.top,s.right,s.bottom,null);
    g.setTransform(t); g.setComposite(AlphaComposite.SrcOver);
  }
}
