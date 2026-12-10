cmake_minimum_required(VERSION 3.22)
project(att23_stride_jni C)

if(NOT ANDROID)
  message(FATAL_ERROR "Configure with the Android NDK toolchain; this target is not a host JNI build.")
endif()

find_package(OpenSSL REQUIRED COMPONENTS Crypto)

add_library(att23_stride_jni SHARED
  native_stride_jni.c
  ../src/stride_batch.c)
target_include_directories(att23_stride_jni PRIVATE ../src)
target_compile_features(att23_stride_jni PRIVATE c_std_11)
target_compile_options(att23_stride_jni PRIVATE -O3 -Wall -Wextra -Werror)
target_link_libraries(att23_stride_jni PRIVATE OpenSSL::Crypto)
