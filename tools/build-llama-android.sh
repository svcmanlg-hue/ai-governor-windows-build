#!/usr/bin/env bash
# v0.8.0-localai — rebuilds the prebuilt llama.cpp libraries committed under
# app/src/main/jniLibs/arm64-v8a.
#
# Only needed when the llama.cpp version changes. The committed .so files are
# the output of this script, stripped; the app module links its own JNI bridge
# (app/src/main/cpp/llm_jni.cpp) against them.
#
#   llama.cpp: v1.1.1  (https://github.com/ggml-org/llama.cpp)
#   NDK:       27.1.12297006   CMake: 3.30.5 (from the Android SDK)
#   ABI:       arm64-v8a, android-26, c++_static, OpenMP off, ggml native off
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$(pwd)"

SDK="${ANDROID_SDK_ROOT:-/workspace/.toolchain/android-sdk}"
NDK="$SDK/ndk/27.1.12297006"
CMAKE="$SDK/cmake/3.30.5/bin/cmake"
NINJA="$SDK/cmake/3.30.5/bin/ninja"
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"

WORK="${WORK:-$ROOT/../v08-work}"
SRC="$WORK/llama.cpp-1.1.1"
BUILD="$WORK/build-llama-arm64"

if [ ! -d "$SRC" ]; then
    mkdir -p "$WORK"
    curl -L --fail -o "$WORK/llama.cpp-v1.1.1.tar.gz" \
        https://github.com/ggml-org/llama.cpp/archive/refs/tags/v1.1.1.tar.gz
    tar -xzf "$WORK/llama.cpp-v1.1.1.tar.gz" -C "$WORK"
fi

"$CMAKE" -S "$SRC" -B "$BUILD" -G Ninja \
    -DCMAKE_MAKE_PROGRAM="$NINJA" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON \
    -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_TOOLS=OFF -DLLAMA_BUILD_EXAMPLES=OFF \
    -DLLAMA_BUILD_SERVER=OFF -DLLAMA_BUILD_COMMON=OFF -DLLAMA_BUILD_APP=OFF \
    -DLLAMA_BUILD_UI=OFF -DGGML_OPENMP=OFF -DGGML_NATIVE=OFF -DGGML_CCACHE=OFF \
    -DLLAMA_OPENSSL=OFF -DGGML_BACKEND_DL=OFF

"$CMAKE" --build "$BUILD" -j"$(nproc)"

mkdir -p app/src/main/jniLibs/arm64-v8a
for lib in libllama.so libggml.so libggml-base.so libggml-cpu.so; do
    cp "$BUILD/bin/$lib" "app/src/main/jniLibs/arm64-v8a/$lib"
    "$STRIP" --strip-unneeded "app/src/main/jniLibs/arm64-v8a/$lib"
done
ls -l app/src/main/jniLibs/arm64-v8a
