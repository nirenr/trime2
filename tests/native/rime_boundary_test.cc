#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstring>
#include <functional>
#include <future>
#include <iostream>
#include <mutex>
#include <stdexcept>
#include <thread>

// Exercise the production boundary, not a copy of its lifecycle/session logic.
// Only the external RimeApi, proto serialization and Java VM are test doubles.
#include "rime_jni.cc"
#include "config.cc"
#include "levers.cc"

using namespace std::chrono_literals;
bool guardRunningFromPeer();

static void check(bool value, const char* reason) {
  if (!value) {
    std::cerr << "FAIL: " << reason << std::endl;
    std::abort();
  }
}

class Latch {
 public:
  void signal() {
    std::lock_guard<std::mutex> lock(mutex_);
    ready_ = true;
    condition_.notify_all();
  }
  void await() {
    std::unique_lock<std::mutex> lock(mutex_);
    check(condition_.wait_for(lock, 2s, [&] { return ready_; }), "latch timed out");
  }
 private:
  std::mutex mutex_;
  std::condition_variable condition_;
  bool ready_ = false;
};

struct FakeEngine {
  RimeApi api{};
  std::thread maintenance;
  std::function<void()> onMaintenance, onCreate, onOption, onDestroy;
  std::atomic<int> creates{0}, destroys{0}, calls{0}, finalizes{0}, configCloses{0};
  std::atomic<int> active{0}, maxActive{0};
  bool failCreate = false, failSetup = false, failJoin = false, failFinalize = false;
  RimeNotificationHandler notification = nullptr;
  void* notificationContext = nullptr;
} fake;

extern "C" RimeApi* rime_get_api() { return &fake.api; }
void rime_require_module_lua() {}
void rime_require_module_octagram() {}
void rime_require_module_predict() {}
void rime_commit_proto(RimeSessionId, uintptr_t) { ++fake.calls; }
void rime_context_proto(RimeSessionId, uintptr_t) { ++fake.calls; }
void rime_status_proto(RimeSessionId, uintptr_t builder) {
  ++fake.calls;
  reinterpret_cast<rime::proto::Status*>(builder)->schemaId = "test";
}
size_t rime_get_highlighted_candidate_index(RimeSessionId) { return 0; }

static void joinMaintenance() {
  if (fake.maintenance.joinable()) fake.maintenance.join();
  if (fake.failJoin) {
    fake.failJoin = false;
    throw std::runtime_error("injected join failure");
  }
}

static Bool startMaintenance(Bool) {
  if (fake.onMaintenance) fake.maintenance = std::thread(fake.onMaintenance);
  return True;
}

static void installApi() {
  fake.api.setup = [](RimeTraits*) {
    if (fake.failSetup) throw std::runtime_error("injected setup failure");
  };
  fake.api.initialize = [](RimeTraits*) {};
  fake.api.set_notification_handler = [](RimeNotificationHandler handler, void* context) {
    fake.notification = handler;
    fake.notificationContext = context;
  };
  fake.api.start_maintenance = startMaintenance;
  fake.api.join_maintenance_thread = joinMaintenance;
  fake.api.finalize = [] {
    joinMaintenance();  // The real finalize also joins internally.
    ++fake.finalizes;
    if (fake.failFinalize) throw std::runtime_error("injected finalize failure");
  };
  fake.api.sync_user_data = [] { return startMaintenance(False); };
  fake.api.create_session = []() -> RimeSessionId {
    ++fake.creates;
    if (fake.onCreate) fake.onCreate();
    return fake.failCreate ? 0 : static_cast<RimeSessionId>(100 + fake.creates.load());
  };
  fake.api.destroy_session = [](RimeSessionId) {
    ++fake.destroys;
    if (fake.onDestroy) fake.onDestroy();
    return True;
  };
  fake.api.get_option = [](RimeSessionId, const char*) {
    ++fake.calls;
    int active = ++fake.active;
    if (active > fake.maxActive) fake.maxActive = active;
    if (fake.onOption) fake.onOption();
    --fake.active;
    return True;
  };
  fake.api.deploy_schema = [](const char*) { ++fake.calls; return True; };
  fake.api.deploy_config_file = [](const char*, const char*) { ++fake.calls; return True; };
  fake.api.config_open = [](const char*, RimeConfig* config) {
    ++fake.calls;
    config->ptr = &fake;
    return True;
  };
  fake.api.config_close = [](RimeConfig* config) {
    ++fake.calls;
    ++fake.configCloses;
    config->ptr = nullptr;
    return True;
  };
}

