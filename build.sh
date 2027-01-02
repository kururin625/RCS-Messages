#!/bin/bash
# SPDX-License-Identifier: GPL-2.0-or-later
# Copyright (C) 2026 oddbyte
set -euo pipefail
cd "$(dirname "$0")"

read -r VC VN < VERSION
: "${ANDROID_HOME:?set ANDROID_HOME to the SDK root}"
: "${ANDROID_NDK:?set ANDROID_NDK to the NDK root}"
: "${KS:?set KS to the signing keystore}"
: "${KS_PASS:?set KS_PASS to the keystore password}"
# Messages: keep the password in this script only; the build tools it runs (cargo, cmake, crate build
# scripts) don't get it in their environment. apksigner gets it just for its own run below.
export -n KS_PASS
KS_ALIAS="${KS_ALIAS:-a}"
BT="$ANDROID_HOME/build-tools/${BUILD_TOOLS:-37.0.0}"
AJ="${ANDROID_JAR:-$(ls -d "$ANDROID_HOME"/platforms/*/android.jar | LC_ALL=C sort | tail -n 1)}"
HOST="${ANDROID_HOST_TAG:-linux-x86_64}"
TB="$ANDROID_NDK/toolchains/llvm/prebuilt/$HOST/bin"
DB_URL=https://oddbyte.dev/git/oddbyte/droidbard.git
DB="${DROIDBARD_DIR:-build/droidbard}"
ABIS="arm64-v8a armeabi-v7a x86_64 x86"

mkdir -p build out
if [ -d "$DB/.git" ]; then
    git -C "$DB" fetch -q "$DB_URL"
    git -C "$DB" reset -q --hard FETCH_HEAD
else
    git clone -q "$DB_URL" "$DB"
fi
# Messages: pin droidbard so a build never pulls unreviewed code. Bump on purpose after reading the diff.
DB_COMMIT="${DROIDBARD_COMMIT:-7ef3d0153e3d5fe7e48d12cef19e1172bedb3371}"
git -C "$DB" reset -q --hard "$DB_COMMIT"
echo "droidbard $(git -C "$DB" rev-parse --short HEAD)"
"$DB/build.sh"

for abi in $ABIS; do
    case $abi in
        arm64-v8a) rt=aarch64-linux-android; cl=aarch64-linux-android31-clang ;;
        armeabi-v7a) rt=armv7-linux-androideabi; cl=armv7a-linux-androideabi31-clang ;;
        x86_64) rt=x86_64-linux-android; cl=x86_64-linux-android31-clang ;;
        x86) rt=i686-linux-android; cl=i686-linux-android31-clang ;;
    esac
    ev=$(echo "$rt" | tr 'a-z-' 'A-Z_')
    export "CARGO_TARGET_${ev}_LINKER=$TB/$cl"
    export "CC_${rt//-/_}=$TB/$cl"
    export "AR_${rt//-/_}=$TB/llvm-ar"
    CARGO_TARGET_DIR="$PWD/build/mls" cargo build --manifest-path mls/Cargo.toml --release --locked --target "$rt"
    mkdir -p "build/so/$abi"
    cp "build/mls/$rt/release/libmls_engine.so" "$DB/out/$abi/libdroidbard.so" "build/so/$abi/"
done

T=build/apk
rm -rf "$T"
mkdir -p "$T/cls" "$T/dex" "$T/gen"
"$BT/aapt2" compile --dir src/res -o "$T/res.zip"
"$BT/aapt2" link -I "$AJ" --manifest src/AndroidManifest.xml --rename-manifest-package app.kururin.messages -o "$T/base.apk" --java "$T/gen" \
    --min-sdk-version 31 --target-sdk-version 36 --version-code "${VERSION_CODE:-$VC}" --version-name "${VERSION_NAME:-$VN}" \
    -A src/assets "$T/res.zip"
mapfile -t JS < <({ ls src/*.java; find "$DB/java" "$T/gen" -name '*.java'; } | LC_ALL=C sort)
javac -nowarn --release 17 -cp "$AJ" -d "$T/cls" "${JS[@]}"
find "$T/cls" -name '*.class' | LC_ALL=C sort > "$T/cls.txt"
"$BT/d8" --output "$T/dex" --lib "$AJ" --min-api 31 @"$T/cls.txt"
(cd "$T/dex" && zip -q -X ../base.apk classes*.dex)

# Messages: one APK w/ the native code of every phone type, instead of one APK per type
mkdir -p "$T/lib"
cp "$T/base.apk" "$T/u.apk"
for abi in $ABIS; do
    mkdir -p "$T/lib/$abi"
    cp build/so/"$abi"/*.so "$T/lib/$abi/"
done
(cd "$T" && zip -q -X -r u.apk lib)
"$BT/zipalign" -f -p 4 "$T/u.apk" "$T/al.apk"
rm -f out/*.apk
KS_PASS="$KS_PASS" "$BT/apksigner" sign --ks "$KS" --ks-pass env:KS_PASS --ks-key-alias "$KS_ALIAS" --out out/messages-universal.apk "$T/al.apk"
rm -f out/messages-universal.apk.idsig
sha256sum out/*.apk
