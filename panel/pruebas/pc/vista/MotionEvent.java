package android.view;
public class MotionEvent {
    private final int action, index; private final int[] ids; private final float[] xy;
    public MotionEvent(int action, int index, int[] ids, float[] xy) { this.action = action; this.index = index; this.ids = ids; this.xy = xy; }
    public int getActionMasked() { return action; }
    public int getActionIndex() { return index; }
    public int getPointerCount() { return ids.length; }
    public int getPointerId(int i) { return ids[i]; }
    public float getX(int i) { return xy[2 * i]; }
    public float getY(int i) { return xy[2 * i + 1]; }
    public float getX() { return xy[0]; }
    public float getY() { return xy[1]; }
}
