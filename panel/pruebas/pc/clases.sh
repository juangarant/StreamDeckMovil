#!/bin/bash
# Deja en <carpeta> el código del móvil ya compilado, para usarlo en otra máquina que solo tenga Java:  clases.sh <carpeta>
set -eu
AQUI=$(cd "$(dirname "$0")" && pwd); RAIZ=$(cd "$AQUI/../../.." && pwd); mkdir -p "$1"; cd "$1"; mkdir -p stubs r src/org/sdm/panel
JAR=android-all-14-robolectric-10818077.jar; curl -fsSL --retry 3 --retry-delay 3 --retry-all-errors -o android.jar https://repo1.maven.org/maven2/org/robolectric/android-all/14-robolectric-10818077/$JAR ||
  curl -fsSL --retry 3 --retry-all-errors -o android.jar https://maven-central.storage-download.googleapis.com/maven2/org/robolectric/android-all/14-robolectric-10818077/$JAR
echo "6be2218c6a53fe3c57bc22ebdc723edcb7270a8a6f187545708aa5c0ed813977  android.jar" | sha256sum -c -
echo 'package org.sdm.panel; public final class R { public static final class mipmap { public static final int ic_launcher=1; } public static final class string { public static final int app_name=1; } }' > src/org/sdm/panel/R.java
javac -d r src/org/sdm/panel/R.java; javac --release 17 -cp android.jar -d stubs "$AQUI"/android/*.java; cp -r r/. stubs/
STD=${KOTLIN_STD:-$(dirname "$(dirname "$(readlink -f "$(command -v kotlinc)")")")/lib/kotlin-stdlib.jar}; cp "$STD" kotlin-stdlib.jar
${KOTLINC:-kotlinc} -nowarn -no-reflect -jvm-target 17 -cp "stubs:android.jar" -d out "$RAIZ"/panel/app/src/main/java/org/sdm/panel/*.kt "$AQUI"/*.kt
rm -rf r src
