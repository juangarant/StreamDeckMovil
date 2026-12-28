package android.view;
import java.util.*;
/** Lo justo de Android para probar los toques de DeckView: un reloj propio y los avisos pendientes. */
public class View {
    public static long now = 1000;
    private static final List<Object[]> due = new ArrayList<>(); // {cuándo, qué}
    private static final List<Runnable> posted = new ArrayList<>();
    public static final List<android.animation.ValueAnimator> running = new ArrayList<>();
    /** Pasa el tiempo, fotograma a fotograma. */
    public static void tick(long ms) {
        for (long end = now + ms; now < end; ) {
            now = Math.min(end, now + 8);
            List<Runnable> fresh; synchronized (posted) { fresh = new ArrayList<>(posted); posted.clear(); }
            for (Runnable r : fresh) r.run();
            for (Object[] d; (d = due.stream().filter(x -> (Long) x[0] <= now).min(Comparator.comparingLong(x -> (Long) x[0])).orElse(null)) != null; ) { due.remove(d); ((Runnable) d[1]).run(); }
            for (android.animation.ValueAnimator a : new ArrayList<>(running)) a.frame(now);
        }
    }
    private final android.content.res.Resources res = new android.content.res.Resources();
    private int w, h;
    public int frames;
    private final android.content.Context ctx;
    public View(android.content.Context c) { ctx = c; }
    public void size(int w, int h) { this.w = w; this.h = h; onSizeChanged(w, h, 0, 0); }
    public final int getWidth() { return w; }
    public final int getHeight() { return h; }
    public android.content.res.Resources getResources() { return res; }
    public final android.content.Context getContext() { return ctx; }
    public void invalidate() {}
    public void postInvalidate() {}
    public void postInvalidateOnAnimation() { frames++; }
    public void postInvalidateDelayed(long ms) { frames++; }
    /** También desde otros hilos (los fondos se dibujan aparte): esos avisos llegan cuando pasa el tiempo. */
    public boolean post(Runnable r) { synchronized (posted) { posted.add(r); } return true; }
    public boolean postDelayed(Runnable r, long ms) { due.add(new Object[] { now + ms, r }); return true; }
    public boolean removeCallbacks(Runnable r) { return due.removeIf(d -> d[1] == r); }
    public boolean performHapticFeedback(int c) { return true; }
    public void setHapticFeedbackEnabled(boolean b) {}
    public final void requestUnbufferedDispatch(MotionEvent e) {}
    public boolean onTouchEvent(MotionEvent e) { return false; }
    protected void onDraw(android.graphics.Canvas c) {}
    protected void onSizeChanged(int w, int h, int ow, int oh) {}
    protected void onDetachedFromWindow() {}
}
