package android.graphics;
/** Una imagen sin puntos: lo que mide y si se ha pedido hacerla. */
public class Bitmap { public enum Config { ARGB_8888 }
    public static int made; private final int w, h;
    private Bitmap(int w, int h) { this.w = w; this.h = h; }
    public static Bitmap createBitmap(int w, int h, Config c) { made++; return new Bitmap(w, h); }
    public int getWidth() { return w; }
    public int getHeight() { return h; }
}
