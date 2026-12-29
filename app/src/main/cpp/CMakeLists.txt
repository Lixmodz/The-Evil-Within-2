cmake_minimum_required(VERSION 3.22.1)
project(tew2vulkan)

add_library(tew2vulkan SHARED native_vulkan.cpp)
find_library(log-lib log)
find_library(vulkan-lib vulkan)

target_compile_features(tew2vulkan PRIVATE cxx_std_17)
target_link_libraries(tew2vulkan ${vulkan-lib} ${log-lib})