// Minimal VM services used by GlobalRefSingleton and unavailable-value arrays.
static int token;
static JNINativeInterface_ envFunctions{};
static JNIEnv env{&envFunctions};
static JNIInvokeInterface_ vmFunctions{};
static JavaVM vm{&vmFunctions};
static void installVm() {
  vmFunctions.AttachCurrentThreadHost = [](JavaVM*, void** output, void*) {
    *output = &env;
    return JNI_OK;
  };
  envFunctions.FindClass = [](JNIEnv*, const char*) { return reinterpret_cast<jclass>(&token); };
  envFunctions.NewGlobalRef = [](JNIEnv*, jobject ref) { return ref; };
  envFunctions.GetMethodID = [](JNIEnv*, jclass, const char*, const char*) {
    return reinterpret_cast<jmethodID>(&token);
  };
  envFunctions.GetStaticMethodID = [](JNIEnv*, jclass, const char* name, const char*) {
    check(std::strcmp(name, "handleRimeNotification") == 0, "native callback must use enqueue-only Java method");
    return reinterpret_cast<jmethodID>(&token);
  };
  envFunctions.NewObjectArray = [](JNIEnv*, jsize size, jclass, jobject) {
    check(size == 0, "only empty arrays expected in stopped/gated tests");
    return reinterpret_cast<jobjectArray>(&token);
  };
  envFunctions.GetStringUTFChars = [](JNIEnv*, jstring, jboolean*) { return "test"; };
  envFunctions.ReleaseStringUTFChars = [](JNIEnv*, jstring, const char*) {};
  GlobalRef = new GlobalRefSingleton(&vm);
}

static Rime& engine() { return Rime::Instance(); }
static void quietNotification(void*, RimeSessionId, const char*, const char*) {}
static void startup() { engine().startup("shared", "user", "test", false, quietNotification); }

static void unavailable() {
  int calls = fake.calls, creates = fake.creates;
  check(!engine().getOption("test"), "unavailable getter must be false");
  rime::proto::Status status;
  engine().statusProto(reinterpret_cast<uintptr_t>(&status));
  check(status.schemaId.empty(), "unavailable status must be empty");
  check(!engine().deploySchema("x"), "unavailable deployment rejected");
  check(!engine().sync(), "unavailable sync rejected");
  check(!guardRunningFromPeer(), "non-running gate is shared across TUs");
  check(Java_com_osfans_trime_core_RimeConfig_openRimeConfig(&env, nullptr, nullptr) == 0,
        "unavailable config cannot open");
  check(Java_com_osfans_trime_core_Rime_getAvailableRimeSchemaList(&env, nullptr) != nullptr,
        "unavailable levers returns empty array");
  check(!Java_com_osfans_trime_data_userdict_UserDictManager_backupUserDict(&env, nullptr, nullptr),
        "unavailable userdict operation rejected");
  check(fake.calls == calls && fake.creates == creates, "unavailable calls must not enter librime or create a session");
}

