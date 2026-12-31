import android.graphics.Canvas;
import android.view.*;
import java.lang.reflect.Method;
import java.util.*;
import kotlin.Unit;
import org.sdm.panel.*;

/** Los toques en el panel (DeckView): uno y varios dedos, carpetas, cambios de página y de configuración a mitad. */
public class Toques {
    static int bad; static DeckView v; static final List<String> log = new ArrayList<>(); static final TreeMap<Integer, float[]> fingers = new TreeMap<>();
    static final int W = 800, H = 400;
    static void check(boolean ok, String what) { System.out.println((ok ? "  ✓ " : "  ✗ ") + what + (ok ? "" : "  " + log)); if (!ok) bad++; }
    static String key(int pos, String action) { return "{\"pos\":" + pos + ",\"label\":\"T" + pos + "\",\"action\":" + action + "}"; }
    static final String CONF = "{\"cols\":5,\"rows\":3,\"pages\":[" +
        "{\"name\":\"Carpeta\",\"folder\":true,\"keys\":[" + key(0, "{\"type\":\"media\"}") + "," + key(7, "{\"type\":\"media\"}") + "]}," +
        "{\"name\":\"A\",\"keys\":[" + key(0, "{\"type\":\"hotkey\",\"hold\":true}") + "," + key(1, "{\"type\":\"page\",\"to\":3}") + "," + key(2, "{\"type\":\"folder\",\"page\":1}") + "," +
            key(3, "{\"type\":\"media\",\"doble\":{\"type\":\"media\"}}") + "," + key(4, "{\"type\":\"media\",\"mantener\":{\"type\":\"media\"}}") + "," + key(5, "{\"type\":\"media\",\"confirm\":true}") + "," + key(6, "{\"type\":\"media\"}") + "," + key(7, "{\"type\":\"media\"}") + "]}," +
        "{\"name\":\"B\",\"keys\":[" + key(0, "{\"type\":\"page\",\"to\":\"back\"}") + "," + key(1, "{\"type\":\"media\"}") + "]}," +
        "{\"name\":\"C\",\"keys\":[]}]}";
    static Deck deck(String s) { return Deck.Companion.parse(s); }
    /** La misma configuración, vestida de otra manera. La página B, siempre con su propio fondo. */
    static String con(String aspecto) { return "{\"aspecto\":" + aspecto + ",\"fotos\":{\"f\":\"data:image/jpeg;base64,AAAA\"}," + CONF.substring(1).replace("{\"name\":\"B\",", "{\"name\":\"B\",\"fondo\":" + CLARO + ","); }
    static final String CLARO = "{\"id\":\"c\",\"c\":[\"#ffd3e6\",\"#c9e6ff\"],\"a\":120,\"luces\":[[0.1,0.1,0.5,0.8,\"#ffffff\",0.5]],\"trama\":[\"petalos\",\"#ffffff\",0.5],\"b\":\"#e5ddfb\"}",
        NOCHE = "{\"id\":\"n\",\"c\":[\"#0a0f2c\"],\"trama\":[\"estrellas\",\"#ffffff\",0.8],\"b\":\"#0a0f2c\"}", FOTO = "{\"foto\":\"f\",\"velo\":0.3,\"b\":\"#807060\"}";
    static final String[] VESTIDOS = { con("{\"estilo\":\"cristal\",\"forma\":\"redonda\",\"letra\":\"redonda\",\"fondo\":" + CLARO + "}"), con("{\"estilo\":\"neon\",\"separacion\":\"amplia\",\"letra\":\"pixel\",\"nombres\":\"no\",\"fondo\":" + NOCHE + "}"),
        con("{\"estilo\":\"sobria\",\"colores\":\"pastel\",\"nombres\":\"grandes\",\"huecos\":false,\"fondo\":" + FOTO + "}"), con("{\"estilo\":\"plana\",\"forma\":\"recta\",\"separacion\":\"junta\",\"colores\":\"uno\",\"color\":\"#E2A400\"}"), con("{\"colores\":\"oscuros\",\"fondo\":" + CLARO + "}") };

