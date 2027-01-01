cmake_minimum_required(VERSION 3.20)
project(yinxiang_android LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS ON)

# Only the portable render core + Vulkan backend; no desktop host, no tests.
set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(SPEKTRALAB_BUILD_NATIVE_RAW OFF CACHE BOOL "" FORCE)
set(SPEKTRALAB_BUILD_HOST OFF CACHE BOOL "" FORCE)
set(SPEKTRALAB_BUILD_DESKTOP OFF CACHE BOOL "" FORCE)
set(SPEKTRALAB_BUILD_TEST_DLL OFF CACHE BOOL "" FORCE)

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../upstream/engine spk_engine_build)

add_executable(spk_p0 p0_smoke.cpp)
target_include_directories(spk_p0 PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/../upstream/engine/include
    ${CMAKE_CURRENT_SOURCE_DIR}/../upstream/engine/third_party/stb)
target_link_libraries(spk_p0 PRIVATE spektralab_engine)
add_dependencies(spk_p0 spektralab_vulkan_resources)

# M0 device benchmark (run via adb shell): perf + geometry probes.
add_executable(m0_bench m0_bench.cpp)
target_include_directories(m0_bench PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/../upstream/engine/include)
target_link_libraries(m0_bench PRIVATE spektralab_engine)
add_dependencies(m0_bench spektralab_vulkan_resources)

# JNI library loaded by the Compose app (libyinxiang_jni.so).
add_library(yinxiang_jni SHARED jni/yinxiang_jni.cpp)
target_include_directories(yinxiang_jni PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/../upstream/engine/include)
target_link_libraries(yinxiang_jni PRIVATE spektralab_engine)
add_dependencies(yinxiang_jni spektralab_vulkan_resources)
