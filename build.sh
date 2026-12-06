#!/bin/bash
# No-gradle Android APK build: aapt2 -> kotlinc -> d8 -> package -> sign.
set -e
export JAVA_HOME=~/.local/jdk
export PATH=$JAVA_HOME/bin:$PATH
ROOT=$(cd "$(dirname "$0")" && pwd)   # works from any clone path
APPDIR=${APPDIR:-$ROOT/app}
OUT=${OUT:-$ROOT/build}
APK=${APK:-$ROOT/Paisa.apk}
# set PKG to install a side-by-side copy (own data) for UI testing: PKG=com.paisa.app.dev APK=... OUT=... ./build.sh
RENAME=${PKG:+--rename-manifest-package $PKG}
# The signing key lives outside build/: a new key cannot update the installed app, and uninstall wipes all data.
KS=${KS:-$HOME/.android/paisa.keystore}
cd "$APPDIR"; mkdir -p assets   # git does not track empty dirs
BT=~/.local/android/android-14
AJ=~/.local/android/android-34-ext12/android.jar
rm -rf "$OUT"/classes "$OUT"/dex; mkdir -p "$OUT"/classes "$OUT"/dex

echo "== aapt2 compile"
$BT/aapt2 compile --dir res -o "$OUT"/res.zip

echo "== aapt2 link"
$BT/aapt2 link -o "$OUT"/app-unsigned.apk -I "$AJ" \
  --manifest AndroidManifest.xml -A assets --min-sdk-version 26 --target-sdk-version 34 \
  --java "$OUT"/rjava $RENAME --auto-add-overlay "$OUT"/res.zip

echo "== R.java"
mkdir -p "$OUT"/rjava
javac -source 17 -target 17 -classpath "$AJ" -d "$OUT"/classes $(find "$OUT"/rjava -name '*.java')

echo "== self-check"
mkdir -p "$OUT"/test
~/.local/kotlinc/bin/kotlinc -jvm-target 17 -d "$OUT"/test src/com/paisa/app/SmsParse.kt src/com/paisa/app/Bayes.kt src/com/paisa/app/Learn.kt src/com/paisa/app/Remind.kt "$ROOT"/test/Test.kt
java -cp "$OUT/test:$HOME/.local/kotlinc/lib/kotlin-stdlib.jar" TestKt

echo "== category SQL check"
python3 "$ROOT"/test/cat_check.py

echo "== kotlinc"
~/.local/kotlinc/bin/kotlinc -jvm-target 17 -classpath "$AJ:$OUT/classes" -d "$OUT"/classes $(find src -name '*.kt')

echo "== d8"
$BT/d8 --lib "$AJ" ~/.local/kotlinc/lib/kotlin-stdlib.jar --release --min-api 26 \
  --output "$OUT"/dex $(find "$OUT"/classes -name '*.class')

echo "== package"
OUT="$OUT" python3 - <<'EOF'
import zipfile, os
out = os.path.abspath(os.path.expanduser(os.environ["OUT"]))
src = os.path.join(out, "app-unsigned.apk")
dst = os.path.join(out, "app-aligned.apk")
dex = os.path.join(out, "dex", "classes.dex")
zin = zipfile.ZipFile(src)
zout = zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED)
for n in zin.namelist():
    if n == "classes.dex":
        continue
    if n == "resources.arsc":
        zout.writestr(zipfile.ZipInfo(n), zin.read(n), zipfile.ZIP_STORED)
    else:
        zout.writestr(n, zin.read(n))
zout.write(dex, "classes.dex")
zout.close()
print("packaged")
EOF

if [ ! -f "$KS" ]; then
  echo "!! No signing key at $KS. A new key cannot update an installed Paisa (uninstall wipes data)." >&2
  echo "!! Copy the old key there, or set NEWKEY=1 to create one." >&2
  [ "${NEWKEY:-}" = 1 ] || exit 1
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -keystore "$KS" -alias androiddebugkey \
    -storepass android -keypass android -dname "CN=Paisa Debug,O=Paisa,C=IN" \
    -keyalg RSA -keysize 2048 -validity 10000
  echo "!! New key created. Back up $KS now." >&2
fi

echo "== zipalign + sign"
$BT/zipalign -f 4 "$OUT"/app-aligned.apk "$OUT"/app-unsigned-aligned.apk
$BT/apksigner sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out "$APK" "$OUT"/app-unsigned-aligned.apk
$BT/apksigner verify "$APK" && echo "BUILD OK: $APK ($(du -h "$APK" | cut -f1))"
