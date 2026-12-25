package android.net;
import java.io.IOException;
import java.net.*;
/** Lo que se pide a GitHub lo contesta la propia prueba. */
public class Network {
    public static volatile String github = "";
    public URLConnection openConnection(URL u) throws IOException { return new URL(github + u.getPath() + (u.getQuery() == null ? "" : "?" + u.getQuery())).openConnection(); }
    public javax.net.SocketFactory getSocketFactory() { return javax.net.SocketFactory.getDefault(); }
    public InetAddress getByName(String h) throws UnknownHostException { return InetAddress.getByName(h); }
}
