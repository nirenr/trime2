// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

#include <rime_api.h>

#include <cstdlib>
#include <cstring>
#include <exception>
#include <string>
#include <vector>

#include "engine-guard.h"
#include "jni-utils.h"
#include "objconv.h"
#include "proto.h"
#include "session.h"

#define MAX_BUFFER_LENGTH 2048

extern void rime_require_module_lua();
extern void rime_require_module_octagram();
extern void rime_require_module_predict();
// librime is compiled as a static library, we have to link modules explicitly
static void declare_librime_module_dependencies() {
  rime_require_module_lua();
  rime_require_module_octagram();
  rime_require_module_predict();
}

class Rime {
 private:
  RimeApi *rime;
  GuardedSession<SessionHolder> session_;

  template <typename Operation>
  auto withSession(Operation operation)
      -> decltype(operation(RimeSessionId{})) {
    EngineGuard::Lock lock;
    auto holder = session_.get(lock);
    using Result = decltype(operation(RimeSessionId{}));
    if (!holder) return Result();
    return operation(holder->id());
  }

  void finalize(EngineGuard::Lock &lock) {
    // The caller has already closed the gate, before destroying any Lua state.
    session_.reset(lock);
    std::exception_ptr failure;
    try {
      lock.waitUnlocked([&] { rime->join_maintenance_thread(); });
    } catch (...) {
      failure = std::current_exception();
    }
    try {
      lock.drainDeferred();
      // Its internal join is now drained; registry/module teardown stays locked.
      rime->finalize();
    } catch (...) {
      if (!failure) failure = std::current_exception();
    }
    lock.finishStopped();
    if (failure) std::rethrow_exception(failure);
  }

 public:
  Rime() : rime(rime_get_api()) {}
  Rime(Rime const &) = delete;
  void operator=(Rime const &) = delete;

  static Rime &Instance() {
    static Rime instance;
    return instance;
  }

  void startup(std::string_view sharedDir, std::string_view userDir,
               std::string_view versionName, bool fullCheck,
               const RimeNotificationHandler &notificationHandler) {
    EngineGuard::Lock lock;
    if (!rime || !lock.beginStartup()) return;
    try {
      // Environment and traits change only after winning the startup gate.
      setenv("RIME_SHARED_DATA_DIR", sharedDir.data(), 1);
      setenv("RIME_USER_DATA_DIR", userDir.data(), 1);
      setenv("RIME_DISTRIBUTION_VERSION", versionName.data(), 1);

      RIME_STRUCT(RimeTraits, trime_traits)
      trime_traits.shared_data_dir = sharedDir.data();
      trime_traits.user_data_dir = userDir.data();
      trime_traits.log_dir = "";  // set empty log_dir to log to logcat only
      trime_traits.app_name = "rime.trime";
      trime_traits.distribution_name = "Trime";
      trime_traits.distribution_code_name = "trime";
      trime_traits.distribution_version = versionName.data();

      rime->setup(&trime_traits);
      rime->initialize(&trime_traits);
      rime->set_notification_handler(notificationHandler, GlobalRef->jvm);
      rime->start_maintenance(fullCheck);
      lock.waitUnlocked([&] { rime->join_maintenance_thread(); });
      lock.finishRunning();
    } catch (...) {
      try {
        finalize(lock);
      } catch (...) {
        // Preserve the startup failure, after making all getters fail closed.
      }
      throw;
    }
  }

  bool deploySchema(std::string_view schemaFile) {
    EngineGuard::Lock lock;
    return lock.running() && rime->deploy_schema(schemaFile.data());
  }

  bool deployConfigFile(std::string_view configFile,
                        std::string_view versionKey) {
    EngineGuard::Lock lock;
    return lock.running() &&
           rime->deploy_config_file(configFile.data(), versionKey.data());
  }

  bool processKey(int keycode, int mask) {
    return withSession([&](auto id) { return rime->process_key(id, keycode, mask); });
  }

