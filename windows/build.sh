#!/usr/bin/env bash
# Builds Parnevis for Windows on Linux (the hub): compiles the Kotlin app (Gradle, shares android/core), builds
# tinyasr's helper (build-native.sh, MinGW-w64), then packages with the Windows tools under Wine: jpackage from the
# Microsoft Build of OpenJDK 21 (app image with the runtime bundled) and Inno Setup (the installer).
# Output in windows/dist/: Parnevis-<version>-build<N>-Setup.exe (the installer, x64) and
# Parnevis-<version>-build<N>-windows-x64.zip (portable: unzip, run Parnevis.exe).
# Needs: apt mingw-w64 wine64 wine32:i386 (Inno Setup is 32-bit; multiarch) xvfb, rustup, a JDK 17 for Gradle, ANDROID_HOME for the android/ Gradle build.
# Tools are downloaded once into ~/.cache/parnevis-windows (the Windows JDK zip ~200 MB, Inno Setup, a Wine prefix).
set -euo pipefail

WIN="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(dirname "$WIN")"
CACHE="${PARNEVIS_WINDOWS_CACHE:-$HOME/.cache/parnevis-windows}"
export WINEPREFIX="$CACHE/wine" WINEDEBUG=-all
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
STAGE="$WIN/build/package"
winpath() { echo "Z:$(realpath -m "$1" | tr / '\\')"; }

BUILD_FILE="$WIN/build-number.txt"
BUILD=$(( $(cat "$BUILD_FILE" 2>/dev/null || echo 0) + 1 ))
echo "$BUILD" > "$BUILD_FILE"
VERSION=$(sed -n 's/^val appVersion = "\(.*\)"/\1/p' "$WIN/build.gradle.kts")

(cd "$ROOT/android" && ./gradlew -q :core:test :windows:installDist)
"$WIN/build-native.sh"

# Microsoft Build of OpenJDK 21 for Windows x64 (jpackage + the bundled runtime) and Inno Setup, downloaded once.
mkdir -p "$CACHE"
if [ ! -x "$CACHE/jdk-x64/bin/jpackage.exe" ]; then
  [ -s "$CACHE/jdk-x64.zip" ] || curl -fsSL -o "$CACHE/jdk-x64.zip" "https://aka.ms/download-jdk/microsoft-jdk-21-windows-x64.zip"
  rm -rf "$CACHE/jdk-unzip" && mkdir "$CACHE/jdk-unzip" && unzip -q "$CACHE/jdk-x64.zip" -d "$CACHE/jdk-unzip"
  mv "$CACHE/jdk-unzip/"* "$CACHE/jdk-x64" && rmdir "$CACHE/jdk-unzip"
fi
rm -rf "$STAGE" && mkdir -p "$STAGE/input/tinyasr" "$WIN/dist"
cp "$WIN/build/install/Parnevis/lib/"*.jar "$STAGE/input/"
cp "$WIN/build/native/tinyasr/"* "$STAGE/input/tinyasr/"
# JNA's native part, unpacked beside the jars (jna.boot.library.path below): otherwise JNA extracts it into %TEMP% at
# every start (File.createTempFile, whose SecureRandom seeding also crashes the JVM under Wine).
unzip -q -j -o "$WIN/build/install/Parnevis/lib/"jna-[0-9]*.jar com/sun/jna/win32-x86-64/jnidispatch.dll -d "$STAGE/input"
java -Djava.awt.headless=true -cp "$WIN/build/install/Parnevis/lib/*" local.voice2text.windows.MainKt \
  --write-ico "$STAGE/Parnevis.ico" "$ROOT/android/store/parnevis-icon-512.png"

# --temp: without it jpackage makes a temp folder with SecureRandom, whose seeding crashes the JVM under Wine.
wine "$CACHE/jdk-x64/bin/jpackage.exe" --type app-image --name Parnevis \
  --input "$(winpath "$STAGE/input")" --main-jar Parnevis.jar --main-class local.voice2text.windows.MainKt \
  --app-version "$VERSION" --icon "$(winpath "$STAGE/Parnevis.ico")" \
  --vendor 'Ahmad Boorghany' --description Parnevis \
  --add-modules 'java.base,java.desktop,java.logging,java.naming,jdk.crypto.ec,jdk.unsupported' \
  --java-options '-Xmx256m' --java-options '-XX:+UseSerialGC' \
  --java-options '-Djna.boot.library.path=$APPDIR' --java-options '-Djna.nounpack=true' \
  --temp "$(winpath "$STAGE/jpackage-temp")" --dest "$(winpath "$STAGE/out")" 2>&1 | grep -v 'affinity\|FS volume label' || true
[ -f "$STAGE/out/Parnevis/Parnevis.exe" ] || { echo "jpackage failed" >&2; exit 1; }

ZIP="$WIN/dist/Parnevis-$VERSION-build$BUILD-windows-x64.zip"
rm -f "$ZIP" && (cd "$STAGE/out" && python3 -m zipfile -c "$ZIP" Parnevis)
ls -lh "$ZIP"

ISCC="$WINEPREFIX/drive_c/InnoSetup/ISCC.exe"
if [ ! -f "$ISCC" ]; then
  [ -s "$CACHE/innosetup.exe" ] || curl -fsSL -o "$CACHE/innosetup.exe" "https://github.com/jrsoftware/issrc/releases/download/is-6_7_4/innosetup-6.7.4.exe"
  xvfb-run -a wine "$CACHE/innosetup.exe" /VERYSILENT /SUPPRESSMSGBOXES /NORESTART /CURRENTUSER '/DIR=C:\InnoSetup' /NOICONS || true
  [ -f "$ISCC" ] || { echo "Inno Setup could not be installed under Wine (it is 32-bit: needs wine32:i386). No installer." >&2; exit 2; }
fi

wine "$ISCC" /Qp "/DVersion=$VERSION" "/DBuild=$BUILD" "/DAppDir=$(winpath "$STAGE/out/Parnevis")" \
  "/DIconFile=$(winpath "$STAGE/Parnevis.ico")" "/DOutDir=$(winpath "$WIN/dist")" "$(winpath "$WIN/installer.iss")" 2>&1 \
  | grep -v 'FS volume label' || true
SETUP="$WIN/dist/Parnevis-$VERSION-build$BUILD-Setup.exe"
[ -s "$SETUP" ] || { echo "Inno Setup failed" >&2; exit 1; }
ls -lh "$SETUP"
echo "Parnevis for Windows $VERSION (build $BUILD)"
