#!/bin/sh
set -eu
cd "$(dirname "$0")"
root=$(cd ../.. && pwd)

if [ -n "${ANDROID_HOME:-}" ]; then
    sdk="$ANDROID_HOME"
elif [ -n "${ANDROID_SDK_ROOT:-}" ]; then
    sdk="$ANDROID_SDK_ROOT"
elif [ -d "$root/private/toolchain/platform" ]; then
    sdk="$root/private/toolchain"
else
    echo "Set ANDROID_HOME to an Android SDK with platform 37 and build-tools." >&2
    exit 1
fi

if [ -z "${JAVA_HOME:-}" ] && [ -d "$root/private/toolchain/jdk-21.0.13.1+2/Contents/Home" ]; then
    JAVA_HOME="$root/private/toolchain/jdk-21.0.13.1+2/Contents/Home"
    export JAVA_HOME
fi
if [ -n "${JAVA_HOME:-}" ]; then PATH="$JAVA_HOME/bin:$PATH"; fi

tools=""
if [ -d "$sdk/tools/android-37.0" ]; then
    tools="$sdk/tools/android-37.0"
else
    tools=$(for dir in "$sdk"/build-tools/*; do
        if [ -d "$dir" ]; then printf '%s\n' "$dir"; fi
    done | sort -V | tail -n 1)
fi
if [ -z "$tools" ] || [ ! -x "$tools/aapt2" ]; then
    echo "Could not find Android build-tools under $sdk." >&2
    exit 1
fi
PATH="$tools:$PATH"
export PATH

android=$(for jar in "$sdk"/platforms/android-*/android.jar "$sdk"/platform/android-*/android.jar; do
    if [ -f "$jar" ]; then printf '%s\n' "$jar"; fi
done | sort -V | tail -n 1)
if [ -z "$android" ]; then
    echo "Could not find android.jar under $sdk (install platform 37)." >&2
    exit 1
fi

out="$root/output/DroidRice-0.15.9.apk"
work=$(mktemp -d "$root/output/offset.XXXXXX")
jq -er '"package local.mocha.offset; final class Colors {" + (.palette | to_entries | map("static final int " + .key + " = 0x" + .value[1:] + ";") | join(" ")) + "}"' "$root/config.json" > "$work/Colors.java"
mkdir "$work/assets"
if [ -f "$root/reference/app-pages.jpg" ]; then
    cp "$root/reference/app-pages.jpg" "$work/assets/app-pages.jpg"
fi
jq -er '"package local.mocha.offset; final class Layout {" + (.layout + {canvasWidth:.canvas.width} | to_entries | map("static final int " + .key + " = " + (.value|tostring) + ";") | join(" ")) + "}"' "$root/config.json" > "$work/Layout.java"
aapt2 compile --dir res -o "$work/resources.zip"
aapt2 link -A "$work/assets" -I "$android" --manifest AndroidManifest.xml --java "$work/gen" -o "$work/app.apk" "$work/resources.zip"
javac --release 17 -Xlint:all -Werror -cp "$android" -d "$work" "$work/Colors.java" "$work/Layout.java" "$work/gen/local/mocha/offset/R.java" SetupUi.java Gallery.java GalleryFeed.java GallerySetup.java WallpaperFeed.java WallpaperSetup.java LastFm.java LastFmSetup.java LastAccount.java LastSetup.java SpotifyAccount.java SpotifyLibrary.java SpotifySetup.java Heart.java CalendarFeed.java CalendarSetup.java FocusParser.java FocusFeed.java FocusSetup.java NowPlaying.java Dashboard.java WallpaperFft.java OffsetService.java MailTokens.java MailFeed.java InboxWidget.java WeatherFeed.java WeatherWidget.java MailSetup.java WeatherSetup.java WidgetJobs.java
d8 --min-api 30 --lib "$android" --output "$work" "$work"/local/mocha/offset/*.class
(cd "$work" && zip -q app.apk classes.dex && zipalign 4 app.apk aligned.apk)
keys="${DROIDRICE_SIGNING_DIR:-$root/private/signing}"
keystore="${DROIDRICE_KEYSTORE:-$keys/pages.p12}"
passfile="${DROIDRICE_KEYSTORE_PASS_FILE:-$keys/pass}"
if [ ! -f "$keystore" ] || [ ! -f "$passfile" ]; then
    echo "Missing signing key. Set DROIDRICE_KEYSTORE and DROIDRICE_KEYSTORE_PASS_FILE." >&2
    exit 1
fi
apksigner sign --ks "$keystore" --ks-pass "file:$passfile" --out "$work/signed.apk" "$work/aligned.apk"
apksigner verify --verbose "$work/signed.apk"
zipalign -c 4 "$work/signed.apk"
cp "$work/signed.apk" "$out"
aapt2 dump permissions "$out"
