// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <rime/common.h>
#include <rime/dict/user_dictionary.h>

namespace trime {
// All calls run on the serialized Rime queue, including dictionary management.
void RegisterCloudHistory();
std::string CloudHistoryDictionaryName(const std::string& schema);
rime::an<rime::UserDictionary> OpenCloudHistory(const std::string& schema);
std::vector<std::string> CloudHistorySchemas();
bool ValidCloudEntry(const std::string& code, const std::string& text);
}  // namespace trime
