#ifndef CYIME_EXACT_LETTER_MASK_H_
#define CYIME_EXACT_LETTER_MASK_H_

#include <algorithm>
#include <string>
#include <string_view>

namespace cyime::exact_letter {

// The keyboard marks an explicit left swipe at the JNI boundary only. In the
// editor and in Rime's Context, a tap on "we" and a left swipe both remain w.
inline constexpr int kFlag = 0x40000000;
inline constexpr char kProperty[] = "_cyime_exact_letter_v1";
inline constexpr char kAliases[] = "speller/cyime_exact_letters";

inline char Alias(std::string_view pairs, char letter) {
  if (pairs.size() % 2 != 0) return 0;
  for (size_t i = 0; i < pairs.size(); i += 2)
    if (pairs[i] == letter) return pairs[i + 1];
  return 0;
}

// The two equal-sized halves are the original input and its lookup spelling.
// An empty property means ordinary typing and requires no input copy.
inline std::string_view Lookup(std::string_view value, std::string_view input) {
  return value.size() == 2 * input.size() && value.substr(0, input.size()) == input
      ? value.substr(input.size()) : input;
}

// A translator may also query unrelated text on the same engine. Never apply
// the editor's selection to another string, even if the offsets happen to fit.
inline std::string Segment(const std::string& value, const std::string& input,
                           size_t start, const std::string& raw) {
  if (value.empty() || start > input.size() || input.compare(start, raw.size(), raw) != 0) return {};
  const auto query = Lookup(value, input).substr(start, raw.size());
  return query == raw ? std::string() : std::string(query);
}

inline std::string Insert(std::string_view value, const std::string& input,
                          size_t caret, char letter, char alias) {
  if (!alias || caret > input.size()) return {};
  std::string query(Lookup(value, input));
  query.insert(caret, 1, alias);
  return std::string(input).insert(caret, 1, letter) + query;
}

// Rime reports the caret *after* each change. Use it to disambiguate repeated
// letters: deleting the first of two w's must not delete the second one's lock.
inline std::string AfterEdit(const std::string& value, const std::string& input, size_t caret) {
  if (value.empty() || value.size() % 2 != 0 || input.empty() || caret > input.size()) return {};
  const std::string_view old(value.data(), value.size() / 2);
  if (old == input) return value;
  std::string query = value.substr(old.size());
  const size_t tail = input.size() - caret;
  const size_t change = std::min(old.size(), input.size()) - std::min(tail, old.size());
  if (tail <= old.size() && old.substr(0, change) == std::string_view(input).substr(0, change) &&
      old.substr(old.size() - tail) == std::string_view(input).substr(caret)) {
    query.replace(change, old.size() - tail - change, input, change, caret - change);
  } else {
    // A whole-code rewrite (e.g. the preedit editor): trust only the unchanged prefix.
    const size_t same = std::mismatch(old.begin(), old.end(), input.begin(), input.end()).first - old.begin();
    query.replace(same, std::string::npos, input, same);
  }
  return query == input ? std::string() : input + query;
}

}  // namespace cyime::exact_letter
#endif