    static void fresh() {
        for (Integer i : new ArrayList<>(fingers.keySet())) up(i);
        View.tick(2000); log.clear(); v = new DeckView(new android.content.ContextWrapper(null)); v.setDeck(deck(CONF)); v.size(W, H);
        v.setOnDown((p, k) -> { log.add("pulsa " + p + ":" + k.getPos()); Integer g = k.getGotoPage(); if (g != null) { if (g == Key.BACK) v.back(); else v.showPage(g); } return Unit.INSTANCE; });
        v.setOnUp((p, k) -> { log.add("suelta " + p + ":" + k.getPos()); return Unit.INSTANCE; });
        v.setLogicOf((p, k) -> { org.json.JSONObject a = k.getAction(); return (a.has("doble") ? 1 : 0) | (a.has("mantener") ? 2 : 0); });
        v.setOnLogic((p, k, w) -> { log.add(w + " " + p + ":" + k.getPos()); return Unit.INSTANCE; });
        v.setNeedsConfirm((p, k) -> k.getAction().optBoolean("confirm"));
        v.setOnEdit(() -> { log.add("editar"); return Unit.INSTANCE; }); v.setOnKioskMenu(() -> { log.add("menú"); return Unit.INSTANCE; });
        v.setOnWake(() -> { v.setSleeping(false); log.add("despierta"); return Unit.INSTANCE; });
        draw();
    }
    static void draw() { try { Method m = DeckView.class.getDeclaredMethod("onDraw", Canvas.class); m.setAccessible(true); m.invoke(v, new Canvas()); } catch (Exception e) { throw new RuntimeException(e.getCause() == null ? e : e.getCause()); } }
    static void send(int action, int id) {
        int[] ids = fingers.keySet().stream().mapToInt(i -> i).toArray(); float[] xy = new float[ids.length * 2]; int at = 0;
        for (int i = 0; i < ids.length; i++) { float[] p = fingers.get(ids[i]); xy[2 * i] = p[0]; xy[2 * i + 1] = p[1]; if (ids[i] == id) at = i; }
        v.onTouchEvent(new MotionEvent(action, at, ids, xy));
    }
    static void down(int id, float x, float y) { fingers.put(id, new float[] { x, y }); send(fingers.size() == 1 ? 0 : 5, id); }
    static void up(int id) { send(fingers.size() == 1 ? 1 : 6, id); fingers.remove(id); }
    static void move(int id, float x, float y) { fingers.put(id, new float[] { x, y }); send(2, id); }
    /** Centro de una tecla de la página (o de la carpeta abierta). */
    static float[] at(int pos, boolean folder) {
        float l = folder ? W * 0.13f : 0, t = folder ? H * 0.17f : 26, r = folder ? W - l : W, b = folder ? H - 26 - H * 0.09f : H - 26, g = 8, cw = (r - l - g * 6) / 5, ch = (b - t - g * 4) / 3;
        return new float[] { l + g + (pos % 5) * (cw + g) + cw / 2, t + g + (pos / 5) * (ch + g) + ch / 2 };
    }
    static void press(int id, int pos) { float[] p = at(pos, false); down(id, p[0], p[1]); }
    static void tap(int pos) { press(0, pos); View.tick(60); up(0); }
    static boolean clean() throws Exception {
        for (String n : new String[] { "pressed", "downAt", "logic", "waiting", "confirmAt", "holdRing", "slides" }) { java.lang.reflect.Field f = DeckView.class.getDeclaredField(n); f.setAccessible(true); if (!((Map<?, ?>) f.get(v)).isEmpty()) { log.add("queda en " + n); return false; } }
        return true;
    }
    static boolean is(String... w) { return log.equals(Arrays.asList(w)); }

