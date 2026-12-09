// 候选里的表情最多一个、最早排第三（emoji_limit.h）。No librime: g++ -std=c++17 -I.. emoji_limit_test.cc && ./a.out
// The menu loop below is the one EmojiLimitTranslation (candidate_pins.cc) runs over Rime's candidates.
#include "../emoji_limit.h"
#include <cstdio>
#include <string>
#include <vector>

using cyime::emoji_limit::IsEmoji;
using cyime::emoji_limit::Placement;

struct Item { std::string text; bool simplified; };

static std::vector<std::string> Menu(const std::vector<Item>& source, bool pinned_emoji = false) {
  Placement placement(pinned_emoji);
  std::vector<std::string> shown;
  std::string held;
  size_t next = 0;
  while (true) {
    if (placement.HeldDue()) { shown.push_back(held); placement.ShowHeld(); continue; }
    if (next == source.size()) break;
    const auto& item = source[next++];
    switch (placement.Offer(item.simplified && IsEmoji(item.text))) {
      case Placement::Action::kShow: shown.push_back(item.text); break;
      case Placement::Action::kHold: held = item.text; break;
      case Placement::Action::kDrop: break;
    }
  }
  return shown;
}

static int failures = 0;
static void Expect(bool ok, const char* what) {
  if (!ok) { std::printf("FAIL: %s\n", what); ++failures; }
}
static std::string Join(const std::vector<std::string>& texts) {
  std::string out;
  for (const auto& t : texts) out += (out.empty() ? "" : " ") + t;
  return out;
}

int main() {
  // Emoji: pictographs, ZWJ sequences, flags, keycaps, BMP emoji shown as emoji, text-default symbols with FE0F.
  for (const char* e : {"😄", "👍", "🙆‍♀️", "👨‍👩‍👧", "🇨🇳", "1️⃣", "#️⃣", "⭐", "✨", "☕", "⚡", "❤️", "☀️", "👍🏽", "🏻"})
    Expect(IsEmoji(e), e);
  // Not emoji: words, the 打符号名出符号 symbols (text symbols), digits, mixed text.
  for (const char* t : {"开心", "ok", "1", "#", "★", "☆", "♥", "♀", "✓", "←", "①", "℃", "²", "+", "开心😄", "😄a", ""})
    Expect(!IsEmoji(t), t);
  Expect(!IsEmoji(std::string("\xF0\x9F\x98", 3)), "truncated UTF-8");

  // kaixin: 开心 😄 😊 ... → the first emoji third, the second gone.
  auto menu = Menu({{"开心", false}, {"😄", true}, {"😊", true}, {"凯欣", false}, {"开", false}, {"🥳", true}});
  Expect(Join(menu) == "开心 凯欣 😄 开", Join(menu).c_str());
  // An emoji already third or later keeps its place.
  menu = Menu({{"好的", false}, {"浩荡", false}, {"号的", false}, {"👌", true}, {"🙆‍♂️", true}, {"好", false}});
  Expect(Join(menu) == "好的 浩荡 号的 👌 好", Join(menu).c_str());
  // Second place moves to third.
  menu = Menu({{"赞", false}, {"👍", true}, {"站", false}, {"🙌", true}, {"沾", false}});
  Expect(Join(menu) == "赞 站 👍 沾", Join(menu).c_str());
  // Only one other candidate: the emoji cannot be third and is not shown.
  menu = Menu({{"赞", false}, {"👍", true}});
  Expect(Join(menu) == "赞", Join(menu).c_str());
  // Emoji that are not simplifier output (punct lists, user phrases) are left alone.
  menu = Menu({{"😀", false}, {"😃", false}, {"😄", false}});
  Expect(Join(menu) == "😀 😃 😄", Join(menu).c_str());
  // Symbols from 打符号名出符号 (also simplifier output) are not emoji.
  menu = Menu({{"星号", false}, {"★", true}, {"☆", true}, {"⭐", true}, {"✨", true}, {"心", false}});
  Expect(Join(menu) == "星号 ★ ☆ ⭐ 心", Join(menu).c_str());
  // A pinned emoji counts as the one emoji: no other is shown.
  menu = Menu({{"开心", false}, {"😄", true}, {"凯欣", false}, {"开", false}}, true);
  Expect(Join(menu) == "开心 凯欣 开", Join(menu).c_str());
  // Never more than one in a long menu.
  std::vector<Item> many;
  for (int i = 0; i < 40; ++i) many.push_back({i % 2 ? "😄" : "字", i % 2 == 1});
  int emoji = 0;
  for (const auto& t : Menu(many)) emoji += IsEmoji(t);
  Expect(emoji == 1, "one emoji in a long menu");

  if (failures) return 1;
  std::printf("emoji_limit_test: all passed\n");
  return 0;
}
