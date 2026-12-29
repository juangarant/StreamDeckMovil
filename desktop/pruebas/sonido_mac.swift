// Para volumen_mac.py. Según cómo se abra: toca un tono, escucha cuánto suena cada uno, o elige la salida.
import AVFoundation
import CoreAudio
import AppKit

let args = CommandLine.arguments
func level(_ p: [Float], _ hz: Double, _ rate: Double) -> Double { var s = 0.0, c = 0.0; for (i, v) in p.enumerated() { let w = 2 * .pi * hz * Double(i) / rate; s += Double(v) * sin(w); c += Double(v) * cos(w) }; return 2 * (s * s + c * c).squareRoot() / Double(max(p.count, 1)) / 0.2 } // 0.2: lo fuerte que lo tocan
func prop<T>(_ id: AudioObjectID, _ s: AudioObjectPropertySelector, _ v: inout T) { var a = AudioObjectPropertyAddress(mSelector: s, mScope: kAudioObjectPropertyScopeGlobal, mElement: 0), n = UInt32(MemoryLayout<T>.size); AudioObjectGetPropertyData(id, &a, 0, nil, &n, &v) }
func responsible(_ pid: pid_t) -> pid_t { typealias F = @convention(c) (pid_t) -> pid_t; guard let p = dlsym(UnsafeMutableRawPointer(bitPattern: -2), "responsibility_get_pid_responsible_for_pid") else { return -1 }; return unsafeBitCast(p, to: F.self)(pid) }
switch args[1] {
case "salida": // deja el BlackHole de salida y de entrada: lo que suena se puede volver a oír
    var a = AudioObjectPropertyAddress(mSelector: kAudioHardwarePropertyDevices, mScope: kAudioObjectPropertyScopeGlobal, mElement: 0), n: UInt32 = 0
    AudioObjectGetPropertyDataSize(1, &a, 0, nil, &n); var ids = [AudioObjectID](repeating: 0, count: Int(n) / 4); AudioObjectGetPropertyData(1, &a, 0, nil, &n, &ids)
    for var id in ids {
        var name: Unmanaged<CFString>?; prop(id, kAudioObjectPropertyName, &name); let s = name.map { $0.takeRetainedValue() as String } ?? ""; print(id, s)
        if s.contains(args[2]) { for w in [kAudioHardwarePropertyDefaultOutputDevice, kAudioHardwarePropertyDefaultInputDevice] { a.mSelector = w; print("elegida", AudioObjectSetPropertyData(1, &a, 0, nil, 4, &id)) } }
    }
case "multi": // una «salida múltiple» con el BlackHole, como la que se hace para oírse y que OBS lo recoja, y puesta como salida
    var a = AudioObjectPropertyAddress(mSelector: kAudioHardwarePropertyDefaultOutputDevice, mScope: kAudioObjectPropertyScopeGlobal, mElement: 0), dev: AudioObjectID = 0, uid: Unmanaged<CFString>?
    prop(1, a.mSelector, &dev); prop(dev, kAudioDevicePropertyDeviceUID, &uid); let u = uid!.takeRetainedValue(); var out: AudioObjectID = 0
    print("creada", AudioHardwareCreateAggregateDevice([kAudioAggregateDeviceUIDKey: "org.sdm.prueba.multi", kAudioAggregateDeviceNameKey: "Salida múltiple", kAudioAggregateDeviceIsStackedKey: 1, kAudioAggregateDeviceMainSubDeviceKey: u, kAudioAggregateDeviceSubDeviceListKey: [[kAudioSubDeviceUIDKey: u]]] as CFDictionary, &out), out)
    Thread.sleep(forTimeInterval: 0.5); print("puesta", AudioObjectSetPropertyData(1, &a, 0, nil, 4, &out)); fflush(stdout); RunLoop.main.run()
case "procesos": // qué procesos ve CoreAudio, y cuáles suenan
    var a = AudioObjectPropertyAddress(mSelector: kAudioHardwarePropertyProcessObjectList, mScope: kAudioObjectPropertyScopeGlobal, mElement: 0), n: UInt32 = 0
    AudioObjectGetPropertyDataSize(1, &a, 0, nil, &n); var ids = [AudioObjectID](repeating: 0, count: Int(n) / 4); AudioObjectGetPropertyData(1, &a, 0, nil, &n, &ids)
    for id in ids {
        var pid: pid_t = 0, o: UInt32 = 0, i: UInt32 = 0, b: Unmanaged<CFString>?; prop(id, kAudioProcessPropertyPID, &pid); prop(id, kAudioProcessPropertyIsRunningOutput, &o); prop(id, kAudioProcessPropertyIsRunningInput, &i); prop(id, kAudioProcessPropertyBundleID, &b)
        let app = NSRunningApplication(processIdentifier: pid), boss = responsible(pid); print("   ", id, pid, b.map { $0.takeRetainedValue() as String } ?? "-", "suena", o, "escucha", i, app?.localizedName ?? "sin nombre", "en el Dock:", app?.activationPolicy == .regular, "· trabaja para", boss, NSRunningApplication(processIdentifier: boss)?.localizedName ?? "nadie")
    }
case "tono":
    let app = NSApplication.shared; app.setActivationPolicy(args.count > 3 ? .regular : .accessory) // con ventana, si OBS lo tiene que ver
    let win = args.count > 3 ? NSWindow(contentRect: NSRect(x: 100, y: 100, width: 300, height: 200), styleMask: [.titled], backing: .buffered, defer: false) : nil; win?.title = "tono"; win?.makeKeyAndOrderFront(nil)
    let engine = AVAudioEngine(), hz = Double(args[2])!, f = AVAudioFormat(standardFormatWithSampleRate: 48000, channels: 2)!; var t = 0.0, quiet = false
    let src = AVAudioSourceNode(format: f) { _, _, frames, list in
        let bufs = UnsafeMutableAudioBufferListPointer(list)
        for i in 0..<Int(frames) { let v = quiet ? 0 : Float(sin(t) * 0.2); t += 2 * .pi * hz / 48000; for b in bufs { b.mData!.assumingMemoryBound(to: Float.self)[i] = v } }
        return noErr
    }
    engine.attach(src); engine.connect(src, to: engine.mainMixerNode, format: f); try! engine.start(); print("tocando", hz, engine.outputNode.outputFormat(forBus: 0)); fflush(stdout)
    signal(SIGUSR1, SIG_IGN); let s = DispatchSource.makeSignalSource(signal: SIGUSR1, queue: .main); s.setEventHandler { if engine.isRunning { engine.pause() } else { try! engine.start() } }; s.resume() // pausa, y a seguir
    signal(SIGUSR2, SIG_IGN); let q = DispatchSource.makeSignalSource(signal: SIGUSR2, queue: .main); q.setEventHandler { quiet.toggle() }; q.resume() // callado, pero en marcha
    app.run()
case "oido": // apunta cada poco cuánto se oye de cada tono (1 = como lo tocan)
    let app = NSApplication.shared; app.setActivationPolicy(.accessory)
    let engine = AVAudioEngine(), f = engine.inputNode.outputFormat(forBus: 0), out = URL(fileURLWithPath: args[2])
    engine.inputNode.installTap(onBus: 0, bufferSize: 9600, format: f) { b, _ in
        let p = Array(UnsafeBufferPointer(start: b.floatChannelData![0], count: Int(b.frameLength))), now = Date().timeIntervalSince1970
        for i in stride(from: 0, to: p.count - 959, by: 960) { let q = Array(p[i..<i + 960]); print(String(format: "H %.3f %.3f %.3f", now - Double(p.count - i) / f.sampleRate, level(q, 440, f.sampleRate), level(q, 1000, f.sampleRate))) } // cada 20 ms
        fflush(stdout); try? String(format: "%.3f %.3f %.3f", now, level(p, 440, f.sampleRate), level(p, 1000, f.sampleRate)).write(to: out, atomically: true, encoding: .utf8)
    }
    try! engine.start(); print("escuchando", f); fflush(stdout); app.run()
default: break
}
