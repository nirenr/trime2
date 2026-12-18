# SPDX-FileCopyrightText: 2015 - 2024 Rime community
#
# SPDX-License-Identifier: GPL-3.0-or-later

find_package(Opencc REQUIRED)

file(GLOB RIME_JNI_SOURCES CONFIGURE_DEPENDS "*.cc")
add_library(rime_jni SHARED ${RIME_JNI_SOURCES})
target_link_libraries(rime_jni rime-static ${Opencc_LIBRARY} log)
target_compile_definitions(rime_jni PRIVATE
  TRIME_OPENCC_VERSION="$<TARGET_PROPERTY:${Opencc_LIBRARY},VERSION>"
)
target_include_directories(rime_jni PRIVATE
  "${CMAKE_BINARY_DIR}/librime/src"
  "${CMAKE_SOURCE_DIR}/librime/src"
  "${Opencc_INCLUDE_PATH}"
  "$<TARGET_PROPERTY:rime-lua-objs,INCLUDE_DIRECTORIES>"
)
