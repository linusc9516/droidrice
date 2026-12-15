#!/bin/sh
set -eu
cd "$(dirname "$0")"
root=$(cd ../.. && pwd)
sdk="$root/private/toolchain"
export JAVA_HOME="$sdk/jdk-21.0.13.1+2/Contents/Home"
export PATH="$JAVA_HOME/bin:$sdk/tools/android-37.0:$PATH"
android="$sdk/platform/android-37.0/android.jar"
out="$root/output/MochaPages.apk"
work=$(mktemp -d "$root/output/pages.XXXXXX")
javac --release 17 -Xlint:all -Werror -cp "$android" -d "$work" PageMode.java PageService.java
d8 --min-api 30 --lib "$android" --output "$work" "$work"/local/mocha/pages/*.class
aapt2 compile --dir res -o "$work/resources.zip"
aapt2 link -I "$android" --manifest AndroidManifest.xml -o "$work/app.apk" "$work/resources.zip"
(cd "$work" && zip -q app.apk classes.dex && zipalign 4 app.apk aligned.apk)
umask 077
keys="$root/private/signing"
mkdir -p "$keys"
if [ ! -f "$keys/pages.p12" ]; then
    if [ ! -f "$keys/pass" ]; then openssl rand -hex 32 > "$keys/pass"; fi
    keytool -genkeypair -keystore "$keys/pages.p12" -storepass:file "$keys/pass" \
        -alias pages -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Mocha Pages"
fi
apksigner sign --ks "$keys/pages.p12" --ks-pass "file:$keys/pass" --out "$work/signed.apk" "$work/aligned.apk"
apksigner verify --verbose "$work/signed.apk"
zipalign -c 4 "$work/signed.apk"
cp "$work/signed.apk" "$out"
aapt2 dump permissions "$out"
