// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

#include <rime_api.h>
#include <glog/logging.h>
#include <lua.h>

#include <atomic>
#include <mutex>
#include <string>
#include <string_view>
#include <vector>

#include "jni-utils.h"
#include "objconv.h"
#include "proto.h"
#include "session.h"

#define MAX_BUFFER_LENGTH 2048

namespace {
// Accessed by native worker callbacks and queried only from the Java engine queue.
enum OperationResult {
  Preparing = 0, Running = 1, Success = 2, Failure = 3,
  NotStarted = 4, Stopped = 5, MissingResult = 6,
};
std::atomic<jlong> operationId{0};
std::atomic<int> operationResult{Preparing};

bool isEngineProgressLog(const char *message, size_t length) {
  const std::string_view text(message, length);
  constexpr std::string_view markers[] = {
      "updating rime installation info", "creating installation info",
      "changes detected; starting maintenance", "running deployment tasks",
      "starting work thread for ", "updating workspace.", "updating schemas.",
      "schema: ", "preparing dictionary '", " is ready.",
      "compiling dictionary for ", "building table: ", "building prism",
      "collecting entries from ", "loading preset vocabulary: ",
      "Pass 1: total ", "Pass 2: total ", "Pass 3: total ",
      "num of entries to encode: ", "rebuilding pack '",
      "finished updating schemas:", "upgrading user dict '",
      "backing up config files.", "backed up ", "synchronizing ",
      "skip backing up config files because it's disabled.",
      "backing up userdb '", "backing up db '", "restoring userdb '",
      "synchronize user dict '", "merging snapshot file:", "merging '",
      "failed synchronizing ", "clean up trash.", "moved ", "tasks ran:",
      "Error deploying:", "error backing up user dict",
  };
  for (const auto marker : markers) {
    if (text.find(marker) != std::string_view::npos) return true;
  }
  return false;
}

class RimeProgressLogSink final : public google::LogSink {
 public:
  void send(google::LogSeverity severity, const char * /* full_filename */,
            const char *base_filename, int line,
            const google::LogMessageTime & /* time */, const char *message,
            size_t message_len) override {
    if (severity < google::GLOG_INFO || message == nullptr) return;
    const bool progress = severity >= google::GLOG_ERROR || isEngineProgressLog(message, message_len);
    const auto state = operationResult.load();
    const bool capture = operationId.load() > 0 && (state == Preparing || state == Running);
    if (!progress && !capture) {
      return;
    }
    // glog holds its internal lock here: the Java receiver only queues UI work,
    // and must not query the engine or log through glog in this callback.
    auto env = GlobalRef->AttachEnv();
    if (env->ExceptionCheck()) return;
    try {
      JRef<jobjectArray> args(
          env, env->NewObjectArray(5, GlobalRef->Object, nullptr));
      JString text(env, std::string(message, message_len));
      JString error(env, severity >= google::GLOG_ERROR ? "error" : "stage");
      const char level = severity >= google::GLOG_FATAL ? 'F' : severity >= google::GLOG_ERROR ? 'E'
                         : severity >= google::GLOG_WARNING ? 'W' : 'I';
      const std::string source = std::string(1, level) + " " + (base_filename ? base_filename : "native")
                                 + ":" + std::to_string(line);
      if (*args && *text && *error) {
        env->SetObjectArrayElement(*args, 0, *text);
        env->SetObjectArrayElement(*args, 1, *error);
        env->SetObjectArrayElement(*args, 2,
                                  JString(env, std::to_string(operationId.load())));
        env->SetObjectArrayElement(*args, 3, JString(env, source));
        env->SetObjectArrayElement(*args, 4, JString(env, progress ? "stage" : "raw"));
        env->CallStaticVoidMethod(GlobalRef->Rime, GlobalRef->HandleRimeMessage,
                                  10, *args);
      }
    } catch (const std::exception &) {
      // A malformed diagnostic must not interrupt deployment or synchronization.
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
  }
};

void installRimeProgressLogSink() {
  static RimeProgressLogSink sink;
  static std::once_flag installed;
  std::call_once(installed, [] { google::AddLogSink(&sink); });
}
}  // namespace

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
 public:
  Rime() : rime(rime_get_api()) {}
  Rime(Rime const &) = delete;
  void operator=(Rime const &) = delete;

  static Rime &Instance() {
    static Rime instance;
    return instance;
  }

