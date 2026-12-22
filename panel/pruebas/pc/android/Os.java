package android.system;
import java.io.FileDescriptor;
import java.util.*;
/** El teclado USB visto desde el núcleo: acepta un informe y, hasta que el ordenador lo recoge, dice EAGAIN. */
public final class Os {
    /** El ordenador está en reposo: no recoge nada (el informe aceptado se queda esperando). */
    public static volatile boolean asleep;
    private static final Map<FileDescriptor, String> open = new IdentityHashMap<>();
    private static final Map<String, String> pending = new HashMap<>();
    private static final Map<String, StringBuilder> got = new HashMap<>();
    public static synchronized FileDescriptor open(String p, int f, int m) { FileDescriptor d = new FileDescriptor(); open.put(d, p); return d; }
    public static synchronized int write(FileDescriptor d, byte[] b, int o, int n) throws ErrnoException {
        String p = open.get(d); collect(p);
        if (pending.containsKey(p)) throw new ErrnoException("write", OsConstants.EAGAIN);
        StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02x", x)); pending.put(p, s.toString()); return n;
    }
    public static synchronized void close(FileDescriptor d) { open.remove(d); }
    /** Lo que ha recogido el ordenador, en orden. */
    public static synchronized String collect(String p) { if (!asleep && pending.containsKey(p)) got.computeIfAbsent(p, k -> new StringBuilder()).append(pending.remove(p)).append(' '); return got.getOrDefault(p, new StringBuilder()).toString().trim(); }
}
