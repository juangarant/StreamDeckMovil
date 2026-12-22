package android.content.res;
import java.io.*;
public final class AssetManager implements AutoCloseable { public InputStream open(String n) throws IOException { for (String d : System.getProperty("recursos").split(":")) { File f=new File(d, n); if (f.exists()) return new FileInputStream(f); } throw new FileNotFoundException(n); } public void close(){} }
