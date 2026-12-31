// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

#include <rime_api.h>
#include <rime/service.h>
#include <rime/logging.h>
#include <rime/context.h>
#include <rime/menu.h>
#include <rime/schema.h>
#include <lua.h>

#include <atomic>
#include <ctime>
#include <mutex>
#include <string>
#include <string_view>
#include <vector>

#include "jni-utils.h"
#include "objconv.h"
#include "proto.h"
#include "session.h"
#include "cloud_history.h"
#include "user_dictionary.h"
#include "schema_codes.h"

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
      "schema: ", "compiling unit '", "preparing dictionary '", " is ready.",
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

void sendRimeProgressLog(rime::LogSeverity severity, const char *source_file,
                         int line, const std::string &message) {
    if (severity < rime::LogSeverity::Info) return;
    const auto *message_data = message.data();
    const auto message_len = message.size();
    const bool progress = severity >= rime::LogSeverity::Warning || isEngineProgressLog(message_data, message_len);
    const auto state = operationResult.load();
    const bool capture = operationId.load() > 0 && (state == Preparing || state == Running);
    if (!progress && !capture) {
      return;
    }
    // The Java receiver only queues UI work and must not re-enter the engine.
    auto env = GlobalRef->AttachEnv();
    if (!env) return;
    if (env->ExceptionCheck()) return;
    try {
      JRef<jobjectArray> args(
          env, env->NewObjectArray(5, GlobalRef->Object, nullptr));
      JString text(env, message);
      JString error(env, severity >= rime::LogSeverity::Error ? "error" : "stage");
      const char level = severity >= rime::LogSeverity::Fatal ? 'F' : severity >= rime::LogSeverity::Error ? 'E'
                         : severity >= rime::LogSeverity::Warning ? 'W' : 'I';
      const std::string source = std::string(1, level) + " " + (source_file ? source_file : "native")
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

void installRimeProgressLogSink() {
  static std::once_flag installed;
  std::call_once(installed, [] {
    rime::AddLogSink(sendRimeProgressLog);
  });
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

  bool startup(bool fullCheck, jlong id, bool compiledOnly,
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
    trime::RegisterCloudHistory();
    trime::RegisterUserDictionarySync();
    rime->set_notification_handler(notificationHandler, GlobalRef->jvm);
    if (compiledOnly) {
      // Keep levers and the real installation/sync identity, but never schedule
      // maintenance against the live build when opening a verified workspace.
      rime->deployer_initialize(&trime_traits);
      bool ready = rime->run_task("installation_update");
      operationResult = ready ? NotStarted : Failure;
      return ready;
    }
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

  void setEditorLearningDisabled(bool disabled) {
    auto current = rime::Service::instance().GetSession(session(false));
    if (current) current->SetLearningDisabled(disabled);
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

  void refreshCloudHistory() {
    if (auto current = rime::Service::instance().GetSession(session(false)))
      current->context()->RefreshNonConfirmedComposition();
  }

  bool isCloudHistoryCandidate(size_t index) {
    auto current = rime::Service::instance().GetSession(session(false));
    if (!current || current->context()->composition().empty()) return false;
    auto menu = current->context()->composition().back().menu;
    if (!menu) return false;
    for (const auto& candidate : rime::Candidate::GetGenuineCandidates(menu->GetCandidateAt(index)))
      if (candidate && candidate->type() == "cloud_history") return true;
    return false;
  }

  std::string candidateInput(size_t index) {
    auto current = rime::Service::instance().GetSession(session(false));
    if (!current || current->context()->composition().empty()) return {};
    auto menu = current->context()->composition().back().menu;
    auto candidate = menu ? menu->GetCandidateAt(index) : nullptr;
    const auto& input = current->context()->input();
    if (!candidate || candidate->start() >= candidate->end() || candidate->end() > input.size()) return {};
    return input.substr(candidate->start(), candidate->end() - candidate->start());
  }

  std::string rawInput() {
    auto cStr = rime->get_input(session());
    return cStr ? cStr : "";
  }

  std::vector<std::string> handwritingCodes(const std::string& schema, const std::vector<std::string>& words) {
    auto current = rime::Service::instance().GetSession(session(false));
    if (!current || !current->schema() || current->schema()->schema_id() != schema) return {};
    return trime::HandwritingCodes(current->schema(), words);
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
    bool started = trime::StartUserDictionarySync();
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
    jstring version_name, jboolean full_check, jlong id, jboolean compiled_only) {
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
    if (!env) return;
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

  return Rime::Instance().startup(full_check, id, compiled_only, notificationHandler);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_workspaceNeedsUpdate(JNIEnv *, jclass) {
  auto &deployer = rime::Service::instance().deployer();
  return deployer.RunTask("detect_modifications", std::vector<rime::path>{
      deployer.user_data_dir, deployer.shared_data_dir});
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_Rime_recordWorkspaceUpdate(JNIEnv *, jclass) {
  // Mirror WorkspaceUpdate on the live user config without replacing user.yaml
  // with the deployment process's private copy.
  auto *api = rime_get_api();
  RimeConfig config{};
  if (api->user_config_open("user", &config)) {
    api->config_set_int(&config, "var/last_build_time", static_cast<int>(std::time(nullptr)));
    api->config_close(&config);
  }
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
extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_Rime_setEditorLearningDisabledOption(
    JNIEnv*, jclass, jboolean disabled) {
  Rime::Instance().setEditorLearningDisabled(disabled);
}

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

namespace {
// JNI's modified UTF-8 encodes emoji differently; cloud words use standard UTF-8.
std::string cloudString(JNIEnv* env, jstring value) {
  if (!value) return {};
  const jchar* chars = env->GetStringChars(value, nullptr);
  if (!chars) throw std::runtime_error("Cannot read cloud dictionary entry");
  std::u16string text(reinterpret_cast<const char16_t*>(chars), env->GetStringLength(value));
  env->ReleaseStringChars(value, chars);
  return utf8::utf16to8(text);
}
jobjectArray cloudStrings(JNIEnv* env, const std::vector<std::string>& values) {
  JRef<jclass> cls(env, env->FindClass("java/lang/String"));
  auto array = env->NewObjectArray(values.size(), *cls, nullptr);
  for (size_t i = 0; i < values.size(); ++i)
    env->SetObjectArrayElement(array, i, JString(env, values[i]));
  return array;
}
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_Rime_getCloudHistorySchemas(JNIEnv* env, jclass) {
  try { return cloudStrings(env, trime::CloudHistorySchemas()); }
  catch (const std::exception& e) { throwJavaException(env, e.what()); return nullptr; }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_Rime_getHandwritingCodes(JNIEnv* env, jclass, jstring schema, jobjectArray words) {
  try {
    if (!words || env->GetArrayLength(words) > 5) return cloudStrings(env, {});
    std::vector<std::string> text;
    for (jsize i = 0; i < env->GetArrayLength(words); ++i) {
      JRef<jstring> word(env, static_cast<jstring>(env->GetObjectArrayElement(words, i)));
      text.push_back(cloudString(env, *word));
    }
    return cloudStrings(env, Rime::Instance().handwritingCodes(cloudString(env, schema), text));
  } catch (const std::exception& e) { throwJavaException(env, e.what()); return nullptr; }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_isCloudHistoryCandidate(JNIEnv* env, jclass, jint index) {
  return index >= 0 && Rime::Instance().isCloudHistoryCandidate(index);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_osfans_trime_core_Rime_getCloudHistoryCandidateInput(JNIEnv* env, jclass, jint index) {
  auto input = index >= 0 ? Rime::Instance().candidateInput(index) : std::string();
  auto utf16 = utf8::utf8to16(input);
  return env->NewString(reinterpret_cast<const jchar*>(utf16.data()), utf16.size());
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_Rime_getCloudHistoryEntries(JNIEnv* env, jclass, jstring schema) {
  try {
    auto dict = trime::OpenCloudHistory(cloudString(env, schema));
    if (!dict) throw std::runtime_error("无法打开云词库");
    rime::UserDictEntryIterator entries;
    dict->LookupWords(&entries, "", true);
    std::vector<std::string> values;
    for (; !entries.exhausted(); entries.Next()) {
      auto entry = entries.Peek();
      if (!entry) continue;
      auto code = entry->custom_code;
      if (!code.empty() && code.back() == ' ') code.pop_back();
      if (!trime::ValidCloudEntry(code, entry->text)) continue;
      values.insert(values.end(), {code, entry->text, std::to_string(entry->commit_count)});
    }
    return cloudStrings(env, values);
  } catch (const std::exception& e) { throwJavaException(env, e.what()); return nullptr; }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_updateCloudHistoryEntries(JNIEnv* env, jclass,
                                                         jstring schema, jobjectArray rows) {
  try {
    if (!rows) return false;
    const auto size = env->GetArrayLength(rows);
    if (size % 3 || size > 30003) return false;
    struct Change { std::string code, text; int count; };
    std::vector<Change> changes;
    for (int i = 0; i < size; i += 3) {
      JRef<jstring> code(env, env->GetObjectArrayElement(rows, i));
      JRef<jstring> text(env, env->GetObjectArrayElement(rows, i + 1));
      JRef<jstring> count(env, env->GetObjectArrayElement(rows, i + 2));
      Change change{cloudString(env, *code), cloudString(env, *text), std::stoi(cloudString(env, *count))};
      if (!trime::ValidCloudEntry(change.code, change.text) || change.count < -1 || change.count > 1000000)
        return false;
      changes.push_back(std::move(change));
    }
    auto dict = trime::OpenCloudHistory(cloudString(env, schema));
    if (!dict || !dict->NewTransaction()) return false;
    struct Rollback {
      rime::UserDictionary* dict;
      ~Rollback() { if (dict) dict->AbortPendingTransaction(); }
    } rollback{dict.get()};
    for (const auto& change : changes) {
      rime::DictEntry entry;
      entry.custom_code = change.code; entry.text = change.text;
      int count = change.count;
      // Imports merge by maximum frequency, so importing the same file twice
      // never duplicates entries or doubles their learning weight.
      if (count > 0) {
        rime::UserDictEntryIterator existing;
        dict->LookupWords(&existing, change.code, false);
        for (; !existing.exhausted(); existing.Next()) {
          auto old = existing.Peek();
          if (old && old->custom_code == change.code + " " && old->text == change.text) {
            count = std::max(0, count - old->commit_count); break;
          }
        }
        if (!count) continue;
      } else if (!count) count = 1;  // Selecting a cloud result learns once.
      if (!dict->UpdateEntry(entry, count)) {
        return false;
      }
    }
    bool ok = dict->CommitPendingTransaction();
    if (ok) rollback.dict = nullptr;
    if (ok) {
      Rime::Instance().refreshCloudHistory();
    }
    return ok;
  } catch (const std::exception& e) { throwJavaException(env, e.what()); return false; }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_Rime_getUserDictionaryOptions(JNIEnv* env, jclass) {
  try {
    std::vector<std::string> rows;
    for (const auto& [name, label] : trime::UserDictionaryOptions())
      rows.insert(rows.end(), {name, label});
    return cloudStrings(env, rows);
  } catch (const std::exception& e) { throwJavaException(env, e.what()); return nullptr; }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_Rime_getUserDictionaryEntries(JNIEnv* env, jclass, jstring name) {
  try {
    auto dict = trime::OpenManagedUserDictionary(cloudString(env, name));
    if (!dict) throw std::runtime_error("无法打开用户词库，请刷新词库列表");
    rime::UserDictEntryIterator entries;
    dict->LookupWords(&entries, "", true);
    std::vector<std::string> rows;
    for (; !entries.exhausted(); entries.Next()) {
      auto entry = entries.Peek();
      if (!entry) continue;
      auto code = entry->custom_code;
      if (!code.empty() && code.back() == ' ') code.pop_back();
      if (trime::ValidManagedUserEntry(code, entry->text))
        rows.insert(rows.end(), {code, entry->text, std::to_string(entry->commit_count)});
    }
    return cloudStrings(env, rows);
  } catch (const std::exception& e) { throwJavaException(env, e.what()); return nullptr; }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_updateUserDictionaryEntries(JNIEnv* env, jclass,
                                                           jstring name, jobjectArray rows) {
  try {
    if (!rows) return false;
    const int size = env->GetArrayLength(rows);
    if (size % 3 || size > 300003) return false;
    struct Change { std::string code, text; int count; };
    std::vector<Change> changes;
    for (int i = 0; i < size; i += 3) {
      JRef<jstring> code(env, env->GetObjectArrayElement(rows, i));
      JRef<jstring> text(env, env->GetObjectArrayElement(rows, i + 1));
      JRef<jstring> count(env, env->GetObjectArrayElement(rows, i + 2));
      Change change{cloudString(env, *code), cloudString(env, *text), std::stoi(cloudString(env, *count))};
      if (!trime::ValidManagedUserEntry(change.code, change.text) || change.count < -1) return false;
      changes.push_back(std::move(change));
    }
    auto dict = trime::OpenManagedUserDictionary(cloudString(env, name));
    if (!dict || !dict->NewTransaction()) return false;
    struct Rollback {
      rime::UserDictionary* dict;
      ~Rollback() { if (dict) dict->AbortPendingTransaction(); }
    } rollback{dict.get()};
    for (const auto& change : changes) {
      int count = change.count;
      if (count >= 0) {
        rime::UserDictEntryIterator existing;
        dict->LookupWords(&existing, change.code, false);
        bool found = false;
        for (; !existing.exhausted(); existing.Next()) {
          const auto old = existing.Peek();
          if (old && old->custom_code == change.code + " " && old->text == change.text) {
            count = std::max(0, count - old->commit_count); found = true; break;
          }
        }
        if (found && count == 0) continue;
      }
      rime::DictEntry entry;
      entry.custom_code = change.code; entry.text = change.text;
      if (!dict->UpdateEntry(entry, count)) return false;
    }
    const bool ok = dict->CommitPendingTransaction();
    if (ok) { rollback.dict = nullptr; Rime::Instance().refreshCloudHistory(); }
    return ok;
  } catch (const std::exception& e) { throwJavaException(env, e.what()); return false; }
}
