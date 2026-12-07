cmake_minimum_required(VERSION 3.22.1)
project(jarvis_whisper LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Release-style optimization even in debug, hidden visibility, baseline armv8-a (no SIGILL)
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O3 -fvisibility=hidden -march=armv8-a")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -O3 -fvisibility=hidden -march=armv8-a")

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_STATIC ON CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS OFF CACHE BOOL "" FORCE)

set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS OFF CACHE BOOL "" FORCE)

add_subdirectory(
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/whisper.cpp"
    whisper_build
    EXCLUDE_FROM_ALL
)

add_library(jarvis_whisper SHARED whisper_jni.cpp)

target_include_directories(jarvis_whisper PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/whisper.cpp/include"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/whisper.cpp/ggml/include"
)

target_compile_options(jarvis_whisper PRIVATE -O3 -fvisibility=hidden -march=armv8-a)
target_link_options(jarvis_whisper PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)

target_link_libraries(jarvis_whisper PRIVATE whisper log android)