  bool simulateKeySequence(const std::string &sequence) {
    return withSession([&](auto id) {
      return rime->simulate_key_sequence(id, sequence.data());
    });
  }

  bool commitComposition() {
    return withSession([&](auto id) { return rime->commit_composition(id); });
  }

  void clearComposition() {
    withSession([&](auto id) { rime->clear_composition(id); });
  }

  void commitProto(uintptr_t builder) {
    withSession([&](auto id) { rime_commit_proto(id, builder); });
  }

  void contextProto(uintptr_t builder) {
    withSession([&](auto id) { rime_context_proto(id, builder); });
  }

  void statusProto(uintptr_t builder) {
    withSession([&](auto id) { rime_status_proto(id, builder); });
  }

  void setOption(std::string_view key, bool value) {
    withSession([&](auto id) { rime->set_option(id, key.data(), value); });
  }

  bool getOption(std::string_view key) {
    return withSession([&](auto id) { return rime->get_option(id, key.data()); });
  }

  std::string currentSchemaId() {
    return withSession([&](auto id) {
      char result[MAX_BUFFER_LENGTH];
      return rime->get_current_schema(id, result, MAX_BUFFER_LENGTH)
                 ? std::string(result)
                 : std::string();
    });
  }

  std::vector<SchemaItem> schemaList() {
    EngineGuard::Lock lock;
    std::vector<SchemaItem> result;
    if (!lock.running()) return result;
    RimeSchemaList list{};
    if (rime->get_schema_list(&list)) {
      result = SchemaItem::fromCList(list);
      rime->free_schema_list(&list);
    }
    return std::move(result);
  }

  bool selectSchema(std::string_view schemaId) {
    return withSession([&](auto id) {
      return rime->select_schema(id, schemaId.data());
    });
  }

  std::string rawInput() {
    return withSession([&](auto id) {
      auto cStr = rime->get_input(id);
      return cStr ? std::string(cStr) : std::string();
    });
  }

  size_t caretPosition() {
    return withSession([&](auto id) { return rime->get_caret_pos(id); });
  }

  void setCaretPosition(size_t caretPos) {
    withSession([&](auto id) { rime->set_caret_pos(id, caretPos); });
  }

  bool selectCandidateOnCurrentPage(size_t index) {
    return withSession([&](auto id) {
      return rime->select_candidate_on_current_page(id, index);
    });
  }

  bool deleteCandidateOnCurrentPage(size_t index) {
    return withSession([&](auto id) {
      return rime->delete_candidate_on_current_page(id, index);
    });
  }

  bool selectCandidate(size_t index) {
    return withSession([&](auto id) { return rime->select_candidate(id, index); });
  }

  bool forgetCandidate(size_t index) {
    return withSession([&](auto id) { return rime->delete_candidate(id, index); });
  }

  bool changePage(bool backward) {
    return withSession([&](auto id) { return rime->change_page(id, backward); });
  }

  bool highlightCandidate(size_t index) {
    return withSession([&](auto id) { return rime->highlight_candidate(id, index); });
  }

  size_t getHighlightCandidate() {
    return withSession([&](auto id) {
      return rime_get_highlighted_candidate_index(id);
    });
  }

  std::vector<CandidateItem> getCandidates(int startIndex, int limit) {
    return withSession([&](auto id) {
      std::vector<CandidateItem> result;
      if (startIndex < 0 || limit <= 0) return result;
      result.reserve(limit);
      RimeCandidateListIterator iter{};
      if (rime->candidate_list_from_index(id, &iter, startIndex)) {
        int count = 0;
        while (rime->candidate_list_next(&iter)) {
          if (count >= limit) break;
          const CandidateItem item(iter.candidate);
          result.emplace_back(item);
          ++count;
        }
        rime->candidate_list_end(&iter);
      }
      return result;
    });
  }

  void exit() {
    EngineGuard::Lock lock;
    if (!lock.beginClose()) return;
    finalize(lock);
  }

