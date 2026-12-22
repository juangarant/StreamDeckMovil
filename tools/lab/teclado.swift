// Comprueba con la distribución «Español ISO» de macOS que cada secuencia da el carácter esperado.
import Carbon
import Foundation
let vk:[Int:Int]=[4:0,5:11,6:8,7:2,8:14,9:3,10:5,11:4,12:34,13:38,14:40,15:37,16:46,17:45,18:31,19:35,20:12,21:15,22:1,23:17,24:32,25:9,26:13,27:7,28:16,29:6,
 0x1E:18,0x1F:19,0x20:20,0x21:21,0x22:23,0x23:22,0x24:26,0x25:28,0x26:25,0x27:29,0x2C:49,0x2D:27,0x2E:24,0x2F:33,0x30:30,0x31:42,0x33:41,0x34:39,0x35:10,0x36:43,0x37:47,0x38:44,0x64:50] // tipo ISO: 35->10, 64->50
let tabla=try! JSONSerialization.jsonObject(with: Data(contentsOf: URL(fileURLWithPath: CommandLine.arguments[1]))) as! [[Any]]
let all=TISCreateInputSourceList(nil,true).takeRetainedValue() as! [TISInputSource]
for want in ["com.apple.keylayout.Spanish-ISO","com.apple.keylayout.Spanish"] {
  guard let src=all.first(where:{ Unmanaged<CFString>.fromOpaque(TISGetInputSourceProperty($0,kTISPropertyInputSourceID)).takeUnretainedValue() as String==want }) else { print(want,"no está"); continue }
  let d=Unmanaged<CFData>.fromOpaque(TISGetInputSourceProperty(src,kTISPropertyUnicodeKeyLayoutData)).takeUnretainedValue() as Data
  var bad=0
  d.withUnsafeBytes { p in
    let lay=p.baseAddress!.assumingMemoryBound(to: UCKeyboardLayout.self)
    func tr(_ seq:[[Int]])->String { var dead:UInt32=0; var out=""
      for s in seq { var m=0; if s[0]&2 != 0 { m|=2 }; if s[0]&4 != 0 { m|=8 }
        var len=0; var buf=[UniChar](repeating:0,count:8)
        UCKeyTranslate(lay,UInt16(vk[s[1]]!),UInt16(kUCKeyActionDown),UInt32(m),41,0,&dead,8,&len,&buf); out+=String(utf16CodeUnits:buf,count:len) }
      return out+(dead != 0 ? " (muerta)" : "") }
    for t in tabla { let c=t[0] as! String, s=t[1] as! [[Int]]; let r=tr(s); if r != c { bad+=1; print("  \(want): «\(c)» sale «\(r)»") } }
    if bad>0 { // ¿dónde está cada carácter que falla?
      for (u,k) in vk.sorted(by:{$0.key<$1.key}) { for m in [0,2,4,6] { let r=tr([[m,u]]); if ["~","\\","|","#","@","¬","[","]","{","}","€","º","ª","<",">"].contains(where:{ r.hasPrefix($0) }) || (r.hasSuffix("(muerta)")) { print("    uso \(String(u,radix:16)) mods \(m) vk \(k) -> \(r)") } } } }
  }
  print(want,"errores:",bad,"de",tabla.count)
}
