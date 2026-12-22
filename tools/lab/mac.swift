import AppKit
import CoreAudio
func ms(_ n:Int,_ f:()->Void)->Double { let t=DispatchTime.now().uptimeNanoseconds; for _ in 0..<n { f() }; return Double(DispatchTime.now().uptimeNanoseconds-t)/1e6/Double(n) }
print("CGWindowList ms:",ms(50){ _=CGWindowListCopyWindowInfo([.optionOnScreenOnly,.excludeDesktopElements],kCGNullWindowID) })
print("frontmostApplication ms:",ms(50){ _=NSWorkspace.shared.frontmostApplication?.localizedName })
print("delante:",NSWorkspace.shared.frontmostApplication?.localizedName ?? "nada")
var id=AudioDeviceID(0); var sz=UInt32(4)
for (n,s) in [("entrada",kAudioHardwarePropertyDefaultInputDevice),("salida",kAudioHardwarePropertyDefaultOutputDevice)] {
  var a=AudioObjectPropertyAddress(mSelector:s,mScope:kAudioObjectPropertyScopeGlobal,mElement:0); id=0; sz=4
  AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject),&a,0,nil,&sz,&id)
  var mu=AudioObjectPropertyAddress(mSelector:kAudioDevicePropertyMute,mScope:kAudioDevicePropertyScopeInput,mElement:0)
  print("audio \(n): dispositivo \(id) silencio propio:",AudioObjectHasProperty(id,&mu)) }
let fm=FileManager.default
for p in ["/Applications/Safari.app","/System/Applications/Calculator.app","/System/Applications/Utilities/Terminal.app","/System/Library/CoreServices/Finder.app"] { print(p,fm.fileExists(atPath:p),fm.displayName(atPath:p)) }
