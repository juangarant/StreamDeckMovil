package android.net.wifi;
/** El wifi del móvil: tarda un momento en encenderse y en apagarse. */
public class WifiManager {
    public static volatile boolean on;
    public boolean isWifiEnabled() { return on; }
    public int getWifiState() { return on ? 3 : 1; }
    public boolean setWifiEnabled(boolean v) { new Thread(() -> { try { Thread.sleep(300); } catch (InterruptedException e) { return; } on = v; }).start(); return true; }
}
