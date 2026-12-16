# SPDX-FileCopyrightText: 2015 - 2024 Rime community
#
# SPDX-License-Identifier: GPL-3.0-or-later

# if you want to add some new plugins, add them to librime_jni/rime_jni.cc too
set(RIME_PLUGINS librime-lua librime-octagram librime-predict)

function(link_rime_directory source destination)
  if(EXISTS "${destination}")
    return()
  endif()

  if(CMAKE_HOST_WIN32)
    # Directory junctions also work without permission to create symlinks.
    get_filename_component(parent "${destination}" DIRECTORY)
    get_filename_component(name "${destination}" NAME)
    file(RELATIVE_PATH relative_source "${parent}" "${source}")
    file(TO_NATIVE_PATH "${relative_source}" native_source)
    execute_process(COMMAND cmd /d /c mklink /J "${name}" "${native_source}"
                    WORKING_DIRECTORY "${parent}" OUTPUT_QUIET RESULT_VARIABLE result)
  else()
    file(CREATE_LINK "${source}" "${destination}" SYMBOLIC RESULT result)
  endif()
  if(NOT IS_DIRECTORY "${destination}")
    message(FATAL_ERROR "Cannot link ${destination} to ${source}: ${result}")
  endif()
endfunction()

link_rime_directory("${CMAKE_SOURCE_DIR}/librime-lua-deps"
                    "${CMAKE_SOURCE_DIR}/librime-lua/thirdparty")
foreach(plugin ${RIME_PLUGINS})
  link_rime_directory("${CMAKE_SOURCE_DIR}/${plugin}"
                      "${CMAKE_SOURCE_DIR}/librime/plugins/${plugin}")
endforeach()

find_package(Git REQUIRED)
if(NOT Git_FOUND)
    message(FATAL_ERROR "Git not found!")
endif()

set(PATCH_FILE "${CMAKE_SOURCE_DIR}/patches/lua.patch")
set(PATCH_STAMP "${CMAKE_CURRENT_BINARY_DIR}/.git_patch_applied")

add_custom_command(
  OUTPUT ${PATCH_STAMP}
  #COMMAND ${GIT_EXECUTABLE} apply ${PATCH_FILE} || true
  COMMAND ${CMAKE_COMMAND} -E touch ${PATCH_STAMP}
  COMMAND_EXPAND_LISTS
  WORKING_DIRECTORY "${CMAKE_SOURCE_DIR}/librime/plugins/librime-lua/thirdparty"
  DEPENDS ${PATCH_FILE}
  VERBATIM
)

add_custom_target(apply_git_patch ALL
  DEPENDS ${PATCH_STAMP}
)

option(BUILD_TEST "" OFF)
option(BUILD_STATIC "" ON)
add_subdirectory(librime)
add_dependencies(rime-static apply_git_patch)
target_compile_options(
  rime-static PRIVATE "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=." "-Wno-error=deprecated-declarations")

target_compile_options(
  rime-lua-objs PRIVATE "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.")

# Extend the bundled Lua 5.4 module at its normal luaL_openlibs entry point.
set_property(SOURCE "${CMAKE_SOURCE_DIR}/librime/plugins/librime-lua/thirdparty/lua5.4/lutf8lib.c"
             TARGET_DIRECTORY rime-lua-objs APPEND PROPERTY COMPILE_DEFINITIONS
             luaopen_utf8=trime_luaopen_utf8_base)
target_sources(rime-lua-objs PRIVATE "${CMAKE_SOURCE_DIR}/androlua-utf8/lutf8lib.c")

if(ANDROID)
  # Preserve the Android seek implementation when building the pinned Lua sources.
  set_property(SOURCE "${CMAKE_SOURCE_DIR}/librime/plugins/librime-lua/thirdparty/lua5.4/liolib.c"
               TARGET_DIRECTORY rime-lua-objs APPEND PROPERTY COMPILE_DEFINITIONS
               l_fseek=fseek l_ftell=ftell l_seeknum=off_t)
endif()

target_compile_options(
  rime-octagram-objs PRIVATE "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.")