    public static void main(String[] x) throws Exception {
        fresh(); check(v.getPage() == 1, "si la primera página es una carpeta, se empieza en la principal");
        tap(6); check(is("pulsa 1:6", "suelta 1:6") && clean(), "tocar una tecla");
        fresh(); press(0, 6); up(0); check(is("pulsa 1:6", "suelta 1:6"), "un toque muy corto también llega");
        fresh(); tap(1); boolean b = v.getPage() == 2; tap(0); View.tick(1000); draw(); v.frames = 0; draw();
        check(b && v.getPage() == 1 && clean() && v.frames == 0, "ir a otra página y volver: la tecla no se queda dibujada como pulsada");
        fresh(); press(0, 0); View.tick(100); v.showPage(2); View.tick(300); up(0); check(is("pulsa 1:0", "suelta 1:0") && clean(), "si cambia la página sola con una tecla mantenida, al levantar el dedo se suelta");
        fresh(); press(0, 0); View.tick(100); v.setDeck(deck(CONF)); View.tick(300); up(0); check(is("pulsa 1:0", "suelta 1:0") && clean(), "y si se guarda desde el editor");
        fresh(); press(0, 3); View.tick(20); press(1, 6); View.tick(100); up(1); up(0); View.tick(500); check(is() && clean(), "dos dedos (gesto): no se pulsa ni se suelta nada");
        fresh(); v.setSwipePages(false); press(0, 0); press(1, 0); up(0); View.tick(100); draw(); boolean dos = is("pulsa 1:0", "pulsa 1:0"); up(1); check(dos && is("pulsa 1:0", "pulsa 1:0", "suelta 1:0") && clean(), "dos dedos en la misma tecla: sigue pulsada hasta levantar el último");
        fresh(); v.setSwipePages(false); press(0, 0); press(1, 6); up(0); boolean una = is("pulsa 1:0", "pulsa 1:6", "suelta 1:0"); up(1); check(una && log.get(3).equals("suelta 1:6") && clean(), "dos teclas a la vez: cada una se suelta con su dedo");
        fresh(); tap(3); View.tick(50); tap(3); View.tick(500); check(is("double 1:3") && clean(), "doble toque");
        fresh(); tap(3); View.tick(500); check(is("tap 1:3"), "un toque en una tecla con doble toque");
        fresh(); press(0, 4); View.tick(600); up(0); View.tick(500); check(is("hold 1:4") && clean(), "mantener pulsado");
        fresh(); press(0, 5); View.tick(200); up(0); View.tick(900); boolean n = is(); press(0, 5); View.tick(800); up(0); check(n && is("pulsa 1:5", "suelta 1:5") && clean(), "las delicadas hay que mantenerlas");
        fresh(); v.back(); check(v.getPage() == 1 && v.getFolder() == null, "«Volver» sin página anterior no abre la carpeta");
        fresh(); v.showPage(2); v.showPage(3); v.back(); int a1 = v.getPage(); v.back(); int a2 = v.getPage(); v.back(); check(a1 == 2 && a2 == 1 && v.getPage() == 1, "«Volver» deshace el camino");
        fresh(); v.showPage(2); v.showPage(3); v.setDeck(deck(CONF.replace(",{\"name\":\"C\",\"keys\":[]}", ""))); v.back(); View.tick(300); draw(); check(v.getPage() == 1 || v.getPage() == 2, "al borrar una página, «Volver» no va a la que ya no está");
        fresh(); down(0, 60, H - 10); View.tick(100); up(0); boolean e1 = is("editar"); log.clear(); down(0, 60, H - 10); press(1, 6); View.tick(100); up(1); up(0); View.tick(11_000); check(e1 && !log.contains("editar") && !log.contains("menú"), "«Editar»: con un dedo sí, con dos no");
        fresh(); down(0, 60, H - 10); View.tick(10_100); up(0); check(is("menú"), "«Editar» 10 segundos: menú del kiosco");
        fresh(); v.setDeck(deck("{\"cols\":5,\"rows\":3,\"pages\":[{\"name\":\"Uno\",\"keys\":[]}]}")); draw(); down(0, W / 2f, H / 2f); View.tick(60); up(0); boolean e2 = is("editar") && clean(); log.clear(); tap(0); check(e2 && is() && clean(), "en una página vacía, tocar el cartel abre el editor (y fuera de él, nada)");
        fresh(); tap(2); View.tick(400); boolean o = v.getFolder() != null; float[] f = at(7, true); down(0, f[0], f[1]); View.tick(60); up(0); boolean in = is("pulsa 0:7", "suelta 0:7"); log.clear();
        down(0, 20, 200); up(0); View.tick(60); draw(); tap(6); View.tick(400); check(o && in && is("pulsa 1:6", "suelta 1:6") && v.getFolder() == null && clean(), "carpeta: abrir, pulsar dentro, cerrar tocando fuera y seguir en la página sin esperar");
        fresh(); tap(2); v.closeFolder(true); v.openFolder(0, null); View.tick(1000); check(v.getFolder() != null, "cerrar una carpeta y abrirla enseguida: queda abierta"); v.back(); View.tick(300); check(v.getFolder() == null && v.getPage() == 1, "«Volver» la cierra");
        fresh(); down(0, 600, 200); down(1, 640, 200); move(0, 400, 200); move(1, 440, 200); up(1); up(0); View.tick(300); check(v.getPage() == 2 && is() && clean(), "deslizar con dos dedos cambia de página");
        fresh(); v.setSleeping(true); tap(6); boolean s = is("despierta"); tap(6); check(s && log.size() == 3, "salvapantallas: el primer toque solo despierta");
        // Mezclador: la tecla 2 (alta) y la 8 (ancha)
        String mix = "{\"cols\":5,\"rows\":3,\"pages\":[{\"name\":\"M\",\"keys\":[{\"pos\":2,\"h\":3,\"action\":{\"type\":\"obs\",\"request\":\"VolumeSlider\",\"data\":{\"inputName\":\"Mic\"}}},{\"pos\":8,\"w\":2,\"action\":{\"type\":\"volume\",\"app\":\"spotify\",\"name\":\"Spotify\"}}," + key(5, "{\"type\":\"media\"}") + "]},{\"name\":\"N\",\"keys\":[]}]}";
        float[] vol = { -1 }; Runnable mesa = () -> { fresh(); v.setDeck(deck(mix)); v.showPage(0); View.tick(500); v.setStates(new HashMap<>(Map.of("0:2", new KeyState(false, null, null, false, 0.5f), "0:8", new KeyState(false, null, null, false, 0.5f)))); v.setOnSlide((p, k, q) -> { log.add("vol " + k.getPos()); vol[0] = q; return Unit.INSTANCE; }); vol[0] = -1; draw(); };
        float[] c2 = at(2, false), c7 = at(7, false), c8 = at(8, false);
        mesa.run(); down(0, c7[0], c7[1]); move(0, c7[0], c7[1] - 50); draw(); boolean sube = vol[0] > 0.55f && vol[0] < 0.7f; move(0, c7[0], c7[1] - 2000); boolean tope = vol[0] == 1f; move(0, c7[0], c7[1] + 2000); boolean cero = vol[0] == 0f; up(0); draw(); check(sube && tope && cero && !log.contains("pulsa 0:2") && clean(), "mezclador: arrastrar sube y baja, sin pasarse ni silenciar");
        mesa.run(); down(0, c8[0], c8[1]); move(0, c8[0] + 80, c8[1]); up(0); check(vol[0] > 0.6f && !log.contains("pulsa 0:8") && clean(), "mezclador ancho: de lado");
        mesa.run(); down(0, c7[0], c7[1]); move(0, c7[0] + 2, c7[1] - 3); View.tick(80); up(0); check(is("pulsa 0:2", "suelta 0:2") && clean(), "un toque en el mezclador silencia");
        mesa.run(); down(0, c7[0], c7[1]); move(0, c7[0] + 60, c7[1]); up(0); check(is() && clean(), "un dedo que se va de lado no hace nada");
        mesa.run(); down(0, c7[0], c7[1]); move(0, c7[0], c7[1] - 30); down(1, c8[0], c8[1]); move(1, c8[0] + 40, c8[1]); up(1); up(0); check(log.contains("vol 2") && log.contains("vol 8") && v.getPage() == 0 && clean(), "dos mezcladores a la vez, uno con cada dedo");
        mesa.run(); down(0, c7[0], c7[1]); down(1, c8[0], c8[1]); move(0, c7[0] - 200, c7[1]); move(1, c8[0] - 200, c8[1]); up(1); up(0); check(v.getPage() == 1 && is() && clean(), "con dos dedos a la vez se cambia de página, no el volumen");
        mesa.run(); down(0, c7[0], c7[1]); move(0, c7[0], c7[1] - 30); v.setAlert("Se pierden fotogramas"); draw(); send(3, 0); fingers.clear(); check(clean(), "si Android quita los toques arrastrando, no queda nada");
        mesa.run(); v.setStates(new HashMap<>()); down(0, c7[0], c7[1]); View.tick(60); up(0); check(is("pulsa 0:2", "suelta 0:2") && clean(), "sin OBS, es una tecla normal (y dice por qué no va)");
        // La página de volúmenes, llena: arrastrar, tocar y dejar el dedo en un hueco. Y vacía: el cartel no abre nada.
        VolumePages lleno = new VolumePages(); Deck vs = deck("{\"cols\":5,\"rows\":3,\"pages\":[{\"id\":\"v\",\"name\":\"V\",\"volumenes\":true,\"keys\":[]},{\"id\":\"n\",\"name\":\"N\",\"keys\":[]}]}"); java.util.function.IntFunction<List<PcData.App>> suenan = cuantos -> { List<PcData.App> l = new ArrayList<>(); for (int i = 0; i < cuantos; i++) l.add(new PcData.App("p" + i, "Programa " + i, new KeyState(false, null, null, false, 0.5f))); return l; };
        Runnable pag = () -> { fresh(); v.setDeck(lleno.fill(vs, suenan.apply(2))); v.showPage(0); View.tick(500); v.setStates(new HashMap<>(Map.of("0:0", new KeyState(false, null, "50 %", false, 0.5f), "0:1", new KeyState(false, null, "50 %", true, 0.5f)))); v.setOnSlide((p, k, q) -> { log.add("vol " + k.getPos()); vol[0] = q; return Unit.INSTANCE; }); vol[0] = -1; draw(); };
        float[] c5 = at(5, false), c6 = at(9, false);
        pag.run(); down(0, c5[0], c5[1]); move(0, c5[0], c5[1] - 50); draw(); boolean mueve = vol[0] > 0.55f && vol[0] < 0.7f; boolean dedo = v.getTouching(); up(0); check(mueve && dedo && !v.getTouching() && clean(), "página de volúmenes: arrastrar lo sube");
        pag.run(); down(0, c6[0], c6[1]); View.tick(80); up(0); check(is("pulsa 0:1", "suelta 0:1") && clean(), "un toque silencia");
        pag.run(); down(0, c5[0], c5[1]); move(0, c5[0], c5[1] - 20); v.setDeck(lleno.fill(vs, suenan.apply(7))); draw(); move(0, c5[0], c5[1] - 60); boolean sigue = vol[0] > 0.6f; up(0); draw(); check(sigue && clean(), "si llega otro programa con el dedo puesto, se sigue moviendo el mismo");
        pag.run(); boolean llenan = true; for (int i = 0; i < 15; i++) { log.clear(); float[] c = at(i, false); if (i % 5 == 2) c[0] += 30; down(0, c[0], c[1]); View.tick(80); up(0); llenan &= is("pulsa 0:" + (i % 5 < 2 ? 0 : 1), "suelta 0:" + (i % 5 < 2 ? 0 : 1)); } check(llenan && clean(), "entre las dos llenan la pantalla: se toque donde se toque, hay una");
        // Con un solo programa es más ancha que alta, y se sigue moviendo de abajo arriba.
        pag.run(); v.setDeck(lleno.fill(vs, suenan.apply(1))); draw(); down(0, c6[0], c6[1]); move(0, c6[0] - 200, c6[1]); up(0); boolean quieta = vol[0] == -1; pag.run(); v.setDeck(lleno.fill(vs, suenan.apply(1))); draw(); down(0, c6[0], c6[1]); move(0, c6[0], c6[1] - 60); up(0); check(quieta && vol[0] > 0.6f && vol[0] < 0.75f && clean(), "sola ocupa toda la pantalla, y se arrastra hacia arriba como las demás");
        // Las barras se mueven con lo que suena: suben de golpe, bajan poco a poco y, cuando se callan, la pantalla deja de redibujarse (la batería).
        float[] suena = { 0.8f, PcData.NI_IDEA }; java.util.function.Supplier<Float> alto = () -> { Canvas.rects = new ArrayList<>(); draw(); float y = -1, x0 = at(5, false)[0]; for (float[] r : Canvas.rects) if (r[0] < x0 && r[2] > x0 && r[1] > 30 && r[1] < H - 26 && r[3] > r[1] + 4 && r[3] < H - 40) y = r[3]; Canvas.rects = null; return y; };
        pag.run(); v.setSound(k -> k.getPos() == 0 ? suena[0] : suena[1]); float arriba = alto.get(); suena[0] = 0.2f; View.tick(100); float bajando = alto.get(); View.tick(100); float mas = alto.get(); for (int i = 0; i < 30; i++) { View.tick(33); draw(); } float abajo = alto.get(); suena[0] = 0.9f; for (int i = 0; i < 5; i++) { View.tick(33); draw(); } float vuelve = alto.get();
        for (int i = 0; i < 30; i++) { View.tick(33); draw(); } v.frames = 0; draw(); int fijo = v.frames; suena[0] = PcData.CALLADO; View.tick(33); draw(); int apagando = v.frames; for (int i = 0; i < 60; i++) { View.tick(33); draw(); } v.frames = 0; View.tick(33); draw();
        check(arriba > 0 && bajando > arriba + 5 && mas > bajando + 5 && abajo > mas + 5 && vuelve < arriba, "las barras se mueven con lo que suena [" + arriba + ", " + bajando + ", " + mas + ", " + abajo + ", " + vuelve + "]"); check(fijo == 0 && apagando > 0 && v.frames == 0, "la que se calla se va apagando, y después no se redibuja nada [" + fijo + ", " + apagando + ", " + v.frames + "]");
        suena[0] = 0.8f; pag.run(); v.setSound(k -> suena[0]); v.setStates(new HashMap<>(Map.of("0:0", new KeyState(false, "Silenciado", null, true, 0.5f)))); check(alto.get() == -1, "silenciada, no se mueve");
        fresh(); v.setNoSound("Pon algo a sonar"); v.setDeck(lleno.fill(vs, suenan.apply(0))); v.showPage(0); View.tick(500); draw(); down(0, W / 2f, H / 2f); View.tick(60); up(0); check(is() && clean(), "si no suena nada, lo dice, y tocarlo no abre el editor");
        // El cartel de «no sale en el directo»: se toca él y no la tecla de debajo; al rato se quita y la tecla vuelve a ser suya.
        fresh(); v.setOnOffer(() -> { log.add("añadir"); return Unit.INSTANCE; }); v.setOffer("«ELDEN RING» no sale en el directo"); draw(); float[] cartel = at(2, false); down(0, cartel[0], 34); View.tick(60); up(0); check(is("añadir") && clean(), "el cartel del directo se toca, sin pulsar la tecla de debajo");
        log.clear(); draw(); press(0, 6); View.tick(60); up(0); check(is("pulsa 1:6", "suelta 1:6") && clean(), "tocado, ya no está");
        fresh(); v.setOnOffer(() -> { log.add("añadir"); return Unit.INSTANCE; }); v.setOffer("x"); draw(); press(0, 6); View.tick(60); up(0); View.tick(21000); draw(); down(0, at(6, false)[0], at(6, false)[1]); View.tick(60); up(0); check(!log.contains("añadir") && log.size() == 4 && clean(), "no estorba a las demás teclas, y se quita solo");
        // Lo que ha pasado con una tecla: una tarjeta arriba y una marca en la propia tecla. No quitan toques y se van solas.
        java.util.function.Supplier<String> lee = () -> { Canvas.texts.clear(); draw(); return String.join("|", Canvas.texts); };
        String largo = "OBS no puede pausar si graba lo mismo que emite: en OBS, Ajustes → Salida, elige otra «Calidad de grabación»", dos1 = "OBS no puede pausar si graba lo mismo que emite|En OBS, Ajustes → Salida, elige otra «Calidad de grabación»";
        fresh(); v.say("mal", largo); v.mark("1:6", false); String di = lee.get(); tap(6); boolean pasa = is("pulsa 1:6", "suelta 1:6"); View.tick(4000); boolean dura = lee.get().contains(dos1); for (int i = 0; i < 30; i++) { View.tick(200); draw(); } v.frames = 0; String luego = lee.get();
        check(di.contains(dos1) && pasa && dura && !luego.contains("OBS no puede") && v.frames == 0 && clean(), "lo que ha fallado se dice arriba, con su detalle, sin quitar toques, y se va solo [" + di + "]");
        fresh(); v.say("mal", "x"); draw(); float[] c2b = at(2, false); down(0, c2b[0], 40); View.tick(60); up(0); boolean debajo = v.getFolder() != null; fresh(); v.say("mal", "No se puede"); draw(); down(0, W / 2f, 12); View.tick(60); up(0); check(debajo && is() && !lee.get().contains("No se puede") && clean(), "tocando la tarjeta en la barra se quita; donde tapa una tecla, manda la tecla");
        fresh(); v.setOffer("Se ofrece"); String t1 = lee.get(); v.arrive(new Llegada("raid", "Noelia", 3, "llega con 3 personas")); String t2 = lee.get(); v.say("bien", "Ya está hecho"); String t3 = lee.get(); v.setAlert("Va mal el directo"); String t4 = lee.get(); View.tick(3000); String t5 = lee.get(); v.setAlert(null); View.tick(50); String t6 = lee.get();
        check(t1.contains("Se ofrece") && t2.contains("Noelia") && !t2.contains("Se ofrece") && t3.contains("Ya está hecho") && !t3.contains("Noelia") && t4.contains("Va mal el directo") && !t4.contains("Ya está") && t5.contains("Va mal") && !t6.contains("Va mal"), "sale una sola tarjeta: la más urgente");
        fresh(); v.mark("1:6", true); v.mark("1:3", false); View.tick(300); draw(); tap(6); boolean marca = is("pulsa 1:6", "suelta 1:6"); for (int i = 0; i < 20; i++) { View.tick(200); draw(); } v.frames = 0; draw(); check(marca && v.frames == 0 && clean(), "la marca de una tecla no la bloquea, y se quita sola");
        for (String frase : new String[] { "", ".", ": ", "«a: b» no se abre", "Mal: ", "Uno. Dos. Tres", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" }) { fresh(); v.say("mal", frase); draw(); if (frase.startsWith("«")) check(lee.get().contains("«a: b» no se abre"), "un nombre con dos puntos no se parte"); }
        fresh(); press(0, 0); View.tick(100); send(3, 0); fingers.clear(); check(is("pulsa 1:0", "suelta 1:0") && clean(), "si Android quita los toques, se suelta todo");
        // El aspecto: la separación cambia dónde empieza cada tecla; los fondos se dibujan una vez, y con cualquiera se puede dibujar todo.
        fresh(); float[] g6 = at(6, false); down(0, 169, g6[1]); up(0); boolean junto = is("pulsa 1:6", "suelta 1:6"); log.clear(); v.setDeck(deck(con("{\"separacion\":\"amplia\"}"))); down(0, 169, g6[1]); up(0); boolean hueco = is(); tap(6); check(junto && hueco && is("pulsa 1:6", "suelta 1:6"), "con más separación, cada tecla está donde se ve");
        fresh(); int hay = android.graphics.Bitmap.made; v.setAround(50, 0, 0, 0); v.setDeck(deck(con("{\"fondo\":" + NOCHE + "}"))); draw(); int uno = android.graphics.Bitmap.made - hay; for (int i = 0; i < 100 && android.graphics.Bitmap.made - hay < 2; i++) Thread.sleep(10); View.tick(50);
        for (int p : new int[] { 2, 1, 2, 3 }) { v.showPage(p); for (int i = 0; i < 20; i++) { View.tick(20); draw(); } } v.setDeck(deck(con("{\"estilo\":\"neon\",\"fondo\":" + NOCHE + "}"))); draw(); View.tick(500); draw(); int dosF = android.graphics.Bitmap.made - hay;
        v.setDeck(deck(con("{\"fondo\":" + FOTO + "}"))); draw(); for (int i = 0; i < 100 && android.graphics.Bitmap.made - hay < dosF + 1; i++) Thread.sleep(10); View.tick(50); draw(); check(uno >= 1 && dosF == 2 && android.graphics.Bitmap.made - hay > 2, "cada fondo se dibuja una sola vez, aunque se cambie de página o de estilo (" + uno + ", " + dosF + ", " + (android.graphics.Bitmap.made - hay) + ")");
        for (String c : VESTIDOS) { fresh(); v.setDeck(deck(c)); Map<String, KeyState> st = new HashMap<>(); st.put("1:0", new KeyState(true, "Encendida", null, false, -1f)); st.put("1:3", new KeyState(false, null, "12", true, -1f)); st.put("1:4", new KeyState(true, null, null, true, 0.4f)); v.setStates(st); draw(); tap(6); tap(2); View.tick(80); draw(); View.tick(400); draw(); v.back(); View.tick(400); draw(); v.showPage(2); View.tick(40); draw(); View.tick(400); draw(); }
        check(clean(), "todos los estilos se dibujan: encendidas, apagadas, pulsadas, en carpetas y al cambiar de página");
        // Mantener un hueco vacío abre el editor; un toque, un dedo que se mueve, un segundo dedo o una tecla, no.
        fresh(); press(0, 13); View.tick(300); draw(); boolean h0 = is(); View.tick(500); boolean h1 = is("editar"); up(0); View.tick(100); boolean h2 = is("editar") && clean(); log.clear(); tap(6); check(h0 && h1 && h2 && is("pulsa 1:6", "suelta 1:6"), "mantener un hueco vacío abre el editor, una vez");
        fresh(); tap(13); View.tick(900); boolean h3 = is(); press(0, 13); View.tick(100); move(0, at(13, false)[0] + 30, H / 2f); View.tick(900); up(0); boolean h4 = is(); press(0, 13); press(1, 12); View.tick(900); up(1); up(0); boolean h5 = is(); press(0, 6); View.tick(900); up(0); check(h3 && h4 && h5 && is("pulsa 1:6", "suelta 1:6"), "un toque, un dedo que se mueve o dos dedos en un hueco, no; ni mantener una tecla");
        fresh(); tap(2); View.tick(400); float[] hf = at(3, true); down(0, hf[0], hf[1]); View.tick(800); boolean h6 = is("editar"); up(0); log.clear(); down(0, 20, 200); View.tick(900); up(0); check(h6 && is() && v.getFolder() == null, "también dentro de una carpeta (y tocar fuera, mantenido, solo la cierra)");
        fresh(); press(0, 13); View.tick(200); v.setDeck(deck(CONF)); v.setSleeping(true); View.tick(900); up(0); log.clear(); v.setSleeping(false); check(clean(), "un hueco mantenido mientras cambia todo no deja nada");
        // Quién llega: la tarjeta sale, no quita los toques y se va sola.
        fresh(); for (String k : new String[] { "seguidor", "suscripcion", "bits", "raid", "otra cosa" }) v.arrive(new Llegada(k, k.equals("bits") ? "" : "Una persona con un nombre larguísimo que no cabe de ninguna manera en la pantalla", 3, "hace algo")); v.setAlert("Algo va mal"); draw(); tap(6); boolean ll = is("pulsa 1:6", "suelta 1:6"); for (int i = 0; i < 300; i++) { View.tick(100); draw(); } v.frames = 0; v.setAlert(null); draw(); check(ll && v.getArrivals().now(View.now) == null && v.frames == 0, "los avisos de quién llega se enseñan todos y se van, sin quitar los toques");
        // En reposo, con cada cosa que se puede poner; y si falta (sin carátula, sin foto, sin fondo), la hora.
        for (String que : new String[] { "", "fondo", "caratula", "foto", "raro" }) for (int con = 0; con < 2; con++) { fresh(); v.setRest(que); if (con == 1) { v.setDeck(deck(con("{\"fondo\":" + CLARO.replace("}", ",\"mueve\":true}") + "}"))); v.setCover(android.graphics.Bitmap.createBitmap(500, 300, null)); v.setRestPhoto(Backdrop.Companion.of(new org.json.JSONObject(FOTO), new org.json.JSONObject("{\"f\":\"data:image/jpeg;base64,AAAA\"}"))); }
            v.setSleeping(true); v.frames = 0; draw(); boolean luz = v.getRestful() == (con == 1 && !que.equals("") && !que.equals("raro")); tap(6); check(luz && v.frames == 0 && is("despierta"), "reposo «" + que + "»" + (con == 1 ? " con imágenes" : " sin nada que enseñar") + ": se dibuja, no gasta y despierta"); }
        // Un fondo con movimiento se redibuja solo; quieto, o con las animaciones de Android quitadas, no.
        fresh(); View.tick(400); draw(); v.frames = 0; draw(); int q0 = v.frames; for (String fo : new String[] { CLARO, NOCHE, FOTO, NOCHE.replace("estrellas", "lunares"), NOCHE.replace("estrellas", "cuadros") }) { v.setDeck(deck(con("{\"fondo\":" + fo.substring(0, fo.length() - 1) + ",\"mueve\":true}}"))); for (int i = 0; i < 40; i++) { View.tick(41); draw(); } v.showPage(2); View.tick(80); draw(); v.showPage(1); View.tick(400); } v.frames = 0; draw(); int q1 = v.frames;
        // Una tecla que alterna se ve de una manera u otra según por dónde vaya, y se toca igual.
        { String al = "{\"cols\":5,\"rows\":3,\"pages\":[{\"name\":\"A\",\"keys\":[{\"pos\":0,\"label\":\"Primero\",\"action\":{\"type\":\"alterna\",\"id\":\"x\"},\"otra\":{\"label\":\"Segundo\",\"color\":\"#F76B15\"}}]}]}"; String[] v2 = { "", "" };
          for (int i = 0; i < 2; i++) { fresh(); v.setDeck(deck(al)); v.setStates(new HashMap<>(i == 0 ? Map.of() : Map.of("0:0", new KeyState(true, null, null, false, -1f, true)))); View.tick(500); android.graphics.Canvas.texts.clear(); draw(); v2[i] = String.join(",", android.graphics.Canvas.texts); }
          check(v2[0].contains("Primero") && !v2[0].contains("Segundo") && v2[1].contains("Segundo") && !v2[1].contains("Primero"), "la que alterna enseña su otro aspecto [" + v2[0] + " / " + v2[1] + "]"); }
        // Todos los temas del editor, tal como se guardan: el panel los dibuja enteros, quietos y con movimiento.
        org.json.JSONArray temas = new org.json.JSONArray(new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of("temas.json")), "UTF-8")); StringBuilder mal = new StringBuilder(); int obras = 0; String[] abre = { "" };
        for (int i = 0; i < temas.length(); i++) { org.json.JSONObject as = temas.getJSONArray(i).getJSONObject(1), fo = as.optJSONObject("fondo"); boolean dib = as.has("adorno"); String obra = fo == null ? "" : fo.optString("obra"); obras += obra.isEmpty() ? 0 : 1;
            for (int m = 0; m < 2; m++) { if (m == 1 && fo != null) fo.put("mueve", true); fresh(); v.setDeck(deck(con(as.toString()))); View.tick(400); draw(); View.tick(300); android.graphics.Canvas.paths = 0; draw(); int np = android.graphics.Canvas.paths; if (dib != (np > 5)) mal.append(temas.getJSONArray(i).getString(0)).append(' ').append(m).append(' ').append(np).append("; "); }
            if (fo != null) { android.graphics.Canvas.paths = 0; abre[0] = ""; Backdrop.Companion.setOpen(cual -> { abre[0] = cual; return android.graphics.Bitmap.createBitmap(1872, 864, null); }); Backdrop.Companion.of(fo, null).bitmap(1170, 540); Backdrop.Companion.of(fo, null).live(new android.graphics.Canvas(), 1170f, 540f, 3f); if (dib != (android.graphics.Canvas.paths > 20)) mal.append(temas.getJSONArray(i).getString(0)).append(" sin su escena; "); if (!abre[0].equals(obra)) mal.append(temas.getJSONArray(i).getString(0)).append(" sin su obra; "); } }
        check(temas.length() >= 26 && obras == 15 && mal.length() == 0, "los " + temas.length() + " temas se dibujan enteros, " + obras + " con su obra" + (mal.length() > 0 ? " [" + mal + "]" : ""));
        android.animation.ValueAnimator.on = false; fresh(); v.setDeck(deck(con("{\"fondo\":" + CLARO.replace("}", ",\"mueve\":true}") + "}"))); View.tick(400); draw(); v.frames = 0; draw(); check(q0 == 0 && q1 == 1 && v.frames == 0, "los fondos con movimiento se mueven, y solo ellos"); android.animation.ValueAnimator.on = true;
        // Al azar: dedos, tiempo, páginas y configuración cambiando a la vez. Al levantar los dedos no puede quedar nada pulsado.
        // Con el gesto de dos dedos y sin él (así se pueden pulsar varias teclas a la vez, o la misma con dos dedos).
        String err = null; Random r = new Random(Long.getLong("semilla", 7)); fresh();
        for (int i = 0; i < 60_000 && err == null; i++) {
            try {
                int id = r.nextInt(3), w = r.nextInt(20);
                if (w < 9) { if (fingers.containsKey(id)) up(id); else down(id, r.nextInt(W), r.nextInt(H)); }
                else if (w < 11) { if (fingers.containsKey(id)) move(id, r.nextInt(W), r.nextInt(H)); }
                else if (w < 16) View.tick(r.nextInt(400)); else if (w == 16) v.showPage(r.nextInt(5)); else if (w == 17) v.back(); else if (w == 18) draw(); else v.setDeck(deck(r.nextInt(3) == 0 ? VESTIDOS[r.nextInt(VESTIDOS.length)] : r.nextBoolean() ? CONF : CONF.replace(",{\"name\":\"C\",\"keys\":[]}", "")));
                if (r.nextInt(50) == 0) {
                    for (Integer q : new ArrayList<>(fingers.keySet())) up(q);
                    View.tick(1000); draw(); Set<String> on = new HashSet<>();
                    for (String l : log) { String k = l.substring(l.indexOf(' ') + 1); if (l.startsWith("pulsa")) on.add(k); else if (l.startsWith("suelta") && !on.remove(k)) err = "suelta sin pulsar " + k; }
                    if (!on.isEmpty()) err = "se quedan pulsadas " + on;
                    if (!clean()) err = "queda algo a medias"; if (err != null) err += " " + log; log.clear(); v.setSwipePages(r.nextBoolean());
                }
            } catch (RuntimeException e) { err = "paso " + i + ": " + e; e.printStackTrace(); }
        }
        check(err == null, "60.000 toques al azar" + (err == null ? "" : ": " + err));
        System.exit(bad > 0 ? 1 : 0);
    }
}
