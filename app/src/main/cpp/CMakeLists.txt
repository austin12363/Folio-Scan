cmake_minimum_required(VERSION 3.22.1)
project(folioscan_llama LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)

set(LLAMA_CPP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp")
set(FOLIOSCAN_HAS_LLAMA_CPP OFF)

if(EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    message(STATUS "FolioScan: linking third_party/llama.cpp from ${LLAMA_CPP_DIR}")
    set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
    set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
    set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
    set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)

    # Enable Vulkan backend when Android SDK / NDK Vulkan headers are present.
    find_package(Vulkan QUIET)
    if(Vulkan_FOUND)
        message(STATUS "FolioScan: Vulkan SDK/headers detected — enabling GGML_VULKAN")
        set(GGML_VULKAN ON CACHE BOOL "" FORCE)
    else()
        message(STATUS "FolioScan: Vulkan headers unavailable — building llama.cpp CPU backend")
        set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
    endif()

    add_subdirectory("${LLAMA_CPP_DIR}" "${CMAKE_BINARY_DIR}/llama_cpp_build")
    set(FOLIOSCAN_HAS_LLAMA_CPP ON)
else()
    message(STATUS "FolioScan: third_party/llama.cpp not found — compiling safe native stub bridge")
endif()

add_library(folioscan_llama SHARED
    llama_jni.cpp
)

find_library(LOG_LIB log)
find_library(ANDROID_LIB android)

target_link_libraries(folioscan_llama
    ${LOG_LIB}
    ${ANDROID_LIB}
)

if(FOLIOSCAN_HAS_LLAMA_CPP)
    target_compile_definitions(folioscan_llama PRIVATE FOLIOSCAN_HAS_LLAMA_CPP=1)
    target_include_directories(folioscan_llama PRIVATE "${LLAMA_CPP_DIR}/include")
    target_link_libraries(folioscan_llama llama ggml)
    if(Vulkan_FOUND)
        target_compile_definitions(folioscan_llama PRIVATE FOLIOSCAN_HAS_VULKAN=1)
    else()
        target_compile_definitions(folioscan_llama PRIVATE FOLIOSCAN_HAS_VULKAN=0)
    endif()
else()
    target_compile_definitions(folioscan_llama PRIVATE
        FOLIOSCAN_HAS_LLAMA_CPP=0
        FOLIOSCAN_HAS_VULKAN=0
    )
endif()

target_compile_options(folioscan_llama PRIVATE
    -Wall
    -Wextra
    -Wno-unused-parameter
    -O2
)
