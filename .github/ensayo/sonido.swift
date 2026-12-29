// Para probar el volumen en Mac (volumen_mac.py). Según cómo se abra: toca un tono, escucha cuánto suena cada uno, o elige la salida.
import AVFoundation
import CoreAudio
import AppKit
import ScreenCaptureKit

let args = CommandLine.arguments
func SDMlevel(_ p: [Float], _ hz: Double, _ rate: Double) -> Double { var s = 0.0, c = 0.0; for (i, v) in p.enumerated() { let w = 2 * .pi * hz * Double(i) / rate; s += Double(v) * sin(w); c += Double(v) * cos(w) }; return 2 * (s * s + c * c).squareRoot() / Double(max(p.count, 1)) / 0.2 }
/// Lo que recogería OBS, que en Mac lo hace con ScreenCaptureKit.
final class Obs: NSObject, SCStreamOutput, SCStreamDelegate {
    let out: URL; var got: [Float] = [], s: SCStream?
    init(_ f: String) { out = URL(fileURLWithPath: f) }
    func start(_ f: SCContentFilter) async throws {
        let c = SCStreamConfiguration(); c.capturesAudio = true; c.excludesCurrentProcessAudio = true; c.sampleRate = 48000; c.channelCount = 2; c.width = 2; c.height = 2; c.minimumFrameInterval = CMTime(value: 1, timescale: 1)
        s = SCStream(filter: f, configuration: c, delegate: self); try s!.addStreamOutput(self, type: .audio, sampleHandlerQueue: .main); try await s!.startCapture()
    }
    func stream(_ s: SCStream, didStopWithError e: Error) { print("OBS parado", e); fflush(stdout) }
    func stream(_ s: SCStream, didOutputSampleBuffer b: CMSampleBuffer, of t: SCStreamOutputType) {
        guard t == .audio else { return }
        try? b.withAudioBufferList { l, _ in if let d = l[0].mData { got += UnsafeBufferPointer(start: d.assumingMemoryBound(to: Float.self), count: Int(l[0].mDataByteSize) / 4) } }
        if got.count >= 9600 { try? String(format: "%.3f %.3f %.3f", Date().timeIntervalSince1970, SDMlevel(got, 440, 48000), SDMlevel(got, 1000, 48000)).write(to: out, atomically: true, encoding: .utf8); got = [] }
    }
}
func prop<T>(_ id: AudioObjectID, _ s: AudioObjectPropertySelector, _ v: inout T) { var a = AudioObjectPropertyAddress(mSelector: s, mScope: kAudioObjectPropertyScopeGlobal, mElement: 0), n = UInt32(MemoryLayout<T>.size); AudioObjectGetPropertyData(id, &a, 0, nil, &n, &v) }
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
    engine.attach(src); engine.connect(src, to: engine.mainMixerNode, format: f); try! engine.start(); print("tocando", hz, engine.outputNode.outputFormat(forBus: 0)); fflush(stdout)
    signal(SIGUSR1, SIG_IGN); let s = DispatchSource.makeSignalSource(signal: SIGUSR1, queue: .main); s.setEventHandler { if engine.isRunning { engine.pause() } else { try! engine.start() } }; s.resume() // pausa, y a seguir
    app.run()
case "oido": // apunta cada poco cuánto se oye de cada tono (1 = como lo tocan)
    let app = NSApplication.shared; app.setActivationPolicy(.accessory)
    let engine = AVAudioEngine(), f = engine.inputNode.outputFormat(forBus: 0), out = URL(fileURLWithPath: args[2])
    engine.inputNode.installTap(onBus: 0, bufferSize: 9600, format: f) { b, _ in
        let n = Int(b.frameLength), p = b.floatChannelData![0], now = Date().timeIntervalSince1970
        for i in stride(from: 0, to: n - 959, by: 960) { let q = Array(UnsafeBufferPointer(start: p + i, count: 960)); print(String(format: "H %.3f %.3f %.3f", now - Double(n - i) / f.sampleRate, SDMlevel(q, 440, f.sampleRate), SDMlevel(q, 1000, f.sampleRate))) }; fflush(stdout)
        func level(_ hz: Double) -> Double { var s = 0.0, c = 0.0; for i in 0..<n { let w = 2 * .pi * hz * Double(i) / f.sampleRate; s += Double(p[i]) * sin(w); c += Double(p[i]) * cos(w) }; return 2 * (s * s + c * c).squareRoot() / Double(n) / 0.2 }
        try? String(format: "%.3f %.3f %.3f", Date().timeIntervalSince1970, level(440), level(1000)).write(to: out, atomically: true, encoding: .utf8)
    }
    try! engine.start(); print("escuchando", f); fflush(stdout); app.run()
case "obs": // apunta lo que se recoge de todo el escritorio y lo que se recoge de un solo programa
    let app = NSApplication.shared; app.setActivationPolicy(.accessory); let all = Obs(args[2]), one = Obs(args[3])
    Task {
        do {
            let c = try await SCShareableContent.excludingDesktopWindows(false, onScreenWindowsOnly: false), d = c.displays[0]; print("programas", c.applications.map { $0.bundleIdentifier })
            try await all.start(SCContentFilter(display: d, excludingApplications: [], exceptingWindows: []))
            let a = c.applications.filter { $0.bundleIdentifier == args[4] }; print("elegido", a.map { $0.applicationName }); fflush(stdout)
            try await one.start(SCContentFilter(display: d, including: a, exceptingWindows: []))
        } catch { print("OBS no puede", error) }
        fflush(stdout)
    }
    app.run()
default: break
}
