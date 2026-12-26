cmake_minimum_required(VERSION 3.22)
project(hexspeech LANGUAGES C CXX)

include(FetchContent)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "Link Whisper and ggml into the JNI library" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "")
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "")
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "")
set(GGML_NATIVE OFF CACHE BOOL "")
set(GGML_OPENMP OFF CACHE BOOL "")
set(GGML_LLAMAFILE OFF CACHE BOOL "")
set(GGML_CPU_ARM_ARCH armv8-a CACHE STRING "")
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# Interactive decoding needs optimized kernels even in the debuggable APK.
add_compile_options($<$<CONFIG:Debug>:-O2>)
# Only the JNI entry points (JNIEXPORT) are exported; unused code, such as ggml's backend loader, is dropped.
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)
add_compile_options(-fvisibility=hidden -ffunction-sections -fdata-sections)
# A keyboard's process should not carry code that forks, executes programs, sets a ptracer or loads shared objects from
# a path: the patch keeps ggml_abort's backtrace in process (stock ggml forks gdb or lldb). A bump it no longer fits fails.
# whisper-state-timings.patch reads a decode's encoder and decoder time from its own state, and whisper-threadpool.patch
# lets a decode's state run on a thread pool kept with the model, which dictation keeps and Labs › Diagnostics compares.
# whisper-language-choice.patch lets Automatic pick a decode's language among those the person speaks, from
# the first window the decode encodes anyway.
find_program(PATCH_EXECUTABLE patch REQUIRED)
# Both projects cache patched sources across builds. A changed language API needs a fresh
# extraction even when the upstream archive and PATCH_COMMAND are unchanged.
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_LIST_DIR}/whisper-language-choice.patch")
file(SHA256 "${CMAKE_CURRENT_LIST_DIR}/whisper-language-choice.patch" LANGUAGE_PATCH)
string(SUBSTRING "${LANGUAGE_PATCH}" 0 12 LANGUAGE_PATCH)
FetchContent_Declare(whisper_cpp
    SOURCE_DIR "${CMAKE_CURRENT_BINARY_DIR}/_deps/whisper_cpp-${LANGUAGE_PATCH}"
    URL https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/d1be6fde11ac6e0407606b4e42fe72d34add8037
    URL_HASH SHA256=645445da884df6dbd52b30f82d7be7c01d1767c938714e477e786b88d529e9f4
    TLS_VERIFY ON
    PATCH_COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/ggml-no-debugger.patch
          COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/whisper-state-timings.patch
          COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/whisper-threadpool.patch
          COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/whisper-language-choice.patch)
FetchContent_MakeAvailable(whisper_cpp)

add_library(hexspeech SHARED hexspeech.cpp)
target_compile_features(hexspeech PRIVATE cxx_std_17)
target_link_libraries(hexspeech PRIVATE whisper android log)
target_link_options(hexspeech PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
add_custom_command(TARGET hexspeech POST_BUILD VERBATIM
    COMMAND ${CMAKE_COMMAND} -DNM=${CMAKE_NM} -DLIB=$<TARGET_FILE:hexspeech> -P ${CMAKE_CURRENT_LIST_DIR}/check-imports.cmake)

# Faster English dictation (Labs): transcribe.cpp at the commit desktop Hex pins, in a library of its own,
# libhexenglish.so, loaded only when that switch is on. It vendors its own ggml, which builds whisper.cpp's targets'
# names, so it is a separate CMake build. The same patch keeps ggml_abort in process, and a second one leaves only
# Parakeet in transcribe.cpp's model registry, so the linker drops the other families. Either failing to apply fails
# the build.
include(ExternalProject)
set(HEXENGLISH_FLAGS "-fvisibility=hidden -ffunction-sections -fdata-sections")
ExternalProject_Add(transcribe_cpp
    URL https://codeload.github.com/anomalyco/transcribe.cpp/tar.gz/60bed89dab84f7c1fddc3a17ad7fa8a27ddfba19
    URL_HASH SHA256=45dbe23f9d061ba9182ff93770c61fa608cd53c8f3b6503c4efca1c9fd1045f6
    TLS_VERIFY ON
    DOWNLOAD_EXTRACT_TIMESTAMP ON
    PATCH_COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/ggml-no-debugger.patch
        COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/transcribe-parakeet-only.patch
    CMAKE_ARGS -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE} -DANDROID_ABI=${ANDROID_ABI}
        -DANDROID_PLATFORM=${ANDROID_PLATFORM} -DANDROID_STL=${ANDROID_STL}
        -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=${ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES}
        -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM} -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON
        "-DCMAKE_C_FLAGS=${HEXENGLISH_FLAGS}" "-DCMAKE_CXX_FLAGS=${HEXENGLISH_FLAGS} -fvisibility-inlines-hidden"
        -DTRANSCRIBE_BUILD_TESTS=OFF -DTRANSCRIBE_BUILD_EXAMPLES=OFF -DTRANSCRIBE_BUILD_TOOLS=OFF -DTRANSCRIBE_METAL=OFF
        -DTRANSCRIBE_VULKAN=OFF -DTRANSCRIBE_USE_SYSTEM_BLAS=OFF -DTRANSCRIBE_USE_OPENMP=OFF -DTRANSCRIBE_BUILD_SHARED=OFF
        -DTRANSCRIBE_GGML_BACKEND_DL=OFF -DTRANSCRIBE_INSTALL=OFF -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF
        -DGGML_CPU_ARM_ARCH=armv8-a
    INSTALL_COMMAND ""
    BUILD_BYPRODUCTS <BINARY_DIR>/src/libtranscribe.a <BINARY_DIR>/ggml/src/libggml.a
        <BINARY_DIR>/ggml/src/libggml-cpu.a <BINARY_DIR>/ggml/src/libggml-base.a)
