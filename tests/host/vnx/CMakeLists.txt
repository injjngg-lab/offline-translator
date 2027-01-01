# D-010L：同一进程里 App 的混元推理（App 版 llama.cpp，和安卓一样编成共享库）+ VoxNexus（分叉 llama.cpp，静态、符号隐藏）
# 交替翻译，验证两份 ggml/llama 互不干扰。编法和 app/src/main/cpp/CMakeLists.txt 的 vnx_jni 一致。
cmake_minimum_required(VERSION 3.22)
project(vnx_coexist LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CORE_DIR ${CMAKE_CURRENT_LIST_DIR}/../../../app/src/main/cpp)
set(LLAMA_DIR ${CORE_DIR}/llama.cpp)
set(VNX_DIR ${CORE_DIR}/voxnexus-mt.cpp)

set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
foreach(o LLAMA_BUILD_COMMON LLAMA_BUILD_TESTS LLAMA_BUILD_EXAMPLES LLAMA_BUILD_TOOLS LLAMA_BUILD_SERVER LLAMA_BUILD_APP LLAMA_CURL LLAMA_OPENSSL GGML_OPENMP)
    set(${o} OFF CACHE BOOL "" FORCE)
endforeach()
add_subdirectory(${LLAMA_DIR} build-llama)

include(ExternalProject)
set(VNX_BIN ${CMAKE_CURRENT_BINARY_DIR}/vnx-build)
set(VNX_LIBS ${VNX_BIN}/tools/voxnexus-mt/libvoxnexus-mt.a ${VNX_BIN}/src/libllama.a ${VNX_BIN}/ggml/src/libggml.a
             ${VNX_BIN}/ggml/src/libggml-cpu.a ${VNX_BIN}/ggml/src/libggml-base.a)
ExternalProject_Add(vnx_ext
    SOURCE_DIR ${VNX_DIR}
    BINARY_DIR ${VNX_BIN}
    CMAKE_ARGS -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF -DCMAKE_POSITION_INDEPENDENT_CODE=ON
        "-DCMAKE_C_FLAGS=-fvisibility=hidden" "-DCMAKE_CXX_FLAGS=-fvisibility=hidden -fvisibility-inlines-hidden"
        -DGGML_BACKEND_DL=OFF -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF
        -DLLAMA_CURL=OFF -DLLAMA_OPENSSL=OFF -DLLAMA_BUILD_COMMON=ON -DLLAMA_BUILD_TOOLS=ON -DLLAMA_BUILD_TESTS=OFF
        -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF -DLLAMA_BUILD_APP=OFF -DLLAMA_BUILD_MTMD=OFF
    BUILD_COMMAND ${CMAKE_COMMAND} --build ${VNX_BIN} --target voxnexus-mt voxnexus-mt-cli
    INSTALL_COMMAND ""
    BUILD_BYPRODUCTS ${VNX_LIBS})
add_library(vnx_host SHARED vnx_host.cpp)
add_dependencies(vnx_host vnx_ext)
target_include_directories(vnx_host PRIVATE ${VNX_DIR}/tools/voxnexus-mt)
target_compile_options(vnx_host PRIVATE -O3 -fvisibility=hidden)
target_link_libraries(vnx_host PRIVATE ${VNX_LIBS} -Wl,--exclude-libs,ALL pthread dl)

add_executable(coexist coexist.cpp ${CORE_DIR}/translator_core.cpp)
target_include_directories(coexist PRIVATE ${CORE_DIR} ${LLAMA_DIR}/include ${LLAMA_DIR}/ggml/include)
target_link_libraries(coexist PRIVATE llama ggml vnx_host)
