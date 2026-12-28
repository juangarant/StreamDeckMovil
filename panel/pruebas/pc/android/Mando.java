package android.net;
import java.io.*;
import java.net.*;
/** Como la conexión de Android, que admite PATCH (la de un ordenador, no): aquí viaja como POST y lo dice en «X-Metodo». */
public class Mando extends HttpURLConnection {
    private final HttpURLConnection c; private String m = "GET";
    Mando(URL u) throws IOException { super(u); c = (HttpURLConnection) u.openConnection(); }
    @Override public void setRequestMethod(String s) throws ProtocolException { m = s; if (s.equals("PATCH")) { c.setRequestMethod("POST"); c.setRequestProperty("X-Metodo", s); } else c.setRequestMethod(s); }
    @Override public String getRequestMethod() { return m; }
    @Override public void setConnectTimeout(int t) { c.setConnectTimeout(t); }
    @Override public void setReadTimeout(int t) { c.setReadTimeout(t); }
    @Override public void setInstanceFollowRedirects(boolean b) { c.setInstanceFollowRedirects(b); }
    @Override public void setRequestProperty(String k, String v) { c.setRequestProperty(k, v); }
    @Override public void setDoOutput(boolean b) { c.setDoOutput(b); }
    @Override public OutputStream getOutputStream() throws IOException { return c.getOutputStream(); }
    @Override public int getResponseCode() throws IOException { return c.getResponseCode(); }
    @Override public InputStream getInputStream() throws IOException { return c.getInputStream(); }
    @Override public InputStream getErrorStream() { return c.getErrorStream(); }
    @Override public long getContentLengthLong() { return c.getContentLengthLong(); }
    @Override public String getHeaderField(String k) { return c.getHeaderField(k); }
    @Override public void connect() throws IOException { c.connect(); }
    @Override public void disconnect() { c.disconnect(); }
    @Override public boolean usingProxy() { return c.usingProxy(); }
}
