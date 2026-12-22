// Lee la pantalla y pulsa donde haga falta: dedo leer | dedo pulsar X Y | dedo bajar X Y PÍXELES
import AppKit
import Vision
let a = CommandLine.arguments, screen = CGDisplayBounds(CGMainDisplayID())
func at(_ i: Int) -> CGPoint { CGPoint(x: Double(a[i])!, y: Double(a[i + 1])!) }
if a[1] == "leer" {
    let img = NSImage(contentsOfFile: a[2])!.cgImage(forProposedRect: nil, context: nil, hints: nil)!
    let r = VNRecognizeTextRequest(); r.recognitionLanguages = ["es-ES", "en-US"]; r.recognitionLevel = .accurate
    try! VNImageRequestHandler(cgImage: img).perform([r])
    for o in r.results ?? [] { print(Int(o.boundingBox.midX * screen.width), Int((1 - o.boundingBox.midY) * screen.height), o.topCandidates(1)[0].string) }
} else if a[1] == "pulsar" {
    for t in [CGEventType.mouseMoved, .leftMouseDown, .leftMouseUp] { CGEvent(mouseEventSource: nil, mouseType: t, mouseCursorPosition: at(2), mouseButton: .left)!.post(tap: .cghidEventTap); usleep(120_000) }
} else {
    CGEvent(mouseEventSource: nil, mouseType: .mouseMoved, mouseCursorPosition: at(2), mouseButton: .left)!.post(tap: .cghidEventTap); usleep(100_000)
    CGEvent(scrollWheelEvent2Source: nil, units: .pixel, wheelCount: 1, wheel1: -Int32(a[4])!, wheel2: 0, wheel3: 0)!.post(tap: .cghidEventTap)
}
