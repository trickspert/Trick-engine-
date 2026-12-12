package android.media;
import android.content.Context;
public class SoundPool {
  public static int plays;
  int next = 1;
  public int load(Context c, int res, int pr){ return next++; }
  public int play(int id, float l, float r, int p, int loop, float rate){ plays++; return 1; }
  public static class Builder {
    public Builder setMaxStreams(int n){return this;} public Builder setAudioAttributes(AudioAttributes a){return this;}
    public SoundPool build(){return new SoundPool();}
  }
}