ExternalProject_Get_Property(transcribe_cpp SOURCE_DIR BINARY_DIR)
add_library(hexenglish SHARED hexenglish.cpp)
add_dependencies(hexenglish transcribe_cpp)
target_compile_features(hexenglish PRIVATE cxx_std_17)
target_include_directories(hexenglish PRIVATE ${SOURCE_DIR}/include)
target_link_libraries(hexenglish PRIVATE -Wl,--start-group ${BINARY_DIR}/src/libtranscribe.a ${BINARY_DIR}/ggml/src/libggml.a
    ${BINARY_DIR}/ggml/src/libggml-cpu.a ${BINARY_DIR}/ggml/src/libggml-base.a -Wl,--end-group android log)
target_link_options(hexenglish PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
add_custom_command(TARGET hexenglish POST_BUILD VERBATIM
    COMMAND ${CMAKE_COMMAND} -DNM=${CMAKE_NM} -DLIB=$<TARGET_FILE:hexenglish> -P ${CMAKE_CURRENT_LIST_DIR}/check-imports.cmake)

# Dictation on the phone's NPU: libhexnpu.so, hexspeech.cpp once more against a newer whisper.cpp whose ggml runs Whisper's
# encoder on Qualcomm's Hexagon (benchmark/acceleration.md). A library of its own, loaded only in the NPU's own process
# (NpuService), which opens one session with the DSP in its life and is ended rather than closing it (npu/session.h);
# libhexspeech.so stays as it is for every phone and every fallback. whisper-encoder-device.patch keeps the decoder on
# the processor, where it is faster, and ggml-hexagon-without-sdk.patch builds the phone's side without Qualcomm's SDK, from
# its published FastRPC headers. app/build.gradle.kts fetches the DSP's side, which must be of this ggml's version.
ExternalProject_Add(fastrpc_headers
    URL https://codeload.github.com/qualcomm/fastrpc/tar.gz/cee3789f0dad7238908acf3c6fded7d17a71ba6a
    URL_HASH SHA256=71f8294aebc9ad0a440293ae64976e9a0610d97235234639d7c0eef2c83acec6
    TLS_VERIFY ON
    DOWNLOAD_EXTRACT_TIMESTAMP ON
    CONFIGURE_COMMAND "" BUILD_COMMAND "" INSTALL_COMMAND "")
ExternalProject_Get_Property(fastrpc_headers SOURCE_DIR)
set(FASTRPC_INCLUDE ${SOURCE_DIR}/inc)
set(HEXNPU_ARCH armv8.2-a+dotprod+fp16+i8mm)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_LIST_DIR}/ggml-hexagon-without-sdk.patch")
file(SHA256 "${CMAKE_CURRENT_LIST_DIR}/ggml-hexagon-without-sdk.patch" HEXAGON_PATCH)
string(SUBSTRING "${HEXAGON_PATCH}" 0 12 HEXAGON_PATCH)
# The patched ggml-hexagon.cpp includes npu/session.h, whose rules libhexnpu.so's own sources share: both are built anew
# when it changes.
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_LIST_DIR}/npu/session.h")
file(SHA256 "${CMAKE_CURRENT_LIST_DIR}/npu/session.h" HEXAGON_SESSION)
string(SUBSTRING "${HEXAGON_SESSION}" 0 12 HEXAGON_SESSION)
string(APPEND HEXAGON_PATCH "-${HEXAGON_SESSION}")
ExternalProject_Add(whisper_npu
    SOURCE_DIR "${CMAKE_CURRENT_BINARY_DIR}/whisper_npu-prefix/src/whisper_npu-${LANGUAGE_PATCH}-${HEXAGON_PATCH}"
    BINARY_DIR "${CMAKE_CURRENT_BINARY_DIR}/whisper_npu-prefix/src/whisper_npu-build-${LANGUAGE_PATCH}-${HEXAGON_PATCH}"
    URL https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/c331e9ca30b539cb5104150cabd654b6d6cd011c
    URL_HASH SHA256=eb9477674d4688b6ceb2681730b1ebb7967c14330e951a8dd30a925feaa11643
    TLS_VERIFY ON
    DOWNLOAD_EXTRACT_TIMESTAMP ON
    DEPENDS fastrpc_headers
    PATCH_COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/ggml-no-debugger.patch
        COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/whisper-state-timings.patch
        COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/whisper-threadpool.patch
        COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/whisper-language-choice.patch
        COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/whisper-encoder-device.patch
        COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/ggml-hexagon-without-sdk.patch
    CMAKE_ARGS -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE} -DANDROID_ABI=${ANDROID_ABI}
        -DANDROID_PLATFORM=${ANDROID_PLATFORM} -DANDROID_STL=${ANDROID_STL}
        -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=${ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES}
        -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM} -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON
        "-DCMAKE_C_FLAGS=${HEXENGLISH_FLAGS}" "-DCMAKE_CXX_FLAGS=${HEXENGLISH_FLAGS} -fvisibility-inlines-hidden"
        -DBUILD_SHARED_LIBS=OFF -DWHISPER_BUILD_TESTS=OFF -DWHISPER_BUILD_EXAMPLES=OFF -DWHISPER_BUILD_SERVER=OFF
        -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DGGML_CPU_ARM_ARCH=${HEXNPU_ARCH} -DGGML_HEXAGON=ON
        -DHEX_FASTRPC_INCLUDE=${FASTRPC_INCLUDE} -DHEX_NPU_DIR=${CMAKE_CURRENT_LIST_DIR}/npu
    BUILD_COMMAND ${CMAKE_COMMAND} --build <BINARY_DIR> --target whisper
    INSTALL_COMMAND ""
    BUILD_BYPRODUCTS <BINARY_DIR>/src/libwhisper.a <BINARY_DIR>/ggml/src/libggml.a <BINARY_DIR>/ggml/src/libggml-cpu.a
        <BINARY_DIR>/ggml/src/libggml-base.a <BINARY_DIR>/ggml/src/ggml-hexagon/libggml-hexagon.a)
