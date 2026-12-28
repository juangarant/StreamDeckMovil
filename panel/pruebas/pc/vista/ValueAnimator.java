package android.animation;
import android.view.View;
import java.util.*;
public class ValueAnimator extends Animator {
    public interface AnimatorUpdateListener { void onAnimationUpdate(ValueAnimator a); }
    private float a, b, v; private long t0, ms; private final List<AnimatorUpdateListener> upd = new ArrayList<>(); private final List<AnimatorListener> end = new ArrayList<>();
    public static boolean on = true; public static boolean areAnimatorsEnabled() { return on; }
    public static ValueAnimator ofFloat(float... f) { ValueAnimator x = new ValueAnimator(); x.a = f[0]; x.b = f[1]; return x; }
    public void frame(long now) { if (!View.running.contains(this)) return; float t = ms == 0 ? 1 : Math.min(1f, (now - t0) / (float) ms); v = t == 1 ? b : a + (b - a) * t; for (AnimatorUpdateListener l : upd) l.onAnimationUpdate(this); if (t == 1) stop(); }
    private void stop() { if (View.running.remove(this)) for (AnimatorListener l : end) l.onAnimationEnd(this); }
    @Override public void start() { t0 = View.now; View.running.add(this); frame(t0); }
    @Override public void cancel() { stop(); }
    public Object getAnimatedValue() { return v; }
    public void addUpdateListener(AnimatorUpdateListener l) { upd.add(l); }
    @Override public void addListener(AnimatorListener l) { end.add(l); }
    @Override public ValueAnimator setDuration(long d) { ms = d; return this; }
    @Override public long getDuration() { return ms; }
    @Override public long getStartDelay() { return 0; }
    @Override public void setStartDelay(long d) {}
    @Override public void setInterpolator(TimeInterpolator i) {}
    @Override public boolean isRunning() { return View.running.contains(this); }
}
