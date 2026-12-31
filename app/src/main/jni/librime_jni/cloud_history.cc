// SPDX-License-Identifier: GPL-3.0-or-later
#include "cloud_history.h"

#include <cmath>
#include <filesystem>
#include <rime/candidate.h>
#include <rime/context.h>
#include <rime/engine.h>
#include <rime/registry.h>
#include <rime/schema.h>
#include <rime/segmentation.h>
#include <rime/service.h>
#include <rime/translation.h>
#include <rime/translator.h>

namespace trime {
using namespace rime;
namespace {
constexpr const char* kPrefix = "cloud_";
std::string HexDecode(const std::string& text) {
  if (text.size() % 2) return {};
  const std::string hex("0123456789abcdef");
  std::string decoded;
  for (size_t i = 0; i < text.size(); i += 2) {
    auto a = hex.find(text[i]), b = hex.find(text[i + 1]);
    if (a == string::npos || b == string::npos) return {};
    decoded += static_cast<char>((a << 4) | b);
  }
  return decoded;
}
std::string DictionaryName(const std::string& schema) {
  if (schema.empty() || schema.front() == '.' || schema.size() > 100)
    return {};
  constexpr char hex[] = "0123456789abcdef";
  std::string name(kPrefix);
  // Common IDs, including Chinese names, remain readable. Escape only path
  // separators, control bytes and characters invalid in Windows filenames.
  const size_t trailing = schema.find_last_not_of(". ");
  for (size_t i = 0; i < schema.size(); ++i) {
    unsigned char c = schema[i];
    if (c < 32 || c == 127 || std::string("<>:\"/\\|?*%").find(c) != string::npos ||
        trailing == string::npos || i > trailing) {
      name += '%'; name += hex[c >> 4]; name += hex[c & 15];
    } else name += c;
  }
  if (name.size() + std::string(".userdb").size() > 240) return {};
  return name;
}

std::string SchemaFromName(const std::string& name) {
  const std::string prefix(kPrefix);
  std::string schema;
  if (name.compare(0, prefix.size(), prefix)) return {};
  for (size_t i = prefix.size(); i < name.size(); ++i) {
    if (name[i] != '%') schema += name[i];
    else {
      if (i + 2 >= name.size()) return {};
      auto decoded = HexDecode(name.substr(i + 1, 2));
      if (decoded.empty()) return {};
      schema += decoded; i += 2;
    }
  }
  return DictionaryName(schema) == name ? schema : "";
}

class CloudHistoryCandidate : public SimpleCandidate {
 public:
  CloudHistoryCandidate(const string& text, const string& code, size_t end)
      : SimpleCandidate("cloud_history", 0, end, text, "云词", code), code(code) {}
  string code;
};

class CloudHistoryTranslator : public Translator {
 public:
  explicit CloudHistoryTranslator(const Ticket& ticket) : Translator(ticket) {
    commit_ = engine_->context()->commit_notifier().connect([this](Context* ctx) {
      if (!LearningAllowed(ctx) || !dict_) return;
      std::set<string> learned;
      for (const auto& segment : ctx->composition()) {
        for (const auto& candidate : Candidate::GetGenuineCandidates(segment.GetSelectedCandidate())) {
          auto cloud = As<CloudHistoryCandidate>(candidate);
          if (cloud && learned.insert(cloud->code + '\t' + cloud->text()).second) {
            DictEntry entry; entry.custom_code = cloud->code; entry.text = cloud->text();
            dict_->UpdateEntry(entry, 1);
          }
        }
      }
    });
    delete_ = engine_->context()->delete_notifier().connect([this](Context* ctx) {
      if (!LearningAllowed(ctx) || !dict_) return;
      for (const auto& candidate : Candidate::GetGenuineCandidates(ctx->GetSelectedCandidate())) {
        auto cloud = As<CloudHistoryCandidate>(candidate);
        if (cloud) {
          DictEntry entry; entry.custom_code = cloud->code; entry.text = cloud->text();
          dict_->UpdateEntry(entry, -1);
        }
      }
    });
  }
  ~CloudHistoryTranslator() { commit_.disconnect(); delete_.disconnect(); }
  an<Translation> Query(const string& input, const Segment& segment) override {
    auto ctx = engine_->context();
    // The stored code belongs to the entire original composition, not one of
    // its converted segments. Do not offer it after a prefix was selected.
    if (!ctx->get_option("cloud_history") || ctx->get_option("ascii_mode") ||
        ctx->get_option("trime_no_learning") ||
        !ctx->get_option("cloud_history_allowed") || segment.start != 0 ||
        segment.end != ctx->input().size() || ctx->caret_pos() != segment.end ||
        input != ctx->input() || !ValidCloudEntry(input, "x"))
      return nullptr;
    if (!dict_) dict_ = OpenCloudHistory(engine_->schema()->schema_id());
    if (!dict_ || !dict_->loaded()) return nullptr;
    UserDictEntryIterator entries;
    dict_->LookupWords(&entries, input, false);
    auto result = New<FifoTranslation>();
    for (; !entries.exhausted(); entries.Next()) {
      auto entry = entries.Peek();
      if (!entry || entry->custom_code != input + " ") continue;
      auto candidate = New<CloudHistoryCandidate>(entry->text, input, segment.end);
      // Keep normal local candidates ahead; preserve learning order among
      // cloud entries and let the scheme's filters process these normally.
      const auto weight = std::exp(entry->weight);
      candidate->set_quality(-1 + weight / (1 + weight));
      result->Append(candidate);
    }
    return result->exhausted() ? nullptr : result;
  }
 private:
  bool LearningAllowed(Context* ctx) {
    return ctx->get_option("cloud_history") && ctx->get_option("cloud_history_allowed") &&
           !ctx->get_option("ascii_mode") && !ctx->get_option("trime_no_learning");
  }
  an<UserDictionary> dict_;
  connection commit_, delete_;
};
}  // namespace

bool ValidCloudEntry(const std::string& code, const std::string& text) {
  if (code.empty() || code.size() > 512 || text.empty() || text.size() > 4096 ||
      code.front() == ' ' || code.back() == ' ') return false;
  for (unsigned char c : code) if (c < 32 || c == 127) return false;
  for (unsigned char c : text) if (c < 32 || c == 127) return false;
  return true;
}

std::string CloudHistoryDictionaryName(const std::string& schema) {
  return DictionaryName(schema);
}

an<UserDictionary> OpenCloudHistory(const std::string& schema) {
  auto name = DictionaryName(schema);
  auto component = dynamic_cast<UserDictionaryComponent*>(
      UserDictionary::Require("user_dictionary"));
  if (name.empty() || !component) return nullptr;
  an<UserDictionary> dict(component->Create(name, "userdb"));
  if (!dict || !dict->Load()) return nullptr;
  return dict;
}

std::vector<std::string> CloudHistorySchemas() {
  std::vector<std::string> result;
  std::error_code ec;
  const auto dir = Service::instance().deployer().user_data_dir;
  for (std::filesystem::directory_iterator it(dir, ec), end; !ec && it != end; it.increment(ec)) {
    auto file = it->path().filename().string();
    const std::string suffix(".userdb");
    if (file.size() <= suffix.size() ||
        file.compare(file.size() - suffix.size(), suffix.size(), suffix)) continue;
    auto schema = SchemaFromName(file.substr(0, file.size() - suffix.size()));
    if (!schema.empty()) result.push_back(schema);
  }
  std::sort(result.begin(), result.end());
  result.erase(std::unique(result.begin(), result.end()), result.end());
  return result;
}

void RegisterCloudHistory() {
  Registry::instance().Register("cloud_history_translator", new Component<CloudHistoryTranslator>);
}
}  // namespace trime
