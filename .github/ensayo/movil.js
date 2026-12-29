// mock.js <puerto> <editor.html> [agente=1] : un móvil de mentira que sirve el editor.
const http = require("http"), fs = require("fs"), [,, port, file, agent = "1"] = process.argv; let cfg = { version: 1, saved: 1, cols: 4, rows: 2, iconos_lucide: 2, pages: [{ name: "Inicio", keys: [] }] };
const APPS = ["Calculadora", "Calendario", "Discord", "Final Cut Pro", "Firefox", "Fotos", "GarageBand", "Mail", "Mensajes", "Música", "Notas", "OBS", "Photoshop 2026", "Safari", "Spotify", "Steam", "Terminal", "Visual Studio Code", "WhatsApp", "Zoom"].map(n => ({ id: `/Applications/${n}.app`, name: n }));
http.createServer((q, r) => { const b = []; q.on("data", d => b.push(d)); q.on("end", () => {
  const u = q.url.split("?")[0], body = Buffer.concat(b).toString(), out = (o, c = 200) => { r.writeHead(c, { "Content-Type": "application/json", "Cache-Control": "no-store" }); r.end(JSON.stringify(o)); };
  if (u === "/" ) { r.writeHead(200, { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store" }); return r.end(fs.readFileSync(file)); }
  if (/^\/letra-\w+\.ttf$/.test(u)) { r.writeHead(200, { "Content-Type": "font/ttf" }); return r.end(fs.readFileSync(__dirname + "/../../panel/app/src/main/assets" + u)); }
  if (/^\/obras\/[a-z-]+\.webp$/.test(u)) { r.writeHead(200, { "Content-Type": "image/webp" }); return r.end(fs.readFileSync(__dirname + "/../../shared" + u)); }
  if (u === "/letra.ttf") { r.writeHead(200, { "Content-Type": "font/ttf" }); return r.end(fs.readFileSync(__dirname + "/../../panel/app/src/main/assets/letra.ttf")); }
  if (u === "/api/config" && q.method === "PUT") { const base = q.headers["x-sdm-base"]; if (base !== undefined && base !== String(cfg.saved)) return out({ error: "ha cambiado", changed: true }, 409); cfg = JSON.parse(body); cfg.saved = Date.now(); return out({ ok: true, saved: cfg.saved }); }
  if (u === "/api/config") return out(cfg);
  if (u === "/api/status") return out({ phone: true, hid: true, net: true, obs: true, saved: cfg.saved, system: "Darwin", detected: "mac", app_version: 186, app_name: "0.1.186", build: "186", update: { state: "", latest: 186 }, agent: agent === "1" ? { connected: true, os: "mac", version: "0.1.0", build: 37, copias: true } : { connected: false }, twitch: { client: "abc", login: "CanalDePrueba", problem: "", old: !!process.env.VIEJA } });
  if (u === "/api/obs") return out({ scenes: ["Juego", "Cámara", "Pausa", "Escritorio"], inputs: ["Mic/Aux", "Audio del escritorio", "Música"], filters: { "Cámara": ["Croma", "Color"] } });
  if (u === "/api/pc/copias") return out({ copias: ["2026-12-28 11-20-05","2026-12-28 09-01-44","2026-12-27 22-15-10","2026-12-26 18-30-00","2026-12-20 10-00-00"].map((name, i) => ({ name, size: 48000 + i * 700000 })) });
  if (u === "/api/pc/copia") return out(JSON.parse(JSON.stringify(cfg)));
  if (u === "/api/twitch/canal") return out(q.url.includes("?q=") && !q.url.endsWith("=") ? { games: [{ id: "1", name: "Minecraft" }, { id: "2", name: "Minecraft Dungeons" }] } : { title: "Jugando con vosotros", game: "9", name: "Just Chatting" });
  if (u === "/api/pc/apps") return out({ apps: APPS, same: { "org.mozilla.firefox.desktop": { id: "/Applications/Firefox.app", name: "Firefox" } } });
  if (u === "/api/pc/recent") return out({ apps: [{ id: "firefox", name: "Firefox" }, { id: "photoshop", name: "Photoshop 2026" }] });
  if (u === "/api/wifi") return out({ saved: ["Mi casa"], networks: [{ ssid: "Mi casa", signal: 4, security: "wpa2" }, { ssid: "Vecino", signal: 2, security: "wpa2" }] });
  if (u.startsWith("/api/")) return out({ ok: true, file: "sonidos/nuevo.mp3" });
  r.writeHead(404); r.end(); }); }).listen(+port, "127.0.0.1");
