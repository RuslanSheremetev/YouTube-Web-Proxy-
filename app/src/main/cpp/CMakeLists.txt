cmake_minimum_required(VERSION 3.22.1)
project("ytproxy_jni" C)

set(HEV_INCLUDE_DIR ${CMAKE_SOURCE_DIR}/../jniLibs/include)
set(HEV_LIB_DIR ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI})

add_library(hev_jni SHARED hev_jni.c)
target_include_directories(hev_jni PRIVATE ${HEV_INCLUDE_DIR})

add_library(hev_socks5_tunnel SHARED IMPORTED)
set_target_properties(hev_socks5_tunnel PROPERTIES
    IMPORTED_LOCATION ${HEV_LIB_DIR}/libhev-socks5-tunnel.so)

find_library(log-lib log)
target_link_libraries(hev_jni hev_socks5_tunnel ${log-lib})