  bool sync() {
    EngineGuard::Lock lock;
    if (!lock.beginSync()) return false;
    session_.reset(lock);
    try {
      bool result = rime->sync_user_data();
      lock.waitUnlocked([&] { rime->join_maintenance_thread(); });
      lock.finishRunning();
      return result;
    } catch (...) {
      try {
        finalize(lock);
      } catch (...) {
      }
      throw;
    }
  }
};

GlobalRefSingleton *GlobalRef;

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *jvm, void *reserved) {
  GlobalRef = new GlobalRefSingleton(jvm);
  declare_librime_module_dependencies();
  return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT void JNICALL Java_com_osfans_trime_core_Rime_startupRime(
    JNIEnv *env, jclass clazz, jstring shared_dir, jstring user_dir,
    jstring version_name, jboolean full_check) {
  auto notificationHandler = [](void *context_object, RimeSessionId session_id,
                                const char *message_type,
                                const char *message_value) {
    // Service::Notify holds its own mutex. Do not acquire EngineGuard here or
    // run Java handlers inline: maintenance/finalize may be waiting for us.
    // handleRimeNotification only copies/enqueues and returns without waiting.
    auto env = GlobalRef->AttachEnv();
    int type = 0;  // unknown
    if (strcmp(message_type, "schema") == 0) {
      type = 1;
    } else if (strcmp(message_type, "option") == 0) {
      type = 2;
    } else if (strcmp(message_type, "deploy") == 0) {
      type = 3;
    }
    auto vararg = JRef<jobjectArray>(
        env, env->NewObjectArray(1, GlobalRef->Object, nullptr));
    env->SetObjectArrayElement(vararg, 0, JString(env, message_value));
    env->CallStaticVoidMethod(GlobalRef->Rime, GlobalRef->HandleRimeMessage,
                              type, *vararg);
  };

  try {
    Rime::Instance().startup(*CString(env, shared_dir), *CString(env, user_dir),
                             *CString(env, version_name), full_check,
                             notificationHandler);
  } catch (const std::exception &failure) {
    throwJavaException(env, failure.what());
  } catch (...) {
    throwJavaException(env, "Rime startup failed");
  }
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_Rime_exitRime(JNIEnv *env, jclass /* thiz */) {
  try {
    Rime::Instance().exit();
  } catch (const std::exception &failure) {
    throwJavaException(env, failure.what());
  } catch (...) {
    throwJavaException(env, "Rime shutdown failed");
  }
}

// deployment
extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_deployRimeSchemaFile(JNIEnv *env,
                                                     jclass /* thiz */,
                                                     jstring schema_file) {
  return Rime::Instance().deploySchema(*CString(env, schema_file));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_deployRimeConfigFile(JNIEnv *env,
                                                     jclass /* thiz */,
                                                     jstring file_name,
                                                     jstring version_key) {
  return Rime::Instance().deployConfigFile(*CString(env, file_name),
                                           *CString(env, version_key));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_syncRimeUserData(JNIEnv *env,
                                                 jclass /* thiz */) {
  try {
    return Rime::Instance().sync();
  } catch (const std::exception &failure) {
    throwJavaException(env, failure.what());
  } catch (...) {
    throwJavaException(env, "Rime synchronization failed");
  }
  return false;
}

// input
extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_processRimeKey(JNIEnv *env, jclass /* thiz */,
                                               jint keycode, jint mask) {
  return Rime::Instance().processKey(keycode, mask);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_commitRimeComposition(JNIEnv *env,
                                                      jclass /* thiz */) {
  return Rime::Instance().commitComposition();
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_Rime_clearRimeComposition(JNIEnv *env,
                                                     jclass /* thiz */) {
  Rime::Instance().clearComposition();
}

// output
extern "C" JNIEXPORT jobject JNICALL
Java_com_osfans_trime_core_Rime_getRimeCommit(JNIEnv *env, jclass /* thiz */) {
  rime::proto::Commit commit;
  Rime::Instance().commitProto(reinterpret_cast<uintptr_t>(&commit));
  return rimeProtoCommitToJObject(env, commit);
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_osfans_trime_core_Rime_getRimeContext(JNIEnv *env, jclass /* thiz */) {
  rime::proto::Context context;
  Rime::Instance().contextProto(reinterpret_cast<uintptr_t>(&context));
  return rimeProtoContextToJObject(env, context);
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_osfans_trime_core_Rime_getRimeStatus(JNIEnv *env, jclass /* thiz */) {
  rime::proto::Status status;
  Rime::Instance().statusProto(reinterpret_cast<uintptr_t>(&status));
  return rimeProtoStatusToJObject(env, status);
}

// runtime options
extern "C" JNIEXPORT void JNICALL Java_com_osfans_trime_core_Rime_setRimeOption(
    JNIEnv *env, jclass /* thiz */, jstring option, jboolean value) {
  Rime::Instance().setOption(*CString(env, option), value);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_getRimeOption(JNIEnv *env, jclass /* thiz */,
                                              jstring option) {
  return Rime::Instance().getOption(*CString(env, option));
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_Rime_getRimeSchemaList(JNIEnv *env,
                                                  jclass /* thiz */) {
  return rimeSchemaListToJObjectArray(env, Rime::Instance().schemaList());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_osfans_trime_core_Rime_getCurrentRimeSchema(JNIEnv *env,
                                                     jclass /* thiz */) {
  return env->NewStringUTF(Rime::Instance().currentSchemaId().c_str());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_selectRimeSchema(JNIEnv *env, jclass /* thiz */,
                                                 jstring schema_id) {
  return Rime::Instance().selectSchema(*CString(env, schema_id));
}

// testing
extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_simulateRimeKeySequence(JNIEnv *env,
                                                        jclass /* thiz */,
                                                        jstring key_sequence) {
  return Rime::Instance().simulateKeySequence(CString(env, key_sequence));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_osfans_trime_core_Rime_getRimeRawInput(JNIEnv *env,
                                                jclass /* thiz */) {
  return env->NewStringUTF(Rime::Instance().rawInput().data());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_osfans_trime_core_Rime_getRimeCaretPos(JNIEnv *env,
                                                jclass /* thiz */) {
  return static_cast<jint>(Rime::Instance().caretPosition());
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_Rime_setRimeCaretPos(JNIEnv *env, jclass /* thiz */,
                                                jint caret_pos) {
  Rime::Instance().setCaretPosition(caret_pos);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_selectRimeCandidateOnCurrentPage(
    JNIEnv *env, jclass /* thiz */, jint index) {
  return Rime::Instance().selectCandidateOnCurrentPage(index);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_deleteRimeCandidateOnCurrentPage(
    JNIEnv *env, jclass /* thiz */, jint index) {
  return Rime::Instance().deleteCandidateOnCurrentPage(index);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_selectRimeCandidate(JNIEnv *env,
                                                    jclass /* thiz */,
                                                    jint index) {
  return Rime::Instance().selectCandidate(index);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_forgetRimeCandidate(JNIEnv *env,
                                                    jclass /* thiz */,
                                                    jint index) {
  return Rime::Instance().forgetCandidate(index);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_changeRimeCandidatePage(JNIEnv *env,
                                                        jclass clazz,
                                                        jboolean backward) {
  return Rime::Instance().changePage(backward);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_highlightRimeCandidate(JNIEnv *env,
                                                    jclass /* thiz */,
                                                    jint index) {
  return Rime::Instance().highlightCandidate(index);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_osfans_trime_core_Rime_getHighlightRimeCandidate(JNIEnv *env,
                                                       jclass /* thiz */) {
  return Rime::Instance().getHighlightCandidate();;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_Rime_getRimeCandidates(JNIEnv *env, jclass clazz,
                                                  jint start_index,
                                                  jint limit) {
  return rimeCandidateListToJObjectArray(
      env, Rime::Instance().getCandidates(start_index, limit));
}