  bool startup(bool fullCheck, jlong id,
               const RimeNotificationHandler &notificationHandler) {
    if (!rime) return false;
    // Direct Java/Lua callers must not reassign callbacks while old work is running.
    rime->join_maintenance_thread();
    operationId = id;
    operationResult = Preparing;
    const char *userDir = getenv("RIME_USER_DATA_DIR");
    const char *sharedDir = getenv("RIME_SHARED_DATA_DIR");
    const char *versionName = getenv("RIME_DISTRIBUTION_VERSION");

    RIME_STRUCT(RimeTraits, trime_traits)
    trime_traits.shared_data_dir = sharedDir;
    trime_traits.user_data_dir = userDir;
    trime_traits.log_dir = "";  // set empty log_dir to log to logcat only
    trime_traits.app_name = "rime.trime";
    trime_traits.distribution_name = "Trime";
    trime_traits.distribution_code_name = "trime";
    trime_traits.distribution_version = versionName;

    rime->setup(&trime_traits);
    installRimeProgressLogSink();
    rime->initialize(&trime_traits);
    rime->set_notification_handler(notificationHandler, GlobalRef->jvm);
    bool started = rime->start_maintenance(fullCheck);
    int preparing = Preparing;
    operationResult.compare_exchange_strong(preparing, started ? Running : NotStarted);
    return started;
  }

  bool deploySchema(std::string_view schemaFile) {
    return rime->deploy_schema(schemaFile.data());
  }

  bool deployConfigFile(std::string_view configFile,
                        std::string_view versionKey) {
    return rime->deploy_config_file(configFile.data(), versionKey.data());
  }

  bool processKey(int keycode, int mask) {
    return rime->process_key(session(), keycode, mask);
  }

  bool simulateKeySequence(const std::string &sequence) {
    return rime->simulate_key_sequence(session(), sequence.data());
  }

  bool commitComposition() { return rime->commit_composition(session()); }

  void clearComposition() { rime->clear_composition(session()); }

  void commitProto(uintptr_t builder) { rime_commit_proto(session(), builder); }

  void contextProto(uintptr_t builder) {
    rime_context_proto(session(), builder);
  }

  void statusProto(uintptr_t builder) { rime_status_proto(session(), builder); }

  void setOption(std::string_view key, bool value) {
    rime->set_option(session(), key.data(), value);
  }

  bool getOption(std::string_view key) {
    return rime->get_option(session(), key.data());
  }

  std::string currentSchemaId() {
    char result[MAX_BUFFER_LENGTH];
    return rime->get_current_schema(session(), result, MAX_BUFFER_LENGTH)
               ? result
               : "";
  }

  std::vector<SchemaItem> schemaList() {
    std::vector<SchemaItem> result;
    RimeSchemaList list{};
    if (rime->get_schema_list(&list)) {
      result = SchemaItem::fromCList(list);
      rime->free_schema_list(&list);
    }
    return std::move(result);
  }

  bool selectSchema(std::string_view schemaId) {
    return rime->select_schema(session(), schemaId.data());
  }

  std::string rawInput() {
    auto cStr = rime->get_input(session());
    return cStr ? cStr : "";
  }

  size_t caretPosition() { return rime->get_caret_pos(session()); }

  void setCaretPosition(size_t caretPos) {
    rime->set_caret_pos(session(), caretPos);
  }

  bool selectCandidateOnCurrentPage(size_t index) {
    return rime->select_candidate_on_current_page(session(), index);
  }

  bool deleteCandidateOnCurrentPage(size_t index) {
    return rime->delete_candidate_on_current_page(session(), index);
  }

  bool selectCandidate(size_t index) {
    return rime->select_candidate(session(), index);
  }

  bool forgetCandidate(size_t index) {
    return rime->delete_candidate(session(), index);
  }

  bool changePage(bool backward) {
    return rime->change_page(session(), backward);
  }

  bool highlightCandidate(size_t index) {
    return rime->highlight_candidate(session(), index);
  }

  size_t getHighlightCandidate() {
    return rime_get_highlighted_candidate_index(session());
  }

  std::vector<CandidateItem> getCandidates(int startIndex, int limit) {
    std::vector<CandidateItem> result;
    result.reserve(limit);
    RimeCandidateListIterator iter{};
    if (rime->candidate_list_from_index(session(), &iter, startIndex)) {
      int count = 0;
      while (rime->candidate_list_next(&iter)) {
        if (count >= limit) break;
        const CandidateItem item(iter.candidate);
        result.emplace_back(item);
        ++count;
      }
      rime->candidate_list_end(&iter);
    }
    return std::move(result);
  }

  void exit() {
    session_.reset();
    rime->finalize();
    operationResult = Stopped;
  }

  bool sync(jlong id) {
    if (rime->is_maintenance_mode() || synchronizing_.exchange(true)) return false;
    operationId = id;
    operationResult = Preparing;
    session_.reset();
    bool started = rime->sync_user_data();
    if (!started) synchronizing_ = false;
    int preparing = Preparing;
    operationResult.compare_exchange_strong(preparing, started ? Running : NotStarted);
    return started;
  }

