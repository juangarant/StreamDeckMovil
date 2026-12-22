package android.net;
public class ConnectivityManager {
    public Network[] getAllNetworks() { return android.net.wifi.WifiManager.on ? new Network[] { new Network() } : new Network[0]; }
    public NetworkCapabilities getNetworkCapabilities(Network n) { return new NetworkCapabilities(); }
}
