// Temporal: al abrir una app que tarda en arrancar y, justo después, otra: ¿qué avisa el Mac y qué dice que hay delante?
import AppKit
setvbuf(stdout, nil, _IONBF, 0)
let ws = NSWorkspace.shared, t0 = Date()
func ms() -> Int { Int(Date().timeIntervalSince(t0) * 1000) }
func front() -> String { ws.frontmostApplication?.localizedName ?? "nada" }
func wait(_ s: Double) { RunLoop.main.run(until: Date().addingTimeInterval(s)) }
func run(_ p: String, _ a: [String]) { let c = Process(); c.executableURL = URL(fileURLWithPath: p); c.arguments = a; try? c.run(); c.waitUntilExit() }
let app = NSApplication.shared; app.setActivationPolicy(.accessory)
ws.notificationCenter.addObserver(forName: NSWorkspace.didActivateApplicationNotification, object: nil, queue: nil) { n in
    let a = (n.userInfo?[NSWorkspace.applicationUserInfoKey] as? NSRunningApplication)?.localizedName ?? "?"
    print("    \(ms()) aviso «\(a)», delante «\(front())»\(a == front() ? "" : "   <<< NO COINCIDEN")")
}
let pausas = [0.0, 0.0, 0.0, 0.0, 0.0, 0.5, 1.0, 2.0]
run("/usr/bin/open", ["/System/Applications/Calculator.app"]); wait(3)
for (i, p) in pausas.enumerated() {
    run("/usr/bin/pkill", ["-x", "firefox"]); wait(1.5)
    try? FileManager.default.removeItem(atPath: NSHomeDirectory() + "/Library/Application Support/Firefox")
    run("/usr/bin/open", ["/System/Applications/TextEdit.app"]); wait(1.5)
    print("vuelta \(i + 1), pausa \(p) s: delante «\(front())»"); print("    \(ms()) se pide Firefox"); run("/usr/bin/open", ["/Applications/Firefox.app"])
    let tope = Date().addingTimeInterval(30); while front() != "Firefox" && Date() < tope { wait(0.005) }
    if p > 0 { wait(p) }
    print("    \(ms()) se pide Calculadora"); run("/usr/bin/open", ["/System/Applications/Calculator.app"])
    var antes = "", fin = Date().addingTimeInterval(8); while Date() < fin { wait(0.02); if front() != antes { antes = front(); print("    \(ms()) delante: \(antes)") } }
    print("  al final: \(front())\(["Calculator", "Calculadora"].contains(front()) ? "" : "   <<< NO ES LA CALCULADORA")")
}