  int maintenanceState(jlong id) {
    if (operationId != id) return -1;
    int result = operationResult.load();
    if (result == Preparing || result == Running) {
      if (!rime->is_maintenance_mode()) {
        // Check once more: the terminal callback can arrive during the native query.
        result = operationResult.load();
        return result == Preparing || result == Running ? MissingResult : result;
      }
    }
    return result;
  }

  void joinMaintenance() {
    rime->join_maintenance_thread();
    synchronizing_ = false;
  }

 private:
  RimeApi *rime;
  std::shared_ptr<SessionHolder> session_;
  std::atomic<bool> synchronizing_{false};

  RimeSessionId session(bool requestNewSession = true) {
    // Window focus callbacks can query JNI directly while sync owns the user databases.
    // Keep sessions closed until the worker has joined, then let Java restore the session.
    if (synchronizing_) return 0;
    if (!session_ && requestNewSession) {
      try {
        auto newSession = std::make_shared<SessionHolder>();
        session_ = newSession;
      } catch (...) {
        session_ = nullptr;
      }
    }
    if (!session_) {
      return 0;
    }
    return session_->id();
  }
};

GlobalRefSingleton *GlobalRef;

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *jvm, void *reserved) {
  GlobalRef = new GlobalRefSingleton(jvm);
  declare_librime_module_dependencies();
  return JNI_VERSION_1_6;
}

// Version queries do not start the engine or create a session.
extern "C" JNIEXPORT jstring JNICALL
Java_com_osfans_trime_core_Rime_getLibrimeVersion(JNIEnv *env, jclass) {
  return env->NewStringUTF(rime_get_api()->get_version());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_osfans_trime_core_Rime_getLuaVersion(JNIEnv *env, jclass) {
  return env->NewStringUTF(LUA_VERSION_MAJOR "." LUA_VERSION_MINOR "." LUA_VERSION_RELEASE);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_osfans_trime_core_Rime_getOpenCCVersion(JNIEnv *env, jclass) {
  return env->NewStringUTF(TRIME_OPENCC_VERSION);
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_osfans_trime_core_Rime_startupRimeForOperation(
    JNIEnv *env, jclass clazz, jstring shared_dir, jstring user_dir,
    jstring version_name, jboolean full_check, jlong id) {
  // for rime shared data dir
  setenv("RIME_SHARED_DATA_DIR", CString(env, shared_dir), 1);
  // for rime user data dir
  setenv("RIME_USER_DATA_DIR", CString(env, user_dir), 1);
  setenv("RIME_DISTRIBUTION_VERSION", CString(env, version_name), 1);

  auto notificationHandler = [](void *context_object, RimeSessionId session_id,
                                const char *message_type,
                                const char *message_value) {
    auto env = GlobalRef->AttachEnv();
    int type = 0;  // unknown
    if (strcmp(message_type, "schema") == 0) {
      type = 1;
    } else if (strcmp(message_type, "option") == 0) {
      type = 2;
    } else if (strcmp(message_type, "deploy") == 0) {
      type = 3;
      if (strcmp(message_value, "start") == 0) operationResult = Running;
      else if (strcmp(message_value, "success") == 0) operationResult = Success;
      else if (strcmp(message_value, "failure") == 0) operationResult = Failure;
    }
    auto vararg = JRef<jobjectArray>(
        env, env->NewObjectArray(type == 3 ? 2 : 1, GlobalRef->Object, nullptr));
    env->SetObjectArrayElement(vararg, 0, JString(env, message_value));
    if (type == 3) {
      env->SetObjectArrayElement(vararg, 1,
                                JString(env, std::to_string(operationId.load())));
    }
    env->CallStaticVoidMethod(GlobalRef->Rime, GlobalRef->HandleRimeMessage,
                              type, *vararg);
  };

  return Rime::Instance().startup(full_check, id, notificationHandler);
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_Rime_exitRimeForOperation(JNIEnv *env, jclass /* thiz */) {
  Rime::Instance().exit();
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
Java_com_osfans_trime_core_Rime_syncRimeUserDataForOperation(JNIEnv *env,
                                                 jclass /* thiz */, jlong id) {
  return Rime::Instance().sync(id);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_osfans_trime_core_Rime_getRimeMaintenanceState(JNIEnv *, jclass, jlong id) {
  return Rime::Instance().maintenanceState(id);
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_Rime_joinRimeMaintenance(JNIEnv *, jclass) {
  Rime::Instance().joinMaintenance();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_osfans_trime_core_Rime_getRimeSyncDirectory(JNIEnv *env, jclass) {
  char directory[4096] = {};
  rime_get_api()->get_user_data_sync_dir(directory, sizeof(directory));
  auto utf16 = utf8::utf8to16(directory);
  return env->NewString(reinterpret_cast<const jchar *>(utf16.data()), utf16.size());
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
