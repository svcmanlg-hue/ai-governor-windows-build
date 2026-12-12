# v0.8.0-localai — builds libtechnotellm.so (the JNI bridge only).
#
# The llama.cpp / ggml libraries are prebuilt and committed under
# app/src/main/jniLibs/arm64-v8a (see tools/build-llama-android.sh: they are
# llama.cpp v1.1.1 built with the Android NDK 27.1 for arm64-v8a, stripped).
# Gradle packages those .so files into the APK next to this one, and the
# Kotlin side loads them in order: ggml-base, ggml-cpu, ggml, llama, then this.
cmake_minimum_required(VERSION 3.22.1)
project(technotellm CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(technotellm SHARED llm_jni.cpp)

target_include_directories(technotellm PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/llama-include)

# Import libraries point at the same .so files that ship in jniLibs.
set(LLAMA_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI})
if(NOT EXISTS ${LLAMA_DIR}/libllama.so)
    message(FATAL_ERROR "libllama.so missing at ${LLAMA_DIR}")
endif()

add_library(llama SHARED IMPORTED)
set_target_properties(llama PROPERTIES IMPORTED_LOCATION ${LLAMA_DIR}/libllama.so)
add_library(ggml SHARED IMPORTED)
set_target_properties(ggml PROPERTIES IMPORTED_LOCATION ${LLAMA_DIR}/libggml.so)
add_library(ggml-base SHARED IMPORTED)
set_target_properties(ggml-base PROPERTIES IMPORTED_LOCATION ${LLAMA_DIR}/libggml-base.so)
add_library(ggml-cpu SHARED IMPORTED)
set_target_properties(ggml-cpu PROPERTIES IMPORTED_LOCATION ${LLAMA_DIR}/libggml-cpu.so)

target_link_libraries(technotellm
    llama
    ggml
    ggml-cpu
    ggml-base
    android
    log)

target_link_options(technotellm PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
