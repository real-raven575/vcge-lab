# Offline Whisper speech-to-text (raven575 12-08 card: "Whisper base, about 60 MB").
# whisper.cpp (MIT) is fetched by CI into ./whisper.cpp at a pinned version and checked by its fingerprint.
cmake_minimum_required(VERSION 3.22.1)
project(hbwhisper C CXX)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
# Phones since about 2018 have the faster arm64 dot-product and half-float maths.
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif()
# Always optimised, even in the debug app: unoptimised Whisper is many times slower.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/whisper.cpp whisper-build)

add_library(hbwhisper SHARED whisper_jni.c)
target_compile_options(hbwhisper PRIVATE -O3)
target_link_libraries(hbwhisper PRIVATE whisper log)
