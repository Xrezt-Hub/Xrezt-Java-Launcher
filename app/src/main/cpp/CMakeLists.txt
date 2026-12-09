cmake_minimum_required(VERSION 3.22.1)
project("onyx_runtime" C CXX)

add_library(onyx_runtime SHARED
    onyx_runtime.cpp
)

find_library(log-lib log)
find_library(android-lib android)
find_library(dl-lib dl)

target_link_libraries(onyx_runtime
    ${log-lib}
    ${android-lib}
    ${dl-lib}
)
