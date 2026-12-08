cmake_minimum_required(VERSION 3.22.1)
project(fretlogic_resampler LANGUAGES C CXX)

# 将官方 SpeexDSP（BSD-3-Clause）的 resample.c / speex_resampler.h / arch.h / stack_alloc.h
# 放置于 src/main/cpp/speexdsp/ 目录
add_library(fretlogic_resampler SHARED
    resampler_jni.cpp
    speexdsp/resample.c
)

target_include_directories(fretlogic_resampler PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/speexdsp
)

target_compile_definitions(fretlogic_resampler PRIVATE
    OUTSIDE_SPEEX
    FLOATING_POINT
    RANDOM_PREFIX=fretlogic_speex
)

find_library(log-lib log)
target_link_libraries(fretlogic_resampler ${log-lib} m)
target_link_options(fretlogic_resampler PRIVATE "-Wl,-z,max-page-size=16384")
