// Standalone: c++ -std=c++17 exact_letter_mask_test.cc -o exact_letter_mask_test
#include "../src/exact_letter_mask.h"
#include <cassert>

int main() {
  using namespace cyime::exact_letter;
  assert(Alias("w!r%", 'w') == '!');
  assert(Alias("w!r%", 'r') == '%');
  assert(!Alias("w!r%", 'e'));
  assert(!Alias("w!r", 'w'));
  assert(Insert("", "U26", 3, 'w', 0).empty());  // Old, unmodified schema.

  const auto first = Insert("", "", 0, 'w', '!');
  assert(Lookup(first, "w") == "!");
  assert(Lookup(first, "e") == "e");  // A stale selection cannot affect other input.
  const auto both = Insert(first, "w", 1, 'r', '%');
  assert(Lookup(both, "wr") == "!%");
  const auto shifted = AfterEdit(both, "wUr", 2);
  assert(Lookup(shifted, "wUr") == "!U%");
  assert(AfterEdit(shifted, "wr", 1) == both);
  assert(AfterEdit(both, "w", 1) == first);
  assert(AfterEdit(first, "", 0).empty());
  assert(AfterEdit("", "w", 1).empty());  // Clear and retype.

  const auto second = Insert("", "w", 1, 'w', '!');
  assert(Lookup(second, "ww") == "w!");
  assert(AfterEdit(second, "w", 0) == first);
  assert(AfterEdit(second, "w", 1).empty());
  assert(AfterEdit(second, "we", 2).empty());
  const auto suffix = AfterEdit(second, "ww'an", 5);
  assert(Segment(suffix, "ww'an", 1, "w'an") == "!'an");
  assert(Segment(suffix, "ww'an", 0, "w").empty());
  assert(Segment(suffix, "ww'an", 1, "e").empty());
  assert(Segment(suffix, "ww'an", 1, "w") == "!");
  assert(AfterEdit(suffix, "w", 1).empty());
}
