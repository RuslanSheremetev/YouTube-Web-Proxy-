cmake_minimum_required(VERSION 3.22.1)
project("ytproxy_jni" C)

add_library(hev_jni SHARED hev_jni.c)

find_library(log-lib log)
find_library(dl-lib dl)

target_link_libraries(hev_jni ${log-lib} ${dl-lib})
