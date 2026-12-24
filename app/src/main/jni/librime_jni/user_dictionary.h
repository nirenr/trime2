// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <rime/common.h>
#include <rime/dict/user_dictionary.h>

namespace trime {
// Serialized on the Rime queue, like cloud history operations.
std::map<std::string, std::string> UserDictionaryOptions();
bool ValidManagedUserEntry(const std::string& code, const std::string& text);
rime::an<rime::UserDictionary> OpenManagedUserDictionary(const std::string& name);
void RegisterUserDictionarySync();
bool StartUserDictionarySync();
}  // namespace trime
