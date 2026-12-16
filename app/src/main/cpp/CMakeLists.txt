cmake_minimum_required(VERSION 3.22.1)
project(translator_jni LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# llama.cpp 源码由 scripts/fetch-deps.sh 下载到本目录的 llama.cpp/
set(LLAMA_DIR ${CMAKE_CURRENT_LIST_DIR}/llama.cpp)
if(NOT EXISTS ${LLAMA_DIR}/CMakeLists.txt)
    message(FATAL_ERROR "缺少 llama.cpp 源码，请先运行 scripts/fetch-deps.sh")
endif()

# 按 llama.cpp 官方安卓示例：CPU 计算部分编译成多个版本（armv8.0 / 8.2+dotprod / 8.6+i8mm …），
# 运行时按手机芯片自动挑能用的最快版本。之前固定用 armv8.2+dotprod，老芯片（如骁龙 680/665）会因非法指令闪退。
set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_SYSTEM_ARCH "ARM")
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(GGML_SYSTEM_ARCH "x86")
endif()

add_subdirectory(${LLAMA_DIR} build-llama)

# 看上下文的亲密程度打分小模型（intimacy_*）编进同一个库，共用同一份 llama.cpp，不再另链一份
add_library(translator_jni SHARED llama_jni.cpp translator_core.cpp intimacy_jni.cpp intimacy_core.cpp)
target_include_directories(translator_jni PRIVATE ${LLAMA_DIR}/include ${LLAMA_DIR}/ggml/include)
target_link_libraries(translator_jni PRIVATE llama ggml android log)
target_compile_options(translator_jni PRIVATE -O3)
