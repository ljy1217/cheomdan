cmake_minimum_required(VERSION 3.22)
project(att2_batch_jni C)

if(NOT ANDROID)
  message(FATAL_ERROR "Configure with Android NDK CMake toolchain; this scaffold is not a host JNI build.")
endif()

find_package(OpenSSL REQUIRED COMPONENTS Crypto)
add_library(att2_batch_jni SHARED
  native_batch_jni.c
  ../src/batch_core.c)
target_include_directories(att2_batch_jni PRIVATE ../src)
target_compile_options(att2_batch_jni PRIVATE -O3 -Wall -Wextra -Werror)
target_link_libraries(att2_batch_jni PRIVATE OpenSSL::Crypto)
