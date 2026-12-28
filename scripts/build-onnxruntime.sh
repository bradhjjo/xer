#!/bin/bash
# Build the ONNX Runtime that reads replies aloud: the version app/build.gradle.kts names, for the CPU
# only and with only the operators the voice model uses (app/native/onnxruntime/supertonic.ops.config).
# Microsoft's library also has WebGPU, NNAPI, XNNPACK and every other operator, which made it 40% of
# the APK. The Java classes still come from Microsoft's package.
#
# It writes app/src/main/jniLibs/arm64-v8a/libonnxruntime.so and libonnxruntime4j_jni.so. Both are
# checked in, so building the app doesn't need this; run it again after changing the version or the operators.
#
# Needs: ANDROID_HOME, ANDROID_NDK_HOME, JAVA_HOME, CMake 3.28 or later, Ninja and Python 3. JOBS sets how
# many files to compile at once (each can take over 1 GB of memory).
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
VERSION=$(sed -n 's/.*onnxruntime-android:\([0-9.]*\)".*/\1/p' "$ROOT/app/build.gradle.kts")
WORK=${WORK:-$ROOT/build/onnxruntime}
SRC="$WORK/src/onnxruntime"
OUT="$ROOT/app/src/main/jniLibs/arm64-v8a"
BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$(uname -s | tr '[:upper:]' '[:lower:]')-x86_64/bin"
API=26

[ -d "$SRC" ] || git clone -q --depth 1 -b "v$VERSION" https://github.com/microsoft/onnxruntime.git "$SRC"

root=()
[ "$(id -u)" != 0 ] || root=(--allow_running_as_root)  # as in a container
python3 "$SRC/tools/ci_build/build.py" ${root[@]+"${root[@]}"} --build_dir "$WORK/out" --config Release --update --build \
  --targets onnxruntime --parallel "${JOBS:-2}" --skip_tests --skip_submodule_sync --cmake_generator Ninja \
  --android --android_abi arm64-v8a --android_api $API \
  --android_sdk_path "$ANDROID_HOME" --android_ndk_path "$ANDROID_NDK_HOME" \
  --build_shared_lib --disable_types sparsetensor optional float4 float8 \
  --include_ops_by_config "$ROOT/app/native/onnxruntime/supertonic.ops.config" \
  --cmake_extra_defines CMAKE_CXX_SCAN_FOR_MODULES=OFF onnxruntime_BUILD_UNIT_TESTS=OFF \
  CMAKE_PROJECT_onnxruntime_INCLUDE="$ROOT/app/native/onnxruntime/size.cmake"

# The JNI library by hand: its Gradle build wants the whole Java package. Microsoft's own can't be used,
# as it needs the NNAPI entry point this build leaves out.
headers="$WORK/jni-headers"
mkdir -p "$headers" "$OUT"
"$JAVA_HOME/bin/javac" -proc:none -nowarn -d "$headers/classes" -h "$headers" \
  $(find "$SRC/java/src/main/java" "$SRC/java/src/main/jvm" -name '*.java' ! -name module-info.java)
"$BIN/aarch64-linux-android$API-clang" -shared -fPIC -O2 -fvisibility=hidden -ffunction-sections \
  -I"$headers" -I"$WORK/out/Release" -I"$SRC/orttraining/orttraining/training_api/include" -I"$SRC/include/onnxruntime/core/session" -I"$SRC/include" \
  -I"$SRC/include/onnxruntime/core/providers/cpu" "$SRC"/java/src/main/native/*.c \
  -Wl,-soname,libonnxruntime4j_jni.so -Wl,--gc-sections -Wl,-z,max-page-size=16384 \
  -L"$WORK/out/Release" -lonnxruntime -o "$OUT/libonnxruntime4j_jni.so"
cp "$WORK/out/Release/libonnxruntime.so" "$OUT/"
"$BIN/llvm-strip" --strip-unneeded "$OUT"/libonnxruntime*.so
ls -l "$OUT"
