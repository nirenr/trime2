#pragma once

// Use the installed JDK JNI types/layout for host tests. Android has the
// AttachCurrentThread(JNIEnv**, ...) convenience overload; OpenJDK uses void**.
// This adapter only bridges that existing platform difference, not librime.
#define AttachCurrentThread AttachCurrentThreadHost
#include_next <jni.h>
#undef AttachCurrentThread
#define AttachCurrentThread(env, args) \
  AttachCurrentThreadHost(reinterpret_cast<void**>(env), args)
