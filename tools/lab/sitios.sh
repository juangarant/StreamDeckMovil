#!/bin/bash
# ¿Cómo se llama el sitio «Red local» de Ajustes del Sistema?
exec 2>&1; L=/tmp/lab; mkdir -p $L; defaults write -g AppleLanguages -array es-ES en
foto() { screencapture -x $L/$1.png && sips -Z 1000 -s format jpeg -s formatOptions 45 $L/$1.png --out $L/$1.jpg >/dev/null && echo "CAPTURA $1 $(base64 -i $L/$1.jpg | tr -d '\n')"; }
echo "== $(sw_vers -productVersion)"; E=$(ls -d /System/Library/ExtensionKit/Extensions/*rivacy*.appex); echo "$E"
for e in $E; do n=$(basename $e .appex); echo "— $n"; strings -a "$e/Contents/MacOS/"* | grep -E "Privacy_|ocalNetwork|local-network" | sort -u | head -60
  find "$e" -name "*.searchTerms" -o -name "*searchTerms*" | head -5 | while read f; do echo "  $f"; plutil -convert json -o - "$f" 2>/dev/null | python3 -c 'import sys,json; print("   ", sorted(json.load(sys.stdin).keys()))'; done; done
i=0; for u in "com.apple.settings.PrivacySecurity.extension?Privacy_LocalNetwork" "com.apple.preference.security?Privacy_LocalNetwork" "com.apple.settings.PrivacySecurity.extension?Privacy_Microphone"; do i=$((i+1)); pkill -x "System Settings"; sleep 1; open "x-apple.systempreferences:$u"; sleep 6; foto s$i; done
true
