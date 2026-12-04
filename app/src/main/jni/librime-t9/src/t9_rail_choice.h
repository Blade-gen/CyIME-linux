#pragma once

namespace cyime {
// Canonical spellings explicitly chosen on the T9 rail. Keep digit counts in
// the input buffer: e.g. fuzzy "xing" can consume either 946 or 9464.
inline constexpr const char* kRailChoice = "_cyime_t9_rail_choice";
}
