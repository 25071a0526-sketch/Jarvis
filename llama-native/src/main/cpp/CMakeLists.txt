cmake_minimum_required(VERSION 3.22.1)
project(jarvis_llama LANGUAGES C CXX)

set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Release-style optimization even in debug, hidden visibility, armv8.2-a+fp16+dotprod
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O3 -DNDEBUG -fvisibility=hidden -march=armv8.2-a+fp16+dotprod")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -O3 -DNDEBUG -fvisibility=hidden -march=armv8.2-a+fp16+dotprod")
set(CMAKE_C_FLAGS_DEBUG "${CMAKE_C_FLAGS_DEBUG} -O3 -DNDEBUG")
set(CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} -O3 -DNDEBUG")

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_STATIC ON CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS OFF CACHE BOOL "" FORCE)

set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_ALL_WARNINGS OFF CACHE BOOL "" FORCE)

add_subdirectory(
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp"
    llama_build
    EXCLUDE_FROM_ALL
)

add_library(jarvis_llama SHARED llama_jni.cpp)

target_include_directories(jarvis_llama PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp/include"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp/ggml/include"
)

target_compile_options(jarvis_llama PRIVATE -O3 -DNDEBUG -fvisibility=hidden -march=armv8.2-a+fp16+dotprod)
target_link_options(jarvis_llama PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)

target_link_libraries(jarvis_llama PRIVATE llama log android)