ExternalProject_Get_Property(whisper_npu SOURCE_DIR BINARY_DIR)
# The phone's own libcdsprpc.so, by name (its soname). Not called .so here, which Gradle would put in the APK.
add_library(cdsprpc_names SHARED npu/libcdsprpc.c)
target_compile_options(cdsprpc_names PRIVATE -fvisibility=default)
target_link_options(cdsprpc_names PRIVATE -Wl,-soname,libcdsprpc.so)
set_target_properties(cdsprpc_names PROPERTIES NO_SONAME ON OUTPUT_NAME cdsprpc PREFIX "" SUFFIX .names LIBRARY_OUTPUT_DIRECTORY ${CMAKE_CURRENT_BINARY_DIR})
add_library(hexnpu SHARED hexspeech.cpp npu/hexnpu.cpp npu/driver.cpp npu/htp_iface.c)
add_dependencies(hexnpu whisper_npu cdsprpc_names)
target_compile_features(hexnpu PRIVATE cxx_std_17)
target_compile_definitions(hexnpu PRIVATE HEX_NPU)
target_compile_options(hexnpu PRIVATE -march=${HEXNPU_ARCH} $<$<COMPILE_LANGUAGE:CXX>:-include${CMAKE_CURRENT_LIST_DIR}/npu/jni-names.h>)
target_include_directories(hexnpu PRIVATE ${SOURCE_DIR}/include ${SOURCE_DIR}/ggml/include ${SOURCE_DIR}/ggml/src/ggml-hexagon npu)
target_include_directories(hexnpu SYSTEM PRIVATE ${FASTRPC_INCLUDE})
target_link_libraries(hexnpu PRIVATE -Wl,--start-group ${BINARY_DIR}/src/libwhisper.a ${BINARY_DIR}/ggml/src/libggml.a
    ${BINARY_DIR}/ggml/src/libggml-cpu.a ${BINARY_DIR}/ggml/src/libggml-base.a
    ${BINARY_DIR}/ggml/src/ggml-hexagon/libggml-hexagon.a -Wl,--end-group ${CMAKE_CURRENT_BINARY_DIR}/cdsprpc.names android log)
target_link_options(hexnpu PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--version-script=${CMAKE_CURRENT_LIST_DIR}/npu/exports.map)
add_custom_command(TARGET hexnpu POST_BUILD VERBATIM
    COMMAND ${CMAKE_COMMAND} -DNM=${CMAKE_NM} -DLIB=$<TARGET_FILE:hexnpu> -P ${CMAKE_CURRENT_LIST_DIR}/check-imports.cmake)
