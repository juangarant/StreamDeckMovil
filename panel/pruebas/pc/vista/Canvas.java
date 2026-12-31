package android.graphics;
public class Canvas { public boolean isHardwareAccelerated() { return false; }
    public Canvas() {}
    public Canvas(Bitmap b) {}
    public void rotate(float g) {}
    public void drawOval(float a, float b, float c, float d, Paint p) {}
    public void drawColor(int c) {}
    public int save() { return 1; }
    public void restore() {}
    public void translate(float x, float y) {}
    public void scale(float x, float y) {}
    public final void scale(float x, float y, float cx, float cy) {}
    public int saveLayer(RectF r, Paint p) { return 1; }
    public int saveLayerAlpha(RectF r, int a) { return 1; }
    public void restoreToCount(int n) {}
    public void drawRect(float a, float b, float c, float d, Paint p) {}
    public static java.util.ArrayList<float[]> rects; public void drawRect(RectF r, Paint p) { if (rects != null) rects.add(new float[] { r.left, r.top, r.right, r.bottom }); }
    public void drawRoundRect(float a, float b, float c, float d, float x, float y, Paint p) {}
    public void drawRoundRect(RectF r, float x, float y, Paint p) {}
    public void drawCircle(float x, float y, float r, Paint p) {}
    public void drawLine(float a, float b, float c, float d, Paint p) {}
    public static int paths; public void drawPath(Path p, Paint q) { paths++; }
    public boolean clipPath(Path p) { return true; }
    public void drawBitmap(Bitmap b, Rect s, RectF d, Paint p) {}
    public static final java.util.ArrayList<String> texts = new java.util.ArrayList<>(); public void drawText(String s, float x, float y, Paint p) { if (texts.size() < 1000) texts.add(s); }
}
