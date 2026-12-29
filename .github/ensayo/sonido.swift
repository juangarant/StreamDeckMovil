// Para probar el volumen en Mac (volumen_mac.py). Según cómo se abra: toca un tono, escucha cuánto suena cada uno, o elige la salida.
import AVFoundation
import CoreAudio
import AppKit

let args = CommandLine.arguments
func prop<T>(_ id: AudioObjectID, _ s: AudioObjectPropertySelector, _ v: inout T) { var a = AudioObjectPropertyAddress(mSelector: s, mScope: kAudioObjectPropertyScopeGlobal, mElement: 0), n = UInt32(MemoryLayout<T>.size); AudioObjectGetPropertyData(id, &a, 0, nil, &n, &v) }
switch args[1] {
case "salida": // deja el BlackHole de salida y de entrada: lo que suena se puede volver a oír
    var a = AudioObjectPropertyAddress(mSelector: kAudioHardwarePropertyDevices, mScope: kAudioObjectPropertyScopeGlobal, mElement: 0), n: UInt32 = 0
    AudioObjectGetPropertyDataSize(1, &a, 0, nil, &n); var ids = [AudioObjectID](repeating: 0, count: Int(n) / 4); AudioObjectGetPropertyData(1, &a, 0, nil, &n, &ids)
    for var id in ids {
        var name: Unmanaged<CFString>?; prop(id, kAudioObjectPropertyName, &name); let s = name.map { $0.takeRetainedValue() as String } ?? ""; print(id, s)
        if s.contains(args[2]) { for w in [kAudioHardwarePropertyDefaultOutputDevice, kAudioHardwarePropertyDefaultInputDevice] { a.mSelector = w; print("elegida", AudioObjectSetPropertyData(1, &a, 0, nil, 4, &id)) } }
    }
case "procesos": // qué procesos ve CoreAudio, y cuáles suenan
    var a = AudioObjectPropertyAddress(mSelector: kAudioHardwarePropertyProcessObjectList, mScope: kAudioObjectPropertyScopeGlobal, mElement: 0), n: UInt32 = 0
    AudioObjectGetPropertyDataSize(1, &a, 0, nil, &n); var ids = [AudioObjectID](repeating: 0, count: Int(n) / 4); AudioObjectGetPropertyData(1, &a, 0, nil, &n, &ids)
    for id in ids {
        var pid: pid_t = 0, o: UInt32 = 0, i: UInt32 = 0, b: Unmanaged<CFString>?; prop(id, kAudioProcessPropertyPID, &pid); prop(id, kAudioProcessPropertyIsRunningOutput, &o); prop(id, kAudioProcessPropertyIsRunningInput, &i); prop(id, kAudioProcessPropertyBundleID, &b)
        let app = NSRunningApplication(processIdentifier: pid); print("   ", id, pid, b.map { $0.takeRetainedValue() as String } ?? "-", "suena", o, "escucha", i, app?.localizedName ?? "sin nombre", app?.bundleIdentifier ?? "-")
    }
case "tono":
    let app = NSApplication.shared; app.setActivationPolicy(.accessory)
    let engine = AVAudioEngine(), hz = Double(args[2])!, f = AVAudioFormat(standardFormatWithSampleRate: 48000, channels: 2)!; var t = 0.0
    let src = AVAudioSourceNode(format: f) { _, _, frames, list in
        let bufs = UnsafeMutableAudioBufferListPointer(list)
        for i in 0..<Int(frames) { let v = Float(sin(t) * 0.2); t += 2 * .pi * hz / 48000; for b in bufs { b.mData!.assumingMemoryBound(to: Float.self)[i] = v } }
        return noErr
    }
    engine.attach(src); engine.connect(src, to: engine.mainMixerNode, format: f); try! engine.start(); print("tocando", hz, engine.outputNode.outputFormat(forBus: 0)); fflush(stdout); app.run()
case "oido": // apunta cada poco cuánto se oye de cada tono (1 = como lo tocan)
    let app = NSApplication.shared; app.setActivationPolicy(.accessory)
    let engine = AVAudioEngine(), f = engine.inputNode.outputFormat(forBus: 0), out = URL(fileURLWithPath: args[2])
    engine.inputNode.installTap(onBus: 0, bufferSize: 9600, format: f) { b, _ in
        let n = Int(b.frameLength), p = b.floatChannelData![0]
        func level(_ hz: Double) -> Double { var s = 0.0, c = 0.0; for i in 0..<n { let w = 2 * .pi * hz * Double(i) / f.sampleRate; s += Double(p[i]) * sin(w); c += Double(p[i]) * cos(w) }; return 2 * (s * s + c * c).squareRoot() / Double(n) / 0.2 }
        try? String(format: "%.3f %.3f %.3f", Date().timeIntervalSince1970, level(440), level(1000)).write(to: out, atomically: true, encoding: .utf8)
    }
    try! engine.start(); print("escuchando", f); fflush(stdout); app.run()
default: break
}
