cmake_minimum_required(VERSION 3.22.1)
project(souchastnik)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# llama.cpp — git submodule third_party/llama.cpp, пин в tools/llama-cpp-pin.txt
# (ревизия с поддержкой архитектуры qwen35 / Gated DeltaNet).
#
# Варианты ggml-cpu (GGML_CPU_ALL_VARIANTS) — MODULE-библиотеки, ggml кладёт их
# в CMAKE_RUNTIME_OUTPUT_DIRECTORY; AGP забирает в APK только .so из
# CMAKE_LIBRARY_OUTPUT_DIRECTORY. Уравниваем до add_subdirectory.
set(CMAKE_RUNTIME_OUTPUT_DIRECTORY ${CMAKE_LIBRARY_OUTPUT_DIRECTORY})

add_subdirectory(${CMAKE_SOURCE_DIR}/../../../../third_party/llama.cpp
                 ${CMAKE_BINARY_DIR}/llama.cpp
                 EXCLUDE_FROM_ALL)

add_library(souchastnik SHARED llama_bridge.cpp)

target_link_libraries(souchastnik
    llama
    ggml
    android
    log)
