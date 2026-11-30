#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)"
cxx="${CXX:-clang++}"
java_home="${JAVA_HOME:-$(dirname -- "$(dirname -- "$(readlink -f -- "$(command -v javac)")")")}"
build_dir="$(mktemp -d /tmp/trime2-native-guard.XXXXXX)"
cleanup() {
  local resolved
  resolved="$(realpath -- "${build_dir:?}")"
  if [[ "$resolved" == "$build_dir" && "$resolved" == /tmp/trime2-native-guard.* ]]; then
    rm -rf -- "$resolved"
  fi
}
trap cleanup EXIT

jni="$root/app/src/main/jni/librime_jni"
flags=(-std=c++17 -pthread
  -I"$root/tests/native/host-jni" -I"$java_home/include" -I"$java_home/include/linux"
  -I"$root/app/src/main/jni/librime/src" -I"$root/app/src/main/jni/librime/include"
  -I"$jni")

# This host-only test does not invoke an NDK. Use OpenJDK JNI and the narrow
# AttachCurrentThread overload adapter; do not claim Android ABI/link validation.
"$cxx" "${flags[@]}" -fsyntax-only "$jni/rime_jni.cc" "$jni/config.cc" "$jni/levers.cc"
echo "PASS: production Rime/config/levers JNI syntax (host JNI adapter)"

sanitizers="${SANITIZE:-}"
if [[ "$sanitizers" == 1 ]]; then sanitizers=address,undefined; fi
if [[ -n "$sanitizers" && "$sanitizers" != 0 ]]; then
  flags+=(-g -O1 "-fsanitize=$sanitizers" -fno-omit-frame-pointer)
fi
"$cxx" "${flags[@]}" "$root/tests/native/rime_boundary_test.cc" \
  "$root/tests/native/guard-peer.cc" -o "$build_dir/native-test"
timeout 15s "$build_dir/native-test"