static void testCreationAndFullOperation() {
  startup();
  check(guardRunningFromPeer(), "running guard must be process-wide, not per TU");
  Latch creating, finishCreate, concurrentAttempt;
  fake.onCreate = [&] {
    check(!engine().getOption("recursive"), "recursive initialization must not create/use a half-session");
    check(!engine().sync(), "recursive sync rejected");
    int finalizes = fake.finalizes;
    engine().exit();
    check(fake.finalizes == finalizes, "recursive exit rejected");
    engine().startup("other", "other", "other", false, quietNotification);
    creating.signal();
    finishCreate.await();
  };
  int creates = fake.creates;
  auto initial = std::async(std::launch::async, [] { return engine().getOption("initial"); });
  creating.await();
  auto concurrent = std::async(std::launch::async, [&] {
    concurrentAttempt.signal();
    return engine().getOption("concurrent first getter");
  });
  concurrentAttempt.await();
  check(concurrent.wait_for(50ms) == std::future_status::timeout, "concurrent first getter waits for publication");
  finishCreate.signal();
  check(initial.get() && concurrent.get(), "concurrent first getters obtain one usable session");
  check(fake.creates == creates + 1, "exactly one recursive-safe session construction");
  fake.onCreate = {};
  check(std::string(getenv("RIME_USER_DATA_DIR")) == "user", "reentrant startup cannot change environment");

  Latch entered, release, secondAttempt;
  std::atomic<bool> first{true};
  fake.onOption = [&] { if (first.exchange(false)) { entered.signal(); release.await(); } };
  auto firstCall = std::async(std::launch::async, [] { return engine().getOption("one"); });
  entered.await();
  auto secondCall = std::async(std::launch::async, [&] {
    secondAttempt.signal();
    return engine().getOption("two");
  });
  secondAttempt.await();
  check(secondCall.wait_for(50ms) == std::future_status::timeout, "second complete operation must wait for first");
  release.signal();
  check(firstCall.get() && secondCall.get(), "serialized operations both finish");
  check(fake.maxActive == 1, "maximum simultaneous native operations is one");
  fake.onOption = {};

  Latch activeOperation, finishOperation, exitAttempt;
  fake.onOption = [&] { activeOperation.signal(); finishOperation.await(); };
  auto operation = std::async(std::launch::async, [] { return engine().getOption("before exit"); });
  activeOperation.await();
  auto closing = std::async(std::launch::async, [&] { exitAttempt.signal(); engine().exit(); });
  exitAttempt.await();
  check(closing.wait_for(50ms) == std::future_status::timeout, "exit waits for the complete active operation");
  finishOperation.signal();
  check(operation.get(), "active operation completes before exit");
  closing.get();
  fake.onOption = {};
  unavailable();
  std::cout << "PASS: recursive creation, cross-TU lock, full-operation serialization, stopped getters" << std::endl;
}

static void testMaintenanceGates() {
  // Startup and sync join with their gate closed, but without blocking UI getters.
  for (bool syncing : {false, true}) {
    if (syncing) startup();
    Latch entered, release;
    fake.onMaintenance = [&] { entered.signal(); release.await(); };
    auto lifecycle = std::async(std::launch::async, [=] {
      if (syncing) check(engine().sync(), "sync succeeds after maintenance"); else startup();
    });
    entered.await();
    auto query = std::async(std::launch::async, [] { unavailable(); engine().exit(); startup(); });
    check(query.wait_for(500ms) == std::future_status::ready, "getter/lifecycle probes must not wait across maintenance join");
    query.get();
    release.signal();
    lifecycle.get();
    fake.onMaintenance = {};
    check(engine().getOption("after maintenance"), "gate reopens only after maintenance");
    engine().exit();
  }

  startup();
  check(engine().getOption("before close"), "create session before close");
  Latch atJoin, callbackReturned, release;
  std::mutex callbackMutex;
  std::function<void()> queued;
  // Model Service::Notify holding its mutex while Java copies/enqueues. The
  // handler must not run until the engine owner can process the queued work.
  std::mutex serviceNotificationMutex;
  fake.maintenance = std::thread([&] {
    release.await();
    std::lock_guard<std::mutex> serviceLock(serviceNotificationMutex);
    { std::lock_guard<std::mutex> lock(callbackMutex); queued = [] { unavailable(); }; }
    callbackReturned.signal();
  });
  fake.onDestroy = [&] {
    check(!engine().getOption("destructor callback"), "closing destructor callback cannot recreate session");
    atJoin.signal();
  };
  auto closing = std::async(std::launch::async, [] { engine().exit(); });
  atJoin.await();
  auto query = std::async(std::launch::async, [] { unavailable(); startup(); engine().exit(); });
  check(query.wait_for(500ms) == std::future_status::ready, "closing join cannot block UI getters");
  query.get();
  release.signal();
  callbackReturned.await();
  check(closing.wait_for(500ms) == std::future_status::ready, "maintenance callback and finalize join must not deadlock");
  closing.get();
  fake.onDestroy = {};
  { std::lock_guard<std::mutex> lock(callbackMutex); queued(); }
  unavailable();
  std::cout << "PASS: startup/sync/close join gates, rejected reentry, enqueue-only maintenance callback" << std::endl;
}

