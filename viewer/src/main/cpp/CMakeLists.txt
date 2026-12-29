cmake_minimum_required(VERSION 3.22)
project(heviewer)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
if(NOT EXISTS "${CUBISM_SDK}/Core/lib/android/${ANDROID_ABI}/libLive2DCubismCore.a")
    message(FATAL_ERROR "Set CUBISM_SDK to your licensed CubismSdkForNative-5-r.5 directory")
endif()
add_library(Live2DCubismCore STATIC IMPORTED)
set_target_properties(Live2DCubismCore PROPERTIES
    IMPORTED_LOCATION "${CUBISM_SDK}/Core/lib/android/${ANDROID_ABI}/libLive2DCubismCore.a"
    INTERFACE_INCLUDE_DIRECTORIES "${CUBISM_SDK}/Core/include")
set(FRAMEWORK_SOURCE OpenGL)
add_subdirectory("${CUBISM_SDK}/Framework" Framework)
target_compile_definitions(Framework PUBLIC CSM_TARGET_ANDROID_ES2)

include(FetchContent)
FetchContent_Declare(quickjs
    URL https://bellard.org/quickjs/quickjs-2025-09-13-2.tar.xz
    URL_HASH SHA256=996c6b5018fc955ad4d06426d0e9cb713685a00c825aa5c0418bd53f7df8b0b4)
FetchContent_MakeAvailable(quickjs)
add_library(rules STATIC ${quickjs_SOURCE_DIR}/quickjs.c ${quickjs_SOURCE_DIR}/dtoa.c
    ${quickjs_SOURCE_DIR}/libregexp.c ${quickjs_SOURCE_DIR}/libunicode.c ${quickjs_SOURCE_DIR}/cutils.c)
target_compile_options(rules INTERFACE "-iquote${quickjs_SOURCE_DIR}")
target_compile_definitions(rules PRIVATE _GNU_SOURCE CONFIG_VERSION="2025-09-13")
add_library(heviewer SHARED Live.cpp)
target_link_libraries(heviewer Framework Live2DCubismCore rules GLESv2 android log)
