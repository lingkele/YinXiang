#!/usr/bin/env bash
# Build the native library for both ABIs and stage assets + jniLibs into the app.
#   ANDROID_SDK  default D:/AndroidDev/sdk
#   usage: bash android/build_native.sh [x86_64] [arm64-v8a]
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_SDK:-D:/AndroidDev/sdk}"
NDK="$SDK/ndk/29.0.14206865"
CMAKE="$SDK/cmake/3.31.6/bin/cmake.exe"
NINJA="$SDK/cmake/3.31.6/bin/ninja.exe"
GLSLANG="$ROOT/tools/glslang/bin/glslangValidator.exe"
STRIP="$NDK/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-strip.exe"
ABIS=("$@")
[ ${#ABIS[@]} -eq 0 ] && ABIS=(x86_64 arm64-v8a)

for ABI in "${ABIS[@]}"; do
  BUILD="$ROOT/android/build/$ABI"
  "$CMAKE" -S "$ROOT/android" -B "$BUILD" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-29 \
    -DCMAKE_BUILD_TYPE=Release \
    -DSPEKTRALAB_GLSLANG="$GLSLANG" \
    -DCMAKE_MAKE_PROGRAM="$NINJA" >/dev/null
  "$CMAKE" --build "$BUILD" -j 12 --target yinxiang_jni m0_bench
  mkdir -p "$ROOT/android/app/src/main/jniLibs/$ABI"
  cp "$BUILD/libyinxiang_jni.so" "$ROOT/android/app/src/main/jniLibs/$ABI/"
  # Strip debug symbols (22 MB -> ~3 MB per ABI); dynamic symbols including JNI_OnLoad are kept.
  "$STRIP" --strip-unneeded "$ROOT/android/app/src/main/jniLibs/$ABI/libyinxiang_jni.so"
done

# Engine resources -> assets/engine (unpacked by the app on first launch).
if [ ! -f "$ROOT/android/app/src/main/assets/engine/spektrafilm_constants.bin" ]; then
  mkdir -p "$ROOT/android/app/src/main/assets"
  rm -rf "$ROOT/android/app/src/main/assets/engine"
  cp -r "$ROOT/android/build/x86_64/spk_engine_build/resources" "$ROOT/android/app/src/main/assets/engine"
fi
echo "staged: $(ls "$ROOT/android/app/src/main/jniLibs") | $(du -sh "$ROOT/android/app/src/main/assets/engine" | cut -f1) assets"
