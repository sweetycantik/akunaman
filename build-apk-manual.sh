#!/bin/bash
# Build APK manual TANPA Gradle daemon.
# Dipakai karena di VM ini koneksi TCP loopback (yang dipakai Gradle
# untuk bicara dengan daemon-nya) diblokir runtime — jadi `gradle
# assembleDebug` gagal dengan "Could not receive a message from the daemon"
# padahal kodenya benar. Script ini hanya memakai proses lokal
# (aapt2, kotlinc, javac, d8, zipalign, apksigner) yang tidak butuh TCP.
#
# Kebutuhan (sudah disiapkan saat build pertama):
#   JAVA_HOME  -> JDK 17 (mis. ~/jdk17)
#   ANDROID_HOME -> Android SDK dengan platforms/android-34 dan
#                   build-tools/34.0.0 (mis. ~/Android/Sdk)
#   KOTLINC    -> folder kotlinc hasil unzip kotlin-compiler (mis. ~/kotlinc)
# Jalankan dari root proyek:  ./build-apk-manual.sh
# Hasil: manual-build/akunakaman-debug.apk
set -euo pipefail

JAVA_HOME="${JAVA_HOME:-$HOME/jdk17}"
ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
KOTLINC_HOME="${KOTLINC:-$HOME/kotlinc}"
export PATH="$JAVA_HOME/bin:$PATH"

SDK="$ANDROID_HOME"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
KOTLINC_BIN="$KOTLINC_HOME/bin/kotlinc"
STDLIB="$KOTLINC_HOME/lib/kotlin-stdlib.jar"

for f in "$JAVA_HOME/bin/java" "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$PLATFORM" "$KOTLINC_BIN" "$STDLIB"; do
  [ -e "$f" ] || { echo "HILANG: $f"; exit 1; }
done

OUT="$PWD/manual-build"
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "== 1/7 aapt2 compile (resources) =="
"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/compiled-res.zip"

echo "== 2/7 aapt2 link (manifest + R.java + APK dasar) =="
"$BT/aapt2" link -o "$OUT/app.unaligned.apk" \
  --manifest app/src/main/AndroidManifest.xml \
  -I "$PLATFORM" \
  -R "$OUT/compiled-res.zip" \
  --java "$OUT/gen" \
  --auto-add-overlay \
  --min-sdk-version 28 --target-sdk-version 34 \
  --version-code 8 --version-name 1.4.2

echo "== 3/7 javac (R.java -> .class, dulu supaya kotlinc bisa lihat R) =="
"$JAVA_HOME/bin/javac" -cp "$PLATFORM" -d "$OUT/classes" \
  "$OUT/gen/com/akunaman/app/R.java"

echo "== 4/7 kotlinc (sumber Kotlin -> .class) =="
"$KOTLINC_BIN" -cp "$PLATFORM:$OUT/classes" -d "$OUT/classes" \
  -jvm-target 17 -nowarn \
  app/src/main/java/com/akunaman/app/*.kt

echo "== 5/7 d8 (class -> dex) =="
# d8 tidak mau menerima folder .class mentah (file .kotlin_module
# ikut terbaca), jadi .class di-jar dulu.
"$JAVA_HOME/bin/jar" --create --file "$OUT/classes.jar" -C "$OUT/classes" .
"$BT/d8" --lib "$PLATFORM" --output "$OUT/dex" \
  "$OUT/classes.jar" "$STDLIB"

echo "== 6/7 masukkan classes.dex ke APK + zipalign =="
python3 - "$OUT/app.unaligned.apk" "$OUT/dex/classes.dex" << 'PY'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, "a", zipfile.ZIP_DEFLATED) as z:
    z.write(dex, "classes.dex")
print("dex ditambahkan ke", apk)
PY
"$BT/zipalign" -f -p 4 "$OUT/app.unaligned.apk" "$OUT/app.apk"

echo "== 7/7 apksigner (debug keystore lokal) =="
# Keystore disimpan di root proyek (bukan di manual-build yang dihapus
# tiap build) supaya tanda tangan APK sama di semua versi — APK baru
# bisa dipasang sebagai update di atas APK lama tanpa uninstall dulu.
KEYSTORE="$PWD/debug.keystore"
if [ ! -f "$KEYSTORE" ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KEYSTORE" \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android \
    -dname "CN=Android Debug,O=Android,C=US" -noprompt
fi
"$BT/apksigner" sign --ks "$KEYSTORE" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$OUT/akunakaman-debug.apk" "$OUT/app.apk"

echo "== verifikasi =="
"$BT/apksigner" verify --verbose "$OUT/akunakaman-debug.apk"
"$BT/aapt2" dump badging "$OUT/akunakaman-debug.apk" | head -8
ls -lh "$OUT/akunakaman-debug.apk"
echo "SELESAI: $OUT/akunakaman-debug.apk"
