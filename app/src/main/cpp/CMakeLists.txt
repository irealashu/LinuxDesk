cmake_minimum_required(VERSION 3.22.1)
project("linuxcore_pty" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(
    linuxcore_pty
    SHARED
    pty_engine.cpp
)

target_compile_options(
    linuxcore_pty
    PRIVATE
    -Wall
    -Wextra
    -O2
    -fvisibility=hidden
)

target_link_options(
    linuxcore_pty
    PRIVATE
    "-Wl,-z,max-page-size=16384"
)

find_library(log-lib log)

target_link_libraries(
    linuxcore_pty
    PRIVATE
    ${log-lib}
)
