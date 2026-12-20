cmake_minimum_required(VERSION 3.22.1)
project(cairn_llama LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)

set(LLAMA_CPP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/llama.cpp")

add_library(cairn_llama SHARED
    cairn_llama_jni.cpp
)

if(EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt" AND EXISTS "${LLAMA_CPP_DIR}/include/llama.h" AND EXISTS "${LLAMA_CPP_DIR}/src/llama.cpp")
    message(STATUS "Cairn: Building vendored llama.cpp (b5120) from ${LLAMA_CPP_DIR}")

    # Mandatory offline, mobile-safe build flags (zero network/curl/openssl, no host -march=native).
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
    set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
    set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
    set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
    set(GGML_CUDA OFF CACHE BOOL "" FORCE)
    set(GGML_METAL OFF CACHE BOOL "" FORCE)
    set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
    set(GGML_SYCL OFF CACHE BOOL "" FORCE)
    set(GGML_HIP OFF CACHE BOOL "" FORCE)
    set(GGML_RPC OFF CACHE BOOL "" FORCE)
    set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
    set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
    set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

    # Optimize tensor kernels even in debug builds so interactive token speeds stay usable.
    if(NOT CMAKE_BUILD_TYPE STREQUAL "Release")
        set(CMAKE_C_FLAGS_DEBUG "${CMAKE_C_FLAGS_DEBUG} -O2")
        set(CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} -O2")
    endif()

    add_subdirectory("${LLAMA_CPP_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/llama_cpp_build" EXCLUDE_FROM_ALL)

    target_compile_definitions(cairn_llama PRIVATE CAIRN_HAS_LLAMA_CPP=1)
    target_include_directories(cairn_llama PRIVATE
        "${LLAMA_CPP_DIR}/include"
        "${LLAMA_CPP_DIR}/ggml/include"
    )
    target_link_libraries(cairn_llama PRIVATE llama ggml ggml-cpu log android)
else()
    message(WARNING "Cairn: third_party/llama.cpp not vendored; building JNI shell + GGUF header validator only (CAIRN_HAS_LLAMA_CPP=0)")
    target_compile_definitions(cairn_llama PRIVATE CAIRN_HAS_LLAMA_CPP=0)
    target_link_libraries(cairn_llama PRIVATE log)
endif()
