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

# A second copy for older arm64 chips without the dot-product / half-float maths (raven575 12-20: an Android 11
# tablet crashed when Whisper started). Same code, plain armv8-a, built as its own project so its libraries don't
# clash with the ones above. Whisper.kt loads this one only when the chip lacks those features (slower, no crash).
if(ANDROID_ABI STREQUAL "arm64-v8a")
    include(ExternalProject)
    set(V8_LIBS ${CMAKE_CURRENT_BINARY_DIR}/whisper-v8-libs)
    ExternalProject_Add(whisper_v8_build
        SOURCE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/whisper.cpp
        BINARY_DIR ${CMAKE_CURRENT_BINARY_DIR}/whisper-v8-build
        CMAKE_ARGS
            -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}
            -DANDROID_ABI=${ANDROID_ABI}
            -DANDROID_PLATFORM=${ANDROID_PLATFORM}
            -DANDROID_STL=${ANDROID_STL}
            -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM}
            -DCMAKE_BUILD_TYPE=Release
            -DCMAKE_ARCHIVE_OUTPUT_DIRECTORY=${V8_LIBS}
            -DBUILD_SHARED_LIBS=OFF
            -DGGML_NATIVE=OFF
            -DGGML_OPENMP=OFF
            -DGGML_CPU_ARM_ARCH=armv8-a
            -DWHISPER_BUILD_TESTS=OFF
            -DWHISPER_BUILD_EXAMPLES=OFF
            -DWHISPER_BUILD_SERVER=OFF
        INSTALL_COMMAND ""
        BUILD_BYPRODUCTS
            ${V8_LIBS}/libwhisper.a ${V8_LIBS}/libggml.a ${V8_LIBS}/libggml-cpu.a ${V8_LIBS}/libggml-base.a)
    add_library(hbwhisper_v8 SHARED whisper_jni.c)
    add_dependencies(hbwhisper_v8 whisper_v8_build)
    target_compile_options(hbwhisper_v8 PRIVATE -O3)
    target_include_directories(hbwhisper_v8 PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}/whisper.cpp/include ${CMAKE_CURRENT_SOURCE_DIR}/whisper.cpp/ggml/include)
    target_link_libraries(hbwhisper_v8 PRIVATE
        ${V8_LIBS}/libwhisper.a ${V8_LIBS}/libggml.a ${V8_LIBS}/libggml-cpu.a ${V8_LIBS}/libggml-base.a log m)
    set_target_properties(hbwhisper_v8 PROPERTIES LINKER_LANGUAGE CXX)
endif()
