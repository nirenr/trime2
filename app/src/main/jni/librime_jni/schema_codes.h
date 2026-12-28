// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <string>
#include <vector>
namespace rime { class Schema; }
namespace trime {
// Read-only, serialized on the existing engine queue. Never creates a session or deploys data.
std::vector<std::string> HandwritingCodes(rime::Schema* schema, const std::vector<std::string>& words);
}
