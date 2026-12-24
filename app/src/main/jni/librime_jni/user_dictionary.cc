// SPDX-License-Identifier: GPL-3.0-or-later
#include "user_dictionary.h"

#include <filesystem>
#include <set>
#include <rime/config.h>
#include <rime/config/plugins.h>
#include <rime/deployer.h>
#include <rime/language.h>
#include <rime/lever/user_dict_manager.h>
#include <rime/registry.h>
#include <rime/service.h>
#include <rime_api.h>
#include "cloud_history.h"

namespace trime {
using namespace rime;
namespace {
bool SafeName(const string& name) {
  return !name.empty() && name != "." && name != ".." &&
      name.find_first_of("/\\\t\r\n") == string::npos && name.find('\0') == string::npos;
}

// Compiled schemas contain resolved includes and patches. Source schemas are
// also considered so a newly installed, unused scheme can receive its history.
std::map<string, string> InstalledDictionaries(Deployer* deployer, bool clouds) {
  std::map<string, path> files;
  for (const auto& dir : {deployer->shared_data_dir, deployer->shared_data_dir / "build",
                          deployer->user_data_dir, deployer->user_data_dir / "build"}) {
    std::error_code ec;
    for (std::filesystem::directory_iterator it(dir, ec), end; !ec && it != end; it.increment(ec)) {
      const string file = it->path().filename().string();
      const string suffix = ".schema.yaml";
      if (file.size() > suffix.size() && file.compare(file.size() - suffix.size(), suffix.size(), suffix) == 0)
        files[file.substr(0, file.size() - suffix.size())] = it->path();
    }
  }
  ConfigComponent<ConfigBuilder> source_config([](ConfigBuilder* builder) {
    builder->InstallPlugin(new AutoPatchConfigPlugin);
    builder->InstallPlugin(new DefaultConfigPlugin);
    builder->InstallPlugin(new LegacyPresetConfigPlugin);
    builder->InstallPlugin(new LegacyDictionaryConfigPlugin);
    // No SaveOutputPlugin: listing dictionaries must never deploy a schema.
  });
  std::map<string, string> result;
  for (const auto& [file, path] : files) {
    the<Config> loaded;
    if (path.parent_path().filename() == "build") {
      loaded.reset(new Config);
      if (!loaded->LoadFromFile(path)) continue;
    } else loaded.reset(source_config.Create(file + ".schema"));
    if (!loaded) continue;
    Config& config = *loaded;
    string id, label;
    if (!config.GetString("schema/schema_id", &id) || !SafeName(id) || !config.IsMap("engine")) continue;
    if (!config.GetString("schema/name", &label)) label = id;
    if (clouds) result[CloudHistoryDictionaryName(id)] = label;
    const auto translators = config.GetList("engine/translators");
    if (!translators) continue;
    for (size_t i = 0; i < translators->size(); ++i) {
      const auto value = translators->GetValueAt(i);
      if (!value) continue;
      const string prescription = value->str();
      const auto at = prescription.find('@');
      const string klass = prescription.substr(0, at);
      const string ns = at == string::npos ? "translator" : prescription.substr(at + 1);
      if (klass != "table_translator" && klass != "script_translator" && !config.IsValue(ns + "/user_dict")) continue;
      bool enabled = true;
      config.GetBool(ns + "/enable_user_dict", &enabled);
      string db_class = "userdb", name;
      config.GetString(ns + "/db_class", &db_class);
      if (!enabled || db_class != "userdb") continue;
      if (!config.GetString(ns + "/user_dict", &name)) {
        if (!config.GetString(ns + "/dictionary", &name)) continue;
        name = Language::get_language_component(name);
      }
      if (!SafeName(name)) continue;
      const string detail = label + (ns == "translator" ? "" : " / " + ns);
      auto& labels = result[name];
      if (!labels.empty()) labels += "、";
      labels += detail;
    }
  }
  result.erase("");
  return result;
}

class SchemaUserDictionarySync : public DeploymentTask {
 public:
  explicit SchemaUserDictionarySync(TaskInitializer) {}
  bool Run(Deployer* deployer) override {
    UserDictManager manager(deployer);
    UserDictList existing;
    manager.GetUserDictList(&existing);
    std::set<string> names(existing.begin(), existing.end());
    std::set<string> snapshots;
    std::error_code ec;
    if (std::filesystem::exists(deployer->sync_dir, ec)) {
      for (const auto& device : std::filesystem::directory_iterator(deployer->sync_dir)) {
        if (!device.is_directory()) continue;
        for (const auto& snapshot : std::filesystem::directory_iterator(device.path())) {
          const string filename = snapshot.path().filename().string();
          const string suffix = UserDb::snapshot_extension();
          if (snapshot.is_regular_file() && filename.size() > suffix.size() &&
              filename.compare(filename.size() - suffix.size(), suffix.size(), suffix) == 0)
            snapshots.insert(filename.substr(0, filename.size() - suffix.size()));
        }
      }
    }
    if (ec) throw std::filesystem::filesystem_error("无法读取用户词库同步目录", deployer->sync_dir, ec);
    // Do not require a local .userdb: a matching installed scheme is enough.
    for (const auto& [name, label] : InstalledDictionaries(deployer, true)) {
      if (snapshots.count(name)) names.insert(name);
    }
    LOG(INFO) << "synchronizing " << names.size() << " user dicts.";
    int failures = 0;
    for (const auto& name : names)
      if (!manager.Synchronize(name)) ++failures;
    if (failures) LOG(ERROR) << "failed synchronizing " << failures << "/" << names.size() << " user dicts.";
    return failures == 0;
  }
};
}  // namespace

bool ValidManagedUserEntry(const string& code, const string& text) {
  // UnityTableEncoder marks constructed phrases with an internal prefix.
  const string prefix = "\x7f" "enc\x1f";
  return ValidCloudEntry(code.compare(0, prefix.size(), prefix) == 0 ? code.substr(prefix.size()) : code, text);
}

std::map<string, string> UserDictionaryOptions() {
  auto& deployer = Service::instance().deployer();
  auto result = InstalledDictionaries(&deployer, false);
  UserDictList existing;
  UserDictManager(&deployer).GetUserDictList(&existing);
  const auto clouds = CloudHistorySchemas();
  std::set<string> cloud_names;
  for (const auto& schema : clouds) cloud_names.insert(CloudHistoryDictionaryName(schema));
  for (const auto& name : existing)
    if (SafeName(name) && !cloud_names.count(name)) result.try_emplace(name, "未关联方案");
  return result;
}

an<UserDictionary> OpenManagedUserDictionary(const string& name) {
  if (!SafeName(name) || !UserDictionaryOptions().count(name)) return nullptr;
  auto component = dynamic_cast<UserDictionaryComponent*>(UserDictionary::Require("user_dictionary"));
  if (!component) return nullptr;
  an<UserDictionary> dict(component->Create(name, "userdb"));
  if (!dict || !dict->Load()) return nullptr;
  return dict;
}

void RegisterUserDictionarySync() {
  Registry::instance().Register("trime_user_dict_sync", new Component<SchemaUserDictionarySync>);
}

bool StartUserDictionarySync() {
  rime_get_api()->cleanup_all_sessions();
  auto& deployer = Service::instance().deployer();
  deployer.ScheduleTask("installation_update");
  deployer.ScheduleTask("backup_config_files");
  deployer.ScheduleTask("trime_user_dict_sync");
  return deployer.StartMaintenance();
}
}  // namespace trime
