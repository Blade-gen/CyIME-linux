// Public LCCC adjacent-word counts. Single thread, no decompressed files.
#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <memory>
#include <stdexcept>
#include <string>
#include <string_view>
#include <unordered_set>
#include <vector>
using namespace std;
using U = uint64_t;
using I = uint32_t;
// Minimal runtime-only environments may have libz.so.1 but no development
// headers.
#if __has_include(<zlib.h>)
#include <zlib.h>
#else
extern "C" {
void* gzopen(const char*, const char*);
char* gzgets(void*, char*, int);
int gzeof(void*);
int gzclose(void*);
int gzbuffer(void*, unsigned);
}
#endif
template <class F>
I lines(const char* path, I limit, F visit) {
  auto z = gzopen(path, "rb");
  if (!z) throw runtime_error("cannot open gzip");
  gzbuffer(z, 1 << 17);
  char buffer[65536];
  I n = 0;
  while ((!limit || n < limit) && gzgets(z, buffer, sizeof buffer)) {
    size_t len = strlen(buffer);
    if (len == sizeof(buffer) - 1 && buffer[len - 1] != '\n')
      throw runtime_error("oversized record");
    while (len && (buffer[len - 1] == '\n' || buffer[len - 1] == '\r')) --len;
    visit(string_view(buffer, len), ++n);
  }
  bool ok = (limit && n == limit) || gzeof(z);
  if (gzclose(z) || !ok || !n) throw runtime_error("invalid input gzip");
  return n;
}
string normalized(string_view s) {
  string key;
  key.reserve(s.size());
  for (auto c : s)
    if (c != ' ' && c != '\t') key += c;
  return key;
}
// UTF-16 BMP units, high to low. Same lexical order as Kotlin String.
U packed(string_view s) {
  if (s.empty() || s.size() > 12 || s.size() % 3) return 0;
  U w = 0;
  for (unsigned j = 0; j < s.size(); j += 3) {
    auto p = reinterpret_cast<const unsigned char*>(s.data() + j);
    if ((p[0] & 240) != 224 || (p[1] & 192) != 128 || (p[2] & 192) != 128)
      return 0;
    U c = ((p[0] & 15) << 12) | ((p[1] & 63) << 6) | (p[2] & 63);
    if (c < 0x4e00 || c > 0x9fff) return 0;
    w |= c << (48 - 16 * (j / 3));
  }
  return w;
}
string unpack(U w) {
  string s;
  while (w) {
    I x = w >> 48;
    s += char(224 | (x >> 12));
    s += char(128 | ((x >> 6) & 63));
    s += char(128 | (x & 63));
    w <<= 16;
  }
  return s;
}
struct Lex {
  static constexpr I CAP = 1 << 22;
  vector<I> slots = vector<I>(CAP);
  vector<U> names = {0};
  vector<I> denom = {0};
  I intern(U x) {
    if (!x) return 0;
    U h = x;
    h = (h ^ (h >> 30)) * 0xbf58476d1ce4e5b9ULL;
    h = (h ^ (h >> 27)) * 0x94d049bb133111ebULL;
    I j = (h ^ (h >> 31)) & (CAP - 1);
    while (slots[j] && names[slots[j]] != x) j = (j + 1) & (CAP - 1);
    if (!slots[j]) {
      if (names.size() >= CAP / 2) throw runtime_error("word limit exceeded");
      slots[j] = names.size();
      names.push_back(x);
      denom.push_back(0);
    }
    return slots[j];
  }
};
struct Winner {
  I id = 0, n = 0;
};
struct Group {
  I id;
  array<Winner, 4> top{};
};
static int count_words(const char* train, const char* valid, const char* dir,
                       I limit, I vlimit) {
  try {
    string root = string(dir) + "/";
    auto output = [&](string name) {
      ofstream f;
      f.exceptions(ios::failbit | ios::badbit);
      f.open(root + name);
      return f;
    };
    unordered_set<string> hold;
    vector<I> valid_ids;
    I vn = lines(valid, vlimit, [&](string_view line, I no) {
      if (hold.emplace(normalized(line)).second) valid_ids.push_back(no);
    });
    Lex lex;
    U capacity = limit ? min<U>(76000000, U(limit) * 128) : 76000000;
    unique_ptr<U[]> events(new U[capacity]);
    U used = 0, overlaps = 0, unknown = 0, unique = 0;
    // Exclude *every* training occurrence of every held-out utterance,
    // ignoring spaces. Split membership cannot depend on the tokenizer.
    I tn = lines(train, limit, [&](string_view line, I) {
      auto h = hold.find(normalized(line));
      if (h != hold.end()) {
        ++overlaps;
        return;
      }
      I prev = 0;
      for (size_t i = 0; i < line.size();) {
        size_t j = line.find_first_of(" \t", i);
        if (j == string_view::npos) j = line.size();
        auto t = line.substr(i, j - i);
        i = j + 1;
        if (t.empty()) continue;
        if (t == "<unk>") ++unknown;
        I id = lex.intern(packed(t));
        if (prev && id) {
          if (used == capacity) throw runtime_error("event budget exceeded");
          events[used++] = (U(prev) << 32) | id;
          ++lex.denom[prev];
        }
        prev = t.size() >= 6 ? id : 0;
      }
    });
    auto kept = output("valid-ids.txt");
    I clean = 0;
    for (auto n : valid_ids) {
      kept << n << "\n";
      ++clean;
    }
    kept.close();
    auto freq = output("contexts.tsv");
    for (size_t i = 1; i < lex.names.size(); ++i)
      if (lex.denom[i])
        freq << unpack(lex.names[i]) << '\t' << lex.denom[i] << '\n';
    freq.close();
    // Packed word IDs allow exact counts without a map per word. Keep
    // four alternatives and shrink probabilities with 16 pseudo-events.
    sort(events.get(), events.get() + used);
    vector<Group> groups;
    for (U i = 0; i < used;) {
      Group g{I(events[i] >> 32)};
      while (i < used && (events[i] >> 32) == g.id) {
        U k = events[i], j = i++;
        while (i < used && events[i] == k) ++i;
        ++unique;
        if (i - j < 3 || lex.denom[g.id] < 8) continue;
        Winner x{I(k), I(i - j)};
        for (auto& p : g.top)
          if (x.n > p.n || (x.n == p.n && lex.names[x.id] < lex.names[p.id]))
            swap(p, x);
      }
      if (g.top[0].n) groups.push_back(g);
    }
    events.reset();
    sort(groups.begin(), groups.end(), [&](const Group& a, const Group& b) {
      return lex.names[a.id] < lex.names[b.id];
    });
    auto table = output("words.tsv");
    I rows = 0;
    table << "# cyime-dict-word-continuations-v1\n";
    for (auto& g : groups)
      for (auto p : g.top)
        if (p.n) {
          table << unpack(lex.names[g.id]) << '\t' << unpack(lex.names[p.id])
                << '\t' << p.n << '\t' << lex.denom[g.id] + 16 << '\n';
          ++rows;
        }
    table.close();
    auto s = output("counts.json");
    s << "{\"train_lines\":" << tn << ",\"valid_lines\":" << vn
      << ",\"valid_unique\":" << hold.size()
      << ",\"valid_unique_after_train_exclusion\":" << clean
      << ",\"train_rows_matching_valid\":" << overlaps
      << ",\"unknown_tokens\":" << unknown << ",\"events\":" << used
      << ",\"unique_pairs\":" << unique
      << ",\"emitted_contexts\":" << groups.size()
      << ",\"emitted_rows\":" << rows << "}\n";
    s.close();
    return 0;
  } catch (const exception& e) {
    fprintf(stderr, "count_words: %s\n", e.what());
    return 1;
  }
}

int main(int argc, char** argv) {
  if (argc != 4 || !std::filesystem::create_directory(argv[3])) {
    fprintf(
        stderr,
        "usage: next_words TRAIN.seg.txt.gz VALID.seg.txt.gz NEW_OUTPUT_DIR\n");
    return 2;
  }
  return count_words(argv[1], argv[2], argv[3], 0, 0);
}
