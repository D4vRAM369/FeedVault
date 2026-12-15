# Traducción en el dispositivo (D-050): slimt (motor de los modelos Bergamot de Mozilla) + descompresor zstd,
# en una sola libfeedvault_translate.so. Todo se compila desde el código fuente (submódulos fijados a un commit):
# F-Droid solo necesita el NDK y CMake.
cmake_minimum_required(VERSION 3.22.1)
project(feedvault_translate CXX C)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Opciones de slimt: biblioteca estática, sin tests ni bindings de Python/Java, sentencepiece incluido.
set(WITH_TESTS OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED OFF CACHE BOOL "" FORCE)
set(BUILD_STATIC ON CACHE BOOL "" FORCE)
set(BUILD_PYTHON OFF CACHE BOOL "" FORCE)
set(BUILD_JNI OFF CACHE BOOL "" FORCE)
set(USE_BUILTIN_SENTENCEPIECE ON CACHE BOOL "" FORCE)
set(SPM_ENABLE_SHARED OFF CACHE BOOL "" FORCE)
set(SPM_ENABLE_TCMALLOC OFF CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(USE_NEON ON CACHE BOOL "" FORCE) # NEON siempre existe en arm64
endif()

# -ffp-contract=off: sin él ARM fusiona multiplicaciones y sumas (FMA), el redondeo cambia y algunos tokens salen
#   basura (lo documenta Offline Translator). Nada de -ffast-math por lo mismo.
# -ffile-prefix-map: rutas estables dentro del binario (build reproducible).
# Secciones + gc-sections + strip: fuera el código que no se usa y los símbolos.
set(FV_FLAGS "-ffp-contract=off -ffunction-sections -fdata-sections -fvisibility=hidden -ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=. -Wno-builtin-macro-redefined")
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} ${FV_FLAGS}")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} ${FV_FLAGS} -fvisibility-inlines-hidden")
set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,--gc-sections -Wl,--strip-all -Wl,--build-id=none")

# slimt busca sus cabeceras desde la raíz del proyecto que lo incluye.
set(SLIMT_SOURCE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/slimt)
include_directories(${SLIMT_SOURCE_DIR} ${CMAKE_BINARY_DIR}/slimt)
add_subdirectory(${SLIMT_SOURCE_DIR} slimt EXCLUDE_FROM_ALL)

# zstd: solo la parte de descomprimir (los modelos de Mozilla vienen en .zst). Sin ensamblador x86 ni hilos.
file(GLOB ZSTD_SOURCES zstd/lib/common/*.c zstd/lib/decompress/*.c)
add_library(zstd_decompress STATIC ${ZSTD_SOURCES})
target_compile_definitions(zstd_decompress PRIVATE ZSTD_DISABLE_ASM=1)
target_include_directories(zstd_decompress PUBLIC zstd/lib)

add_library(feedvault_translate SHARED bergamot_jni.cpp)
target_link_libraries(feedvault_translate PRIVATE slimt-static zstd_decompress log)
# NDK r27 needs explicit ELF LOAD alignment for devices using 16 KB memory pages.
target_link_options(feedvault_translate PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,-z,common-page-size=16384")