static void testDeferredConfigClose() {
  for (bool syncing : {false, true}) {
    startup();
    jlong config = Java_com_osfans_trime_core_RimeConfig_openRimeConfig(&env, nullptr, nullptr);
    if (!syncing) engine().exit(); // Keep an owned config across the old generation.
    Latch entered, release;
    fake.onMaintenance = [&] { entered.signal(); release.await(); };
    int closed = fake.configCloses;
    auto lifecycle = std::async(std::launch::async, [=] {
      if (syncing) engine().sync(); else startup();
    });
    entered.await();
    auto close = std::async(std::launch::async, [=] {
      Java_com_osfans_trime_core_RimeConfig_closeRimeConfig(&env, nullptr, config);
      Java_com_osfans_trime_core_RimeConfig_closeRimeConfig(&env, nullptr, config);
    });
    check(close.wait_for(500ms) == std::future_status::ready, "maintenance config close must enqueue without waiting");
    close.get();
    check(fake.configCloses == closed, "config auto-save must not race maintenance");
    release.signal();
    lifecycle.get();
    fake.onMaintenance = {};
    check(fake.configCloses == closed + 1, "duplicate pending config close is released once");
    engine().exit();
  }

  startup();
  check(engine().getOption("config close failure path"), "create session for shutdown latch");
  jlong config = Java_com_osfans_trime_core_RimeConfig_openRimeConfig(&env, nullptr, nullptr);
  Latch closingGate, release;
  fake.onDestroy = [&] { closingGate.signal(); };
  fake.maintenance = std::thread([&] { release.await(); });
  fake.failFinalize = true;
  int closed = fake.configCloses;
  auto closing = std::async(std::launch::async, [] {
    try { engine().exit(); } catch (const std::runtime_error&) { return true; }
    return false;
  });
  closingGate.await();
  auto close = std::async(std::launch::async, [=] {
    Java_com_osfans_trime_core_RimeConfig_closeRimeConfig(&env, nullptr, config);
  });
  check(close.wait_for(500ms) == std::future_status::ready, "closing config release must not wait for join");
  close.get();
  check(fake.configCloses == closed, "closing config release remains deferred until join");
  release.signal();
  check(closing.get(), "injected finalize failure propagated after cleanup");
  fake.failFinalize = false;
  fake.onDestroy = {};
  check(fake.configCloses == closed + 1, "finalize failure still releases pending config");
  unavailable();
  startup();
  check(fake.configCloses == closed + 1, "no old cleanup crosses into the next generation");
  engine().exit();
  std::cout << "PASS: deferred config auto-save, duplicate pending close, failure cleanup, generation boundary" << std::endl;
}

static void testFailuresAndConfigRelease() {
  startup();
  fake.failCreate = true;
  check(!engine().getOption("failed create"), "failed construction returns unavailable");
  fake.failCreate = false;
  check(engine().getOption("retry create"), "failed construction clears recursive-creation flag");
  jlong config = Java_com_osfans_trime_core_RimeConfig_openRimeConfig(&env, nullptr, nullptr);
  check(config != 0, "running config still opens");
  engine().exit();
  Java_com_osfans_trime_core_RimeConfig_closeRimeConfig(&env, nullptr, config);
  unavailable();

  fake.failSetup = true;
  try { startup(); check(false, "injected setup failure must propagate"); } catch (const std::runtime_error&) {}
  fake.failSetup = false;
  unavailable();
  startup();
  fake.failJoin = true;
  try { engine().sync(); check(false, "injected sync join failure must propagate"); } catch (const std::runtime_error&) {}
  unavailable();
  startup();
  fake.failFinalize = true;
  try { engine().exit(); check(false, "injected finalize failure must propagate"); } catch (const std::runtime_error&) {}
  fake.failFinalize = false;
  unavailable();
  startup();
  check(engine().getOption("after failures"), "explicit startup recovers after closed failure gates");
  engine().exit();
  std::cout << "PASS: constructor retry, startup/sync/finalize failure gates, config release after stop" << std::endl;
}

int main() {
  installApi();
  installVm();
  unavailable();
  testCreationAndFullOperation();
  testMaintenanceGates();
  testDeferredConfigClose();
  testFailuresAndConfigRelease();
  delete GlobalRef;
  GlobalRef = nullptr;
  std::cout << "Native boundary tests passed (fake librime/VM, no Android runtime)." << std::endl;
}
