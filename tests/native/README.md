# Native engine boundary regression tests

Run from the repository root:

```sh
bash tests/native/run.sh
SANITIZE=undefined bash tests/native/run.sh
```

The script needs `clang++` (or `CXX`), a JDK (`javac` or `JAVA_HOME`), and
`timeout`. It builds only in a temporary directory and leaves no build artifacts
in the checkout. It does not download dependencies, use an Android device, or
modify user dictionaries.
The librime source submodule must already be initialized: the production JNI
sources include its public headers. For a fresh checkout, initialize the repository's
submodules before running this test (the test script does not download them).

## What is exercised

- Syntax-checks the production Rime/config/levers JNI translation units.
- Compiles the **actual production boundary sources** into a native executable
  with fake `RimeApi`, proto and Java VM services; the guard/session/lifecycle
  implementation is not copied into the test.
- Verifies one shared guard across translation units, simultaneous first getters
  creating only one session, and same-thread constructor reentry returning an
  unavailable result instead of constructing a second/half-initialized session.
- Uses latches and bounded future waits to check whole-operation serialization
  and shutdown waiting for the complete active operation, not just its creation.
- Blocks maintenance joins during STARTING/SYNCING/CLOSING, verifies UI queries
  return unavailable without waiting for the join, and rejects lifecycle reentry.
- Models a maintenance notification holding the librime notification mutex while
  Java only enqueues; verifies callback completion and shutdown join do not wait
  for the queued handler, and a delayed post-close query cannot recreate session.
- Checks config close defers its possible auto-save while maintenance runs,
  duplicate **pending** closes are released once, shutdown failure still releases
  pending configs, and no pending cleanup remains for the next startup.
- Injects setup, session-construction, maintenance-join and finalize failures;
  checks the gate fails closed, a constructor failure clears the creating flag,
  and only explicit startup can make the engine usable again.

## Boundaries

This host-only test does not require or invoke an Android NDK. `host-jni/jni.h` uses real
OpenJDK JNI definitions and adapts only the existing Android/OpenJDK
`AttachCurrentThread` overload difference. This is **not** an Android ABI, NDK
link, APK build, real librime/Lua/LevelDB, or device stress test. The notification
test models the enqueue-only Java protocol; it does not execute the Java queue.
A later complete arm64 Release build is documented separately in the lifecycle
fix notes; that build does not turn this host test into a device/runtime test.

Normal and UndefinedBehaviorSanitizer runs passed on 2026-11-30 with Debian
clang 19.1.7, aarch64 Linux and OpenJDK 21.0.13.1. AddressSanitizer was attempted
with `SANITIZE=1 bash tests/native/run.sh`, but its runtime failed **before main**
while reserving address space in this environment:

```text
AddressSanitizer: CHECK failed: sanitizer_allocator_primary64.h:133 "((kSpaceBeg)) == ((address_range.Init(TotalSpaceSize, PrimaryAllocatorName, kSpaceBeg)))" (0x500000000000, 0xfffffffffffffff4)
    <empty stack>
```

This is recorded as an unavailable ASan run, not a passing test.

JNI signatures and Lua/UI entry points are retained. During a maintenance
transition the unavailable values are false/zero/empty (or default proto
objects); a getter never starts/restarts a stopped engine. An already-running
non-maintenance Lua operation still holds the guard for consistency, so a direct
UI native call can wait for that operation. Java lifecycle/owner checks remain
responsible for rejecting stale callers after a later engine startup.

The original config ownership contract remains: callers must close an owned
peer once and must not use it after close. Duplicate pending release registration
is deduplicated only to avoid double release during a maintenance transition;
this patch does not replace config peers with a new resource/handle registry.
