#pragma once
// 候选里的表情（「候选里显示表情」，Rime 选项 emoji）最多一个、最早排第三（Cyletix 2026-12-07：「emoji 太多了，而且太靠前了，
// emoji 最多排到第三个，最多一个」）。表情由方案的 simplifier@emoji 接在词后面（开心 😄 😊……），一个词可以跟好几个，
// 首选是「开心」时表情就排第二。这里在每个方案自己的过滤器之后（cyime_pins 过滤器里，engine.cc 把它接在所有方案后面）
// 统一处理，所以所有布局、所有方案（26 键、九键、14/17/18 键、双拼、注音、自建和导入方案）都一样，不改方案文件：
// - 整个候选列表只留第一个表情，其余的不出；
// - 它前面至少有两个别的候选：原来就排第三或更后，位置不变；排第一、第二的，挪到第二个别的候选后面；
//   前面凑不满两个候选（整个列表只有一个词）就不出。
// - 只管 simplifier 转出来的表情（候选类型 simplified）。用户自己固定的表情（cyime_pins）不挪不删，也算那一个；
//   符号方案里专门列表情的（/bq 这类 punct 候选）、我的短语里写的表情不受影响。
// 肤色不在候选栏上一个个摆出来：长按（Windows 右键）这个表情选肤色（安卓 EmojiSkinTone、Windows emoji_tone.hpp）。
// Shared by CyIME Android (app/src/main/jni/librime_jni) and CyIME Windows (third_party/cyime-engine/policy); keep both
// copies identical. No librime types here, so the rules can be tested without the engine (test/emoji_limit_test.cc).
#include <cstddef>
#include <cstdint>
#include <string>

namespace cyime::emoji_limit {

// The place the one emoji may take at the earliest (1-based).
constexpr std::size_t kEarliestPlace = 3;

namespace detail {
// Code points of UTF-8 text; false for malformed text.
template <typename Visit>
inline bool ForEachCodePoint(const std::string& text, Visit visit) {
  for (std::size_t i = 0; i < text.size();) {
    const auto c = static_cast<unsigned char>(text[i]);
    std::uint32_t cp = 0;
    std::size_t extra = 0;
    if (c < 0x80) cp = c;
    else if ((c >> 5) == 0x6) { cp = c & 0x1F; extra = 1; }
    else if ((c >> 4) == 0xE) { cp = c & 0x0F; extra = 2; }
    else if ((c >> 3) == 0x1E) { cp = c & 0x07; extra = 3; }
    else return false;
    if (i + extra >= text.size() && extra) return false;
    for (std::size_t k = 1; k <= extra; ++k) {
      const auto next = static_cast<unsigned char>(text[i + k]);
      if ((next >> 6) != 0x2) return false;
      cp = (cp << 6) | (next & 0x3F);
    }
    if (!visit(cp)) return false;
    i += extra + 1;
  }
  return true;
}

// Shown as a colour emoji by itself (Unicode Emoji_Presentation=Yes in the BMP; emoji-data.txt).
inline bool BmpEmojiPresentation(std::uint32_t cp) {
  switch (cp) {
    case 0x231A: case 0x231B: case 0x23F0: case 0x23F3: case 0x25FD: case 0x25FE: case 0x2614: case 0x2615:
    case 0x267F: case 0x2693: case 0x26A1: case 0x26AA: case 0x26AB: case 0x26BD: case 0x26BE: case 0x26C4:
    case 0x26C5: case 0x26CE: case 0x26D4: case 0x26EA: case 0x26F2: case 0x26F3: case 0x26F5: case 0x26FA:
    case 0x26FD: case 0x2705: case 0x270A: case 0x270B: case 0x2728: case 0x274C: case 0x274E: case 0x2753:
    case 0x2754: case 0x2755: case 0x2757: case 0x2795: case 0x2796: case 0x2797: case 0x27B0: case 0x27BF:
    case 0x2B1B: case 0x2B1C: case 0x2B50: case 0x2B55:
      return true;
    default:
      return (cp >= 0x23E9 && cp <= 0x23EC) || (cp >= 0x2648 && cp <= 0x2653);
  }
}

// A code point that makes text an emoji: pictographs from U+1F000, the emoji variation selector, the keycap mark,
// or a BMP character shown as emoji by itself.
inline bool Pictographic(std::uint32_t cp) {
  return (cp >= 0x1F000 && cp <= 0x1FAFF) || cp == 0xFE0F || cp == 0x20E3 || BmpEmojiPresentation(cp);
}

// A code point an emoji sequence may also contain: joiner, tags, symbols it is built from (♀ ♂ ⚕ ❤), keycap bases.
inline bool EmojiPart(std::uint32_t cp) {
  return Pictographic(cp) || cp == 0x200D || cp == 0xFE0E || (cp >= 0xE0020 && cp <= 0xE007F) ||
         (cp >= 0x2000 && cp <= 0x2BFF) || cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299 ||
         cp == 0x00A9 || cp == 0x00AE || (cp >= '0' && cp <= '9') || cp == '#' || cp == '*';
}
}  // namespace detail

// Text that is one emoji (or an emoji sequence): every code point belongs to emoji, and one of them shows it as an
// emoji. Symbols the 打符号名出符号 table gives (★ ♥ ✓ ← ① ℃) are not emoji: they are text symbols.
inline bool IsEmoji(const std::string& text) {
  if (text.empty()) return false;
  bool pictographic = false;
  const bool parts = detail::ForEachCodePoint(text, [&](std::uint32_t cp) {
    pictographic = pictographic || detail::Pictographic(cp);
    return detail::EmojiPart(cp);
  });
  return parts && pictographic;
}

// Decides candidate by candidate where the menu's one emoji goes. The caller reads candidates in order and asks
// Offer for each; a held emoji is shown as soon as HeldDue (after the second other candidate).
class Placement {
 public:
  enum class Action { kShow, kHold, kDrop };
  // `shown`: an emoji is already in the menu (the user pinned one), so no other is shown.
  explicit Placement(bool shown = false) : shown_(shown) {}
  Action Offer(bool emoji) {
    if (!emoji) { ++others_; return Action::kShow; }
    if (shown_ || held_) return Action::kDrop;
    if (others_ + 1 >= kEarliestPlace) { shown_ = true; return Action::kShow; }
    held_ = true;
    return Action::kHold;
  }
  // The held emoji may be shown now: enough other candidates are before it.
  bool HeldDue() const { return held_ && others_ + 1 >= kEarliestPlace; }
  void ShowHeld() { held_ = false; shown_ = true; }
  bool holding() const { return held_; }

 private:
  std::size_t others_ = 0;
  bool shown_ = false;
  bool held_ = false;
};

}  // namespace cyime::emoji_limit
