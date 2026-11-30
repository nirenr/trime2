#!/usr/bin/env bash
set -euo pipefail
repo=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
classes=$(mktemp -d /tmp/trime2-dispatcher-tests.XXXXXX)
cleanup() {
    local resolved
    resolved=$(realpath -- "${classes:?}")
    if [[ "$resolved" == "$classes" && "$resolved" == /tmp/trime2-dispatcher-tests.* ]]; then
        rm -rf -- "$resolved"
    fi
}
trap cleanup EXIT
javac --release 11 -Xlint:all -d "$classes" \
    "$repo/app/src/main/java/com/osfans/trime/core/RimeDispatcher.java" \
    "$repo/tests/dispatcher/DispatcherLifecycleTest.java"
java -ea -cp "$classes" DispatcherLifecycleTest
