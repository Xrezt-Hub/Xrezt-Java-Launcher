cmake_minimum_required(VERSION 3.22.1)
project("pojavexec" C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

add_library(pojavexec SHARED
    exit_hook.c
    linker_bridge.c
    egl_bridge.c
    input_bridge.c
    jre_launcher.c
)

target_compile_options(pojavexec PRIVATE
    -Wall
    -Wextra
    -Wno-unused-parameter
    -Wno-unused-function
    -fvisibility=default
)

find_library(log-lib log)
find_library(android-lib android)
find_library(dl-lib dl)
find_library(egl-lib EGL)
find_library(gles-lib GLESv2)

target_link_libraries(pojavexec
    ${log-lib}
    ${android-lib}
    ${dl-lib}
    ${egl-lib}
    ${gles-lib}
)
