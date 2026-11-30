#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"
ROOT="$(cd -- "${SCRIPT_DIR}/../.." && pwd -P)"
BUILD_DIR="$(mktemp -d /tmp/trime-fatal-tests.XXXXXXXX)"
cleanup() {
    case "$BUILD_DIR" in
        /tmp/trime-fatal-tests.*) rm -rf -- "${BUILD_DIR:?}" ;;
        *) printf "%s" "Refusing to clean unexpected path: $BUILD_DIR" >&2 ;;
    esac
}
trap cleanup EXIT
javac --release 11 -Xlint:all -Werror -d "$BUILD_DIR" "$ROOT/app/src/main/java/com/androlua/FatalExceptionHandler.java" "$SCRIPT_DIR/FatalExceptionHandlerTest.java"
java -cp "$BUILD_DIR" com.androlua.FatalExceptionHandlerTest
