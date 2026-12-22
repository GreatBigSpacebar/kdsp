cmake_minimum_required(VERSION 3.21)
project(kdsp_m0_gain VERSION 0.1.0 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")

include(FetchContent)

FetchContent_Declare(
    clap
    GIT_REPOSITORY https://github.com/free-audio/clap.git
    GIT_TAG 1.2.11
)
FetchContent_MakeAvailable(clap)

FetchContent_Declare(
    clap_wrapper
    GIT_REPOSITORY https://github.com/free-audio/clap-wrapper.git
    GIT_TAG v0.18.0
)
FetchContent_MakeAvailable(clap_wrapper)

add_library(kdsp_m0_gain_impl STATIC gain.cpp)
target_link_libraries(kdsp_m0_gain_impl PUBLIC clap)

# 1. CLAP
add_library(kdsp_m0_gain MODULE gain.cpp)
target_link_libraries(kdsp_m0_gain PRIVATE clap)
set_target_properties(kdsp_m0_gain PROPERTIES
    PREFIX ""
    SUFFIX ".clap"
)

# 2. VST3
if (COMMAND target_add_vst3_wrapper)
    add_library(kdsp_m0_gain_vst3 MODULE gain.cpp)
    target_link_libraries(kdsp_m0_gain_vst3 PRIVATE clap)
    target_add_vst3_wrapper(
        TARGET kdsp_m0_gain_vst3
        OUTPUT_NAME "KDSP Gain M0"
        SUPPORTS_ALL_NOTE_EXPRESSIONS FALSE
        BUNDLE_IDENTIFIER "com.example.kdsp.m0.gain"
        BUNDLE_VERSION "${PROJECT_VERSION}"
        MANUFACTURER_NAME "kdsp"
        MANUFACTURER_URL "https://example.com"
        MANUFACTURER_DOMAIN "com.example"
        MANUFACTURER_EMAIL "dev@example.com"
        SINGLE_FB_ENTRY TRUE
    )
endif()

# 3. Standalone
if (COMMAND target_add_standalone_wrapper)
    add_executable(kdsp_m0_gain_standalone)
    target_link_libraries(kdsp_m0_gain_standalone PRIVATE kdsp_m0_gain_impl)
    target_compile_definitions(kdsp_m0_gain_standalone PRIVATE HOSTED_CLAP_NAME="KDSP Gain M0")
    target_add_standalone_wrapper(
        TARGET kdsp_m0_gain_standalone
        OUTPUT_NAME "KDSP Gain M0"
        STATIC_WIN_RUNTIME ON
    )
endif()
