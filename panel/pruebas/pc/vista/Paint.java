package android.graphics;
public class Paint { public Paint() {} public void setFilterBitmap(boolean b) {} public boolean isFilterBitmap() { return true; }
    public enum Align { LEFT, CENTER, RIGHT }
    public enum Style { FILL, STROKE, FILL_AND_STROKE }
    public enum Cap { BUTT, ROUND, SQUARE }
    private float size = 12; private Shader sh;
    public Paint(int flags) {}
    public void setTextAlign(Align a) {}
    public void setStyle(Style s) {}
    public void setStrokeCap(Cap c) {}
    public enum Join { MITER, ROUND, BEVEL }
    public void setStrokeJoin(Join j) {}
    public Xfermode setXfermode(Xfermode x) { return x; }
    public Xfermode getXfermode() { return null; }
    public ColorFilter setColorFilter(ColorFilter f) { return f; }
    public Typeface setTypeface(Typeface t) { return t; }
    public void setColor(int c) {}
    public void setAlpha(int a) {}
    public void setStrokeWidth(float w) { size = w; }
    public float getStrokeWidth() { return size; }
    public void setShadowLayer(float r, float x, float y, int c) {}
    public void clearShadowLayer() {}
    public void setTextSize(float s) { size = s; }
    public float getTextSize() { return size; }
    public float measureText(String s) { return s.length() * size * 0.55f; }
    public Shader setShader(Shader s) { return sh = s; }
    public Shader getShader() { return sh; }
}
