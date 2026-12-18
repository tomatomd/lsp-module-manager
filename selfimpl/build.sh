#!/bin/bash
# Build and sign LSP 模块管家（自实现版）. No AndroidX or third-party dependencies.
set -euo pipefail
PROJ=$(cd "$(dirname "$0")" && pwd)

# 依赖工具（可通过环境变量覆盖，默认指向常见 Android SDK 路径）
AJ=${AJ:-${ANDROID_HOME:-/opt/android-sdk}/platforms/android-34/android.jar}
AAPT2=${AAPT2:-aapt2}
D8JAR=${D8JAR:-${ANDROID_HOME:-/opt/android-sdk}/build-tools/36.0.0/lib/d8.jar}
APKSIGNER_JAR=${APKSIGNER_JAR:-${ANDROID_HOME:-/opt/android-sdk}/build-tools/36.0.0/lib/apksigner.jar}
ZIPALIGN=${ZIPALIGN:-zipalign}
KS=${KS:?请通过 KS 指定签名密钥库路径}
KS_PASS=${KS_PASS:?请通过 KS_PASS 指定密钥库口令}
KS_ALIAS=${KS_ALIAS:?请通过 KS_ALIAS 指定密钥别名}
VERSION_NAME=${VERSION_NAME:-1.0.4}
VERSION_CODE=${VERSION_CODE:-5}
OUT=${OUT:-lsp-module-manager-v$VERSION_NAME.apk}

cd "$PROJ"
rm -rf build
rm -f "$OUT"
mkdir -p build/classes build/dex build/gen

"$AAPT2" compile --dir src/main/res -o build/res.zip
"$AAPT2" link -o build/base.apk -I "$AJ" \
  --manifest src/main/AndroidManifest.xml build/res.zip \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  --java build/gen

javac -source 8 -target 8 -nowarn -encoding UTF-8 -cp "$AJ" \
  -d build/classes $(find src build/gen -name '*.java')

java -cp "$D8JAR" com.android.tools.r8.D8 \
  --min-api 26 --lib "$AJ" --output build/dex \
  $(find build/classes -name '*.class')

cp build/dex/classes.dex build/classes.dex
( cd build && zip -q -u base.apk classes.dex )
"$ZIPALIGN" -f -p 4 build/base.apk build/aligned.apk
java -jar "$APKSIGNER_JAR" sign \
  --ks "$KS" --ks-pass "pass:$KS_PASS" --ks-key-alias "$KS_ALIAS" \
  --out "$OUT" build/aligned.apk
java -jar "$APKSIGNER_JAR" verify --verbose --print-certs "$OUT"
ls -l "$OUT"
sha256sum "$OUT"
