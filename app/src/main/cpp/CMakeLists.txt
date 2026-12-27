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

# ---------------------------------------------------------------------------------------------------------------
# D-010L：VoxNexus-MT-0.6B 翻译小模型（标准档提速，每句约为 1.8B 的 1/7 耗时）。运行库 voxnexus-mt.cpp 是 llama.cpp 的分叉，
# ggml/llama 目标名和符号都和上面那份重名：单独配置、整套静态编译、符号全部隐藏，再包成 libvnx_jni.so，
# 只导出 JNI 函数（Java_com_offlinetranslator_app_mt_VnxBridge_*）。源码由 scripts/fetch-deps.sh 下载到 voxnexus-mt.cpp/。
set(VNX_DIR ${CMAKE_CURRENT_LIST_DIR}/voxnexus-mt.cpp)
if(EXISTS ${VNX_DIR}/CMakeLists.txt)
    include(ExternalProject)
    # 编一份 libvnx_jni<后缀>.so：[cpu_args] 是 ggml 的 CPU 指令集参数
    function(add_vnx suffix cpu_args)
        set(VNX_BIN ${CMAKE_CURRENT_BINARY_DIR}/vnx-build${suffix})
        set(VNX_LIBS
            ${VNX_BIN}/tools/voxnexus-mt/libvoxnexus-mt.a ${VNX_BIN}/src/libllama.a ${VNX_BIN}/ggml/src/libggml.a
            ${VNX_BIN}/ggml/src/libggml-cpu.a ${VNX_BIN}/ggml/src/libggml-base.a)
        ExternalProject_Add(vnx_ext${suffix}
            SOURCE_DIR ${VNX_DIR}
            BINARY_DIR ${VNX_BIN}
            CMAKE_ARGS
                -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE} -DANDROID_ABI=${ANDROID_ABI} -DANDROID_PLATFORM=${ANDROID_PLATFORM}
                -DANDROID_STL=c++_shared -DCMAKE_BUILD_TYPE=Release -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM}
                -DBUILD_SHARED_LIBS=OFF -DCMAKE_POSITION_INDEPENDENT_CODE=ON
                "-DCMAKE_C_FLAGS=-fvisibility=hidden" "-DCMAKE_CXX_FLAGS=-fvisibility=hidden -fvisibility-inlines-hidden"
                -DGGML_BACKEND_DL=OFF -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF ${cpu_args}
                -DLLAMA_CURL=OFF -DLLAMA_OPENSSL=OFF -DLLAMA_BUILD_COMMON=ON -DLLAMA_BUILD_TOOLS=ON -DLLAMA_BUILD_TESTS=OFF
                -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF -DLLAMA_BUILD_APP=OFF -DLLAMA_BUILD_MTMD=OFF
            BUILD_COMMAND ${CMAKE_COMMAND} --build ${VNX_BIN} --target voxnexus-mt
            INSTALL_COMMAND ""
            BUILD_BYPRODUCTS ${VNX_LIBS})
        add_library(vnx_jni${suffix} SHARED vnx_jni.cpp)
        add_dependencies(vnx_jni${suffix} vnx_ext${suffix})
        target_include_directories(vnx_jni${suffix} PRIVATE ${VNX_DIR}/tools/voxnexus-mt)
        target_compile_options(vnx_jni${suffix} PRIVATE -O3 -fvisibility=hidden)
        target_link_libraries(vnx_jni${suffix} PRIVATE ${VNX_LIBS} -Wl,--exclude-libs,ALL android log dl)
    endfunction()
    if(ANDROID_ABI STREQUAL "arm64-v8a")
        # 通用版：要求 dotprod（骁龙 845 及以后都有；没有的手机 Kotlin 侧不加载，见 VnxBridge.available）
        add_vnx("" "-DGGML_SYSTEM_ARCH=ARM;-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16")
        # 排查清单第十一节 N3：新芯片版（ARMv8.6 i8mm 整数矩阵乘，骁龙 8 Gen 1 及以后），4 位权重的矩阵乘走 i8mm 核；
        # 混元那份本来就按芯片自动挑（GGML_CPU_ALL_VARIANTS），小模型原来只有上面那一版。Kotlin 侧 cpuinfo 有 i8mm 时加载这份
        add_vnx("_i8mm" "-DGGML_SYSTEM_ARCH=ARM;-DGGML_CPU_ARM_ARCH=armv8.6-a+dotprod+i8mm+fp16")
    else()
        # 模拟器（x86_64）只做能跑的功能测试：不用 AVX，任何 x86-64 都能跑
        add_vnx("" "-DGGML_SYSTEM_ARCH=x86;-DGGML_AVX=OFF;-DGGML_AVX2=OFF;-DGGML_FMA=OFF;-DGGML_F16C=OFF;-DGGML_BMI2=OFF")
    endif()
else()
    message(WARNING "没有 voxnexus-mt.cpp 源码（scripts/fetch-deps.sh），不编 VoxNexus 翻译小模型，标准档照旧全用混元 1.8B")
endif()

# ---------------------------------------------------------------------------------------------------------------
# D-001P 拍照翻译：文字检测/识别模型用 sherpa-onnx 自带的 libonnxruntime.so 跑（不另带一份 onnxruntime）。
# 头文件由 scripts/fetch-deps.sh 下载到 ort/（版本与 jniLibs 里的 libonnxruntime.so 一致，D-004E 起 1.32.0）。
set(ORT_SO ${CMAKE_CURRENT_LIST_DIR}/../jniLibs/${ANDROID_ABI}/libonnxruntime.so)
if(EXISTS ${ORT_SO} AND EXISTS ${CMAKE_CURRENT_LIST_DIR}/ort/onnxruntime_c_api.h)
    add_library(ort_shared SHARED IMPORTED)
    set_target_properties(ort_shared PROPERTIES IMPORTED_LOCATION ${ORT_SO})
    add_library(ocr_jni SHARED ocr_jni.cpp)
    target_include_directories(ocr_jni PRIVATE ${CMAKE_CURRENT_LIST_DIR}/ort)
    target_compile_options(ocr_jni PRIVATE -O2)
    target_link_libraries(ocr_jni PRIVATE ort_shared android log)
else()
    message(WARNING "没有 libonnxruntime.so 或 ort/ 头文件（scripts/fetch-deps.sh），不编拍照翻译的文字识别")
endif()

# ---------------------------------------------------------------------------------------------------------------
# D-001Y 韩语、老挝语识别：TinyASR（Rust 编好的静态库，scripts/fetch-deps.sh 下载到 tinyasr/<架构>/）。符号全部隐藏，只导出 JNI 函数。
set(TINY_DIR ${CMAKE_CURRENT_LIST_DIR}/tinyasr)
if(EXISTS ${TINY_DIR}/${ANDROID_ABI}/libtinyasr.a)
    add_library(tiny_jni SHARED tiny_jni.cpp)
    target_include_directories(tiny_jni PRIVATE ${TINY_DIR})
    target_compile_options(tiny_jni PRIVATE -O2 -fvisibility=hidden)
    target_link_libraries(tiny_jni PRIVATE ${TINY_DIR}/${ANDROID_ABI}/libtinyasr.a -Wl,--exclude-libs,ALL android log dl m)
else()
    message(WARNING "没有 TinyASR 静态库（scripts/fetch-deps.sh），韩语、老挝语识别退回原来的模型")
endif()
