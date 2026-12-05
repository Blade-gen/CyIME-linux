// 中英混输: see mixed_input.h.
#include "mixed_input.h"
#include "exact_letter_mask.h"

#include <algorithm>
#include <array>
#include <cctype>
#include <cmath>
#include <fstream>
#include <functional>
#include <limits>
#include <map>
#include <memory>
#include <regex>
#include <set>
#include <string_view>
#include <unordered_map>
#include <utility>
#include <vector>

#include <rime/candidate.h>
#include <rime/config.h>
#include <rime/context.h>
#include <rime/deployer.h>
#include <rime/dict/dictionary.h>
#include <rime/dict/prism.h>
#include <rime/dict/table.h>
#include <rime/dict/user_dictionary.h>
#include <rime/dict/corrector.h>
#include <rime/engine.h>
#include <rime/filter.h>
#include <rime/gear/script_translator.h>
#include <rime/registry.h>
#include <rime/resource.h>
#include <rime/schema.h>
#include <rime/segmentation.h>
#include <rime/service.h>
#include <rime/translation.h>
#include <rime/translator.h>
#include <t9_ngram_model.h>

// cyime_rime/t9_cylm_sentence.h (that header needs CyLM's own include path).
namespace rime {
void T9CylmSuspend(bool on);
}  // namespace rime

namespace cyime {
namespace {
using namespace rime;

constexpr char kOption[] = "cyime_mixed_input";
constexpr char kType[] = "cyime_mixed";
constexpr size_t kMaxInput = 48;
constexpr size_t kMaxWord = 20;
// The readings of one pinyin piece the word model chooses among, and the sentences it keeps while joining pieces.
constexpr size_t kPieceReadings = 4;
constexpr size_t kBeam = 8;
// Pieces converted that were not converted for an earlier key (typing extends only the last one).
constexpr size_t kMaxNewPieces = 24;
// The last piece's final syllable typed only in part (lo|g for 老公 against the word log): it is still being typed, so
// such a reading pays this much against a cut that reads those letters in full.
constexpr double kPartialTail = 3.0;
// A reading of a piece its letters do not spell in full (corrected, fuzzy, abbreviated): 你想 for nixian against 你先.
constexpr double kInexact = 5.0;
// The main translator's order of a piece's readings (its user dictionary, phrases and context): each place down costs
// this much.
constexpr double kReadingRank = 1.0;
// An English word whose letters also read as whole syllables (you, men, demo): pinyin is what was most likely meant.
// On merged keys (14 keys, merged-key layouts), where the same keys spell many more words: measured on 14 keys,
// mid-typing English flashes 222 -> 118 of 2153 sentences for 77 -> 74 of 168 mixed sentences right. On 26 keys the
// same cost lost 5 of 111 mixed sentences for 30 fewer flashes (74 -> 44), so it is 0 there.
constexpr double kPinyinWordMerged = 3.0;
// Merged keys spell English words in most Chinese input, and converting the pinyin after each is most of what mixed
// input costs per key: none after a start where the sentence is this much less likely than the menu's reading of the
// same letters. 14 keys, 60 Chinese sentences: per-key p90 +3.1 ms -> +0.6 ms over the option off, mixed sentences
// right 74 -> 74 of 168 (4: 72, 12: 73 and +1.4 ms). On 26 keys it lost 3 of 114 for time not needed there.
constexpr double kPieceBehindMerged = 8.0;
// English words the model lacks: its unseen-word probability, and less the lower the word ranks in the English list
// (cyime_english.dict.yaml weight 10000 - rank, 1 for words outside the top 10000).
constexpr double kRankSpan = 2.0;
constexpr double kUnrankedExtra = 3.0;
// Two-letter words: almost all are abbreviations or pinyin syllables; only these and capitals typed on purpose.
const std::set<std::string> kTwoLetter = {"ok", "hi", "go", "no", "up", "ai", "id", "pk", "ps", "tv", "pc"};

bool IsLetter(char c) { return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'); }
char Lower(char c) { return c >= 'A' && c <= 'Z' ? static_cast<char>(c - 'A' + 'a') : c; }
std::string LowerOf(const std::string& s) {
  std::string out(s);
  for (auto& c : out) c = Lower(c);
  return out;
}

// ---- English word list ----

struct Word {
  std::string text;  // as the dictionary writes it (WiFi, PPT, iPhone)
  int weight = 1;    // cyime_english.dict.yaml (10000 - rank), 1 outside the top 10000
  bool caps = false; // all capitals (an acronym)
};

class Lexicon {
 public:
  static Lexicon& Get() {
    static Lexicon lexicon;
    return lexicon;
  }
  void EnsureLoaded() {
    const auto& deployer = Service::instance().deployer();
    const std::string shared = deployer.shared_data_dir.string(), user = deployer.user_data_dir.string();
    if (loaded_ && shared == shared_ && user == user_) return;
    shared_ = shared;
    user_ = user;
    loaded_ = true;
    nodes_.assign(1, Node());
    words_.clear();
    std::unordered_map<std::string, int> weights;
    ReadDict("cyime_english.dict.yaml", [&](const std::string& text, const std::string& code, int weight) {
      if (LowerOf(text) == code) weights[code] = std::max(weights[code], weight);
    });
    std::set<std::string> seen;
    auto add = [&](const std::string& text, const std::string& code, int) {
      if (text.size() < 2 || text.size() > kMaxWord || LowerOf(text) != code) return;
      if (!std::all_of(text.begin(), text.end(), IsLetter)) return;
      if (!seen.insert(text).second) return;
      Word word;
      word.text = text;
      const auto w = weights.find(code);
      word.weight = w == weights.end() ? 1 : w->second;
      word.caps = std::all_of(text.begin(), text.end(), [](char c) { return c >= 'A' && c <= 'Z'; });
      Insert(code, static_cast<int>(words_.size()));
      words_.push_back(word);
    };
    ReadDict("en_dicts/en.dict.yaml", add);
    ReadDict("en_dicts/en_ext.dict.yaml", add);
    ReadDict("cyime_english.dict.yaml", add);
  }
  struct Node {
    std::array<int32_t, 26> next;
    std::vector<int> words;
    Node() { next.fill(-1); }
  };
  const std::vector<Node>& nodes() const { return nodes_; }
  const Word& word(int i) const { return words_[i]; }
  int Weight(const std::string& lower) const {
    int node = 0;
    for (char c : lower) {
      if (c < 'a' || c > 'z') return 0;
      node = nodes_[node].next[c - 'a'];
      if (node < 0) return 0;
    }
    int best = 0;
    for (int i : nodes_[node].words) best = std::max(best, words_[i].weight);
    return best;
  }

 private:
  template <class F>
  void ReadDict(const std::string& name, F&& add) {
    std::ifstream in(shared_ + "/" + name);
    if (!in) in.open(user_ + "/" + name);
    if (!in) return;
    std::string line;
    bool body = false;
    while (std::getline(in, line)) {
      if (!line.empty() && line.back() == '\r') line.pop_back();
      if (!body) {
        body = line == "...";
        continue;
      }
      if (line.empty() || line[0] == '#') continue;
      const auto tab = line.find('\t');
      if (tab == std::string::npos) continue;
      const auto tab2 = line.find('\t', tab + 1);
      const std::string text = line.substr(0, tab);
      const std::string code = line.substr(tab + 1, tab2 == std::string::npos ? std::string::npos : tab2 - tab - 1);
      int weight = 1;
      if (tab2 != std::string::npos) weight = std::max(1, std::atoi(line.c_str() + tab2 + 1));
      add(text, code, weight);
    }
  }
  void Insert(const std::string& code, int index) {
    int node = 0;
    for (char c : code) {
      if (c < 'a' || c > 'z') return;
      int& next = nodes_[node].next[c - 'a'];
      if (next < 0) {
        next = static_cast<int>(nodes_.size());
        nodes_.emplace_back();
      }
      node = nodes_[node].next[c - 'a'];
    }
    nodes_[node].words.push_back(index);
  }

  bool loaded_ = false;
  std::string shared_, user_;
  std::vector<Node> nodes_;
  std::vector<Word> words_;
};

// The model's word for an English text: as written, lower case, capitalized, upper case.
int32_t EnglishId(const T9NgramModel* model, const std::string& text) {
  int32_t id = model->Id(text);
  if (id != T9NgramModel::kUnseen) return id;
  std::string lower = LowerOf(text);
  if ((id = model->Id(lower)) != T9NgramModel::kUnseen) return id;
  std::string cap = lower;
  cap[0] = static_cast<char>(std::toupper(static_cast<unsigned char>(cap[0])));
  if ((id = model->Id(cap)) != T9NgramModel::kUnseen) return id;
  std::string upper = lower;
  for (auto& c : upper) c = static_cast<char>(std::toupper(static_cast<unsigned char>(c)));
  return model->Id(upper);
}

double UnknownEnglish(const T9NgramModel* model, const std::string& text) {
  const double unseen = model->LogProb(T9NgramModel::kUnseen, T9NgramModel::kUnseen);
  const int weight = Lexicon::Get().Weight(LowerOf(text));
  if (weight > 1) return unseen - kRankSpan * (1.0 - std::min(weight, 10000) / 10000.0);
  return unseen - kRankSpan - kUnrankedExtra;
}

// One scored token: the model word, and the price of an English word the model lacks (NaN: price from the model).
struct Token {
  int32_t id;
  double price;
};

void Tokenize(const T9NgramModel* model, const std::string& text, std::vector<Token>* out) {
  size_t i = 0;
  std::vector<int32_t> parts;
  while (i < text.size()) {
    if (IsLetter(text[i])) {
      size_t j = i;
      while (j < text.size() && IsLetter(text[j])) ++j;
      const std::string word = text.substr(i, j - i);
      const int32_t id = EnglishId(model, word);
      out->push_back({id, id == T9NgramModel::kUnseen ? UnknownEnglish(model, word)
                                                       : std::numeric_limits<double>::quiet_NaN()});
      i = j;
      continue;
    }
    const unsigned char c = static_cast<unsigned char>(text[i]);
    if (c < 0x80) {  // digits, spaces, punctuation: not scored
      ++i;
      continue;
    }
    size_t j = i;
    while (j < text.size() && static_cast<unsigned char>(text[j]) >= 0x80) ++j;
    model->Decompose(text.substr(i, j - i), &parts);
    for (int32_t id : parts) out->push_back({id, std::numeric_limits<double>::quiet_NaN()});
    i = j;
  }
}

struct ChainState {
  double score = 0;
  int32_t a = T9NgramModel::kUnseen, b = T9NgramModel::kUnseen;
  bool started = false;
};

void Extend(const T9NgramModel* model, const std::vector<Token>& tokens, ChainState* state) {
  for (const auto& t : tokens) {
    double p;
    if (!std::isnan(t.price)) p = t.price;
    else if (!state->started) p = model->Start(t.id, false);
    else p = model->LogProb3(state->a, state->b, t.id);
    state->score += p;
    state->a = state->started ? state->b : T9NgramModel::kUnseen;
    state->b = t.id;
    state->started = true;
  }
}

// ---- Key layouts ----

// Which letters each typed key stands for: 14 keys type Q for q and w (derive/^(.{N})[qw](.*)$/$1Q$2/), the
// keyboard's merged-key layouts type a for a and s (derive/[s]/a/); other layouts type the letters themselves.
struct KeyMap {
  std::array<std::string, 128> letters;
  bool merged = false;
  KeyMap() {
    for (int c = 0; c < 128; ++c) {
      if (c >= 'a' && c <= 'z') letters[c] = std::string(1, static_cast<char>(c));
      else if (c >= 'A' && c <= 'Z') letters[c] = std::string(1, static_cast<char>(c - 'A' + 'a'));
    }
  }
  void Read(Config* config) {
    auto list = config->GetList("speller/algebra");
    if (!list) return;
    static const std::regex grouped(R"(^derive/\^\(\.\{\d+\}\)\[([a-z]+)\]\(\.\*\)\$/\$1([A-Za-z])\$2/$)");
    static const std::regex merged_letter(R"(^derive/\[([a-z]+)\]/([a-z])/$)");
    std::map<char, std::set<char>> groups;
    for (size_t i = 0; i < list->size(); ++i) {
      auto value = As<ConfigValue>(list->GetAt(i));
      if (!value) continue;
      const std::string rule = value->str();
      std::smatch m;
      if (std::regex_match(rule, m, grouped) || std::regex_match(rule, m, merged_letter)) {
        const char key = m[2].str()[0];
        for (char c : m[1].str()) groups[key].insert(c);
        if (key >= 'a' && key <= 'z') groups[key].insert(key);
      }
    }
    for (const auto& g : groups) {
      letters[static_cast<unsigned char>(g.first)] = std::string(g.second.begin(), g.second.end());
      merged = true;
    }
    std::string pairs;
    if (merged && config->GetString(exact_letter::kAliases, &pairs)) {
      for (size_t i = 0; i + 1 < pairs.size(); i += 2) {
        const auto code = static_cast<unsigned char>(pairs[i + 1]);
        if (code < letters.size() && letters[code].empty() && pairs[i] >= 'a' && pairs[i] <= 'z')
          letters[code] = std::string(1, pairs[i]);
      }
    }
  }
};

// ---- The translator ----

class MixedCandidate : public SimpleCandidate {
 public:
  MixedCandidate(size_t start, size_t end, const std::string& text, double score, bool typed_full, bool scored, bool completion = false, bool explicit_word = false)
      : SimpleCandidate(kType, start, end, text), score_(score), typed_full_(typed_full), scored_(scored),
        completion_(completion), explicit_word_(explicit_word) {}
  bool completion() const { return completion_; }
  bool explicit_word() const { return explicit_word_; }
  // Whether the typed letters read as whole syllables, the last one perhaps typed in part.
  bool typed_full() const { return typed_full_; }
  double score() const { return score_; }
  bool scored() const { return scored_; }

 private:
  double score_;
  bool typed_full_;
  bool scored_, completion_, explicit_word_;
};

// The main translator's settings and dictionary, without the user dictionary: what is picked is learned once, by the
// main one, and this copy never opens, commits or reverts the shared user dictionary's transactions (its commit,
// delete and backspace handlers return early without one).
class QuietScriptTranslator : public ScriptTranslator {
 public:
  explicit QuietScriptTranslator(const Ticket& ticket) : ScriptTranslator(ticket) { user_dict_.reset(); }
  bool Memorize(const CommitEntry&) override { return true; }
  bool ProcessSegmentOnCommit(CommitEntry&, const Segment&) override { return true; }
};

an<const T9NgramModel> OpenModel(Engine* engine) {
  std::string model;
  if (!engine->schema()->config()->GetString("t9/ngram_model", &model) || model.empty()) return nullptr;
  const ResourceType type{"t9_ngram", "", ".lm"};
  the<ResourceResolver> resolver(Service::instance().CreateResourceResolver(type));
  return T9NgramModel::Open(resolver->ResolvePath(model).string());
}

// The mixed sentence the translator made for the engine's current input. The translator hands it to the order filter
// here instead of to the menu: the candidate rules (cyime_candidate_policy) order the menu as if it were not there,
// and the filter leaves every input without one untouched.
std::map<const Engine*, an<MixedCandidate>>& Produced() {
  static std::map<const Engine*, an<MixedCandidate>> produced;
  return produced;
}

// The menu's first candidates for each input typed so far that read all of it in Chinese, with whether the letters
// spell each in full: while the letters before the first English word were typed, the menu showed them read with
// everything the main translator weighs (CyLM, the user dictionary, context). The piece the input starts with takes
// its readings from here instead of converting them again, which is most of what mixed input costs per key.
// Cleared on commit.
using Readings = std::vector<std::pair<std::string, bool>>;
std::map<const Engine*, std::unordered_map<std::string, Readings>>& MenuFirsts() {
  static std::map<const Engine*, std::unordered_map<std::string, Readings>> firsts;
  return firsts;
}

class MixedTranslator : public Translator {
 public:
  explicit MixedTranslator(const Ticket& ticket) : Translator(ticket) {
    if (!engine_) return;
    keys_.Read(engine_->schema()->config());
    double_pinyin_ = engine_->schema()->schema_id().find("double_pinyin") != std::string::npos;
    Context* context = engine_->context();
    if (context->get_option(kOption)) MakePinyin();
    // Made when the option is on, so the default (off) costs nothing; never while a key is composed.
    option_ = context->option_update_notifier().connect([this](Context* ctx, const std::string& name) {
      if (name == kOption && ctx->get_option(kOption)) MakePinyin();
    });
    commit_ = context->commit_notifier().connect([this](Context*) {
      pieces_.clear();
      MenuFirsts().erase(engine_);
    });
    // Cancelling a composition and moving the caret changes the reading of the same keys
    // without a commit. Discard previously ranked prefixes when the next composition starts.
    if (engine_->schema()->config()->IsMap("full_pinyin"))
      left_context_ = context->property_update_notifier().connect([this](Context*, const std::string& name) {
        if (name == "cyime_left_context") MenuFirsts().erase(engine_);
      });
  }
  ~MixedTranslator() override {
    Produced().erase(engine_);
    MenuFirsts().erase(engine_);
    option_.disconnect();
    commit_.disconnect();
    left_context_.disconnect();
  }

  an<Translation> Query(const std::string& input, const Segment& segment) override {
    if (!engine_) return nullptr;
    Produced().erase(engine_);
    if (auto candidate = Make(input, segment)) Produced()[engine_] = candidate;
    return nullptr;
  }

 private:
  an<MixedCandidate> Make(const std::string& raw, const Segment& segment) {
    if (!engine_->context()->get_option(kOption) || !pinyin_) return nullptr;
    if (!segment.HasTag("abc")) return nullptr;
    const size_t n = raw.size();
    if (n < 3 || n > kMaxInput) return nullptr;
    for (char c : raw) if (!IsLetter(c) && c != '\'') return nullptr;
    // Keep the spelling used for word search and cached Chinese pieces in
    // step with the main translation. Identical taps and swipes have different readings.
    const auto exact = keys_.merged ? exact_letter::Segment(
        engine_->context()->get_property(exact_letter::kProperty), engine_->context()->input(),
        segment.start, raw) : std::string();
    const auto& input = exact.empty() ? raw : exact;
    const bool separated = input.find('\'') != std::string::npos;
    if (separated && (keys_.merged || input.front() == '\'' || input.back() == '\'' ||
                      input.find("''") != std::string::npos)) return nullptr;
    auto* dict = pinyin_->dict();
    if (!dict || !dict->loaded() || !dict->prism()) return nullptr;
    Lexicon::Get().EnsureLoaded();
    const auto generation = T9NgramModel::Generation();
    if (!model_checked_ || generation != model_generation_) {
      model_ = OpenModel(engine_);
      model_checked_ = true;
      model_generation_ = generation;
    }
    const T9NgramModel* model = model_.get();

    if (separated) return ExplicitPieces(input, segment, model);
    if (!keys_.merged && n >= 5) {
      const auto shift = input.find_last_of("ABCDEFGHIJKLMNOPQRSTUVWXYZ");
      if (shift != std::string::npos && shift && n - shift >= 3 &&
          !Lexicon::Get().Weight(LowerOf(input.substr(shift)))) {
        auto separated_input = input;
        separated_input.insert(shift, 1, '\'');
        if (auto c = ExplicitPieces(separated_input, segment, model, n); c && c->completion()) return c;
      }
    }

    // English words: spans[i] = (end, words) for each word spelt by the keys from i.
    std::vector<std::vector<std::pair<size_t, std::vector<int>>>> spans(n + 1);
    bool any = false;
    for (size_t i = 0; i < n; ++i) FindWords(input, i, model, &spans[i], &any);
    if (!any) return nullptr;

    // Pinyin, from the start, each word's start and each word's end: full[i] = ends e where input[i, e) reads as
    // whole syllables; tail[i]: input[i, n) reads with the last syllable typed in part.
    Prism& prism = *dict->prism();
    std::vector<std::set<size_t>> full(n + 1);
    std::vector<int> tail(n + 1, -1);  // -1 no, 0 whole syllables, 1 last syllable in part
    std::set<size_t> starts{0};
    for (size_t i = 0; i < n; ++i)
      for (const auto& span : spans[i]) starts.insert(span.first);
    std::set<size_t> word_starts;
    for (size_t i = 0; i < n; ++i) if (!spans[i].empty()) word_starts.insert(i);
    starts.insert(word_starts.begin(), word_starts.end());  // for kPinyinWordMerged
    Table* table = dict->primary_table().get();
    for (size_t s : starts) if (s < n) Reach(prism, table, input, s, &full[s], &tail[s]);

    // The sentence: a search from left to right over English words and pinyin pieces (the letters between two words,
    // or before the first, or after the last), at least one of each; a piece never follows a piece. States: position,
    // whether the last part was a piece, whether there was a piece; each keeps the kBeam most likely sentences.
    auto state_of = [](size_t at, bool after_piece, bool has_py) { return at * 4 + (after_piece ? 2 : 0) + (has_py ? 1 : 0); };
    // Which states can still reach the end with a whole sentence (pieces end where a word starts, or at the end).
    std::vector<char> live((n + 1) * 4, 0);
    live[state_of(n, true, true)] = live[state_of(n, false, true)] = 1;
    for (size_t at = n; at-- > 0;) {
      for (int f = 0; f < 4; ++f) {
        const bool after_piece = f & 2, has_py = f & 1;
        bool ok = false;
        for (const auto& span : spans[at]) ok = ok || live[state_of(span.first, false, has_py)];
        if (!ok && !after_piece) {
          for (size_t e : full[at]) {
            if ((e == n && at > 0) || word_starts.count(e)) ok = ok || live[state_of(e, true, true)];
          }
          if (tail[at] == 1 && at > 0) ok = true;
        }
        live[state_of(at, after_piece, has_py)] = ok;
      }
    }
    if (!live[state_of(0, false, false)]) return nullptr;

    struct Entry { std::string text; ChainState chain; double extra; };
    auto rank = [](const Entry& e) { return e.chain.score - e.extra; };
    std::vector<std::vector<Entry>> beams((n + 1) * 4);
    beams[state_of(0, false, false)].push_back({std::string(), ChainState(), 0.0});
    size_t converted = 0;
    auto add = [&](const std::vector<Entry>& from, const std::vector<std::pair<std::string, double>>& options,
                   std::vector<Entry>* to) {
      for (const auto& e : from) {
        for (const auto& option : options) {
          Entry x{e.text + option.first, e.chain, e.extra + option.second};
          if (model) {
            std::vector<Token> tokens;
            Tokenize(model, option.first, &tokens);
            Extend(model, tokens, &x.chain);
          }
          to->push_back(std::move(x));
          if (!model) break;  // no model: the first reading of each part
        }
      }
      std::stable_sort(to->begin(), to->end(), [&](const Entry& x, const Entry& y) { return rank(x) > rank(y); });
      if (to->size() > kBeam) to->resize(kBeam);
    };
    for (size_t at = 0; at < n; ++at) {
      for (int f = 0; f < 4; ++f) {
        const bool after_piece = f & 2, has_py = f & 1;
        const auto& from = beams[state_of(at, after_piece, has_py)];
        if (from.empty()) continue;
        for (const auto& span : spans[at]) {
          const size_t to = state_of(span.first, false, has_py);
          if (!live[to]) continue;
          std::vector<std::pair<std::string, double>> options;
          // Letters that also read as whole syllables (you, men, gen): pinyin is what the keyboard is for.
          const double cost = keys_.merged && full[at].count(span.first) ? kPinyinWordMerged : 0.0;
          for (int w : span.second) options.push_back({WordText(input, at, span.first, Lexicon::Get().word(w)), cost});
          add(from, options, &beams[to]);
        }
        if (after_piece) continue;
        // Converting the pieces is most of the cost: none after a start already far behind the menu's reading of
        // the same letters.
        if (keys_.merged && at > 0 && model && Behind(input.substr(0, at), rank(from.front()), model)) continue;
        std::vector<std::pair<size_t, bool>> ends;  // end, last syllable in part
        for (size_t e : full[at]) {
          if ((e == n && at > 0) || word_starts.count(e)) ends.push_back({e, false});
        }
        if (tail[at] == 1 && at > 0 && !full[at].count(n)) ends.push_back({n, true});
        for (const auto& end : ends) {
          const size_t to = state_of(end.first, true, true);
          if (!live[to]) continue;
          const auto* readings = Convert(input.substr(at, end.first - at), at == 0, segment, &converted);
          if (!readings) continue;
          std::vector<std::pair<std::string, double>> options;
          for (size_t i = 0; i < readings->size(); ++i) {
            const auto& r = (*readings)[i];
            options.push_back({r.first, kReadingRank * i + (end.second ? kPartialTail : r.second ? 0.0 : kInexact)});
          }
          add(from, options, &beams[to]);
        }
      }
    }
    const Entry* top = nullptr;
    for (int f : {2 + 1, 0 + 1}) {
      for (const auto& e : beams[state_of(n, f & 2, true)]) {
        if (!top || rank(e) > rank(*top)) top = &e;
      }
    }
    if (!top) return nullptr;
    const double top_score = model ? rank(*top) : 0.0;
    auto candidate = New<MixedCandidate>(segment.start, segment.start + n, top->text, top_score, tail[0] >= 0,
                                         model != nullptr);
    return candidate;
  }

  // Whether a sentence that has read `prefix` with `score` is kPieceBehindMerged less likely than the menu's first
  // reading of it, when the menu showed one (MenuFirsts).
  bool Behind(const std::string& prefix, double score, const T9NgramModel* model) const {
    const auto firsts = MenuFirsts().find(engine_);
    if (firsts == MenuFirsts().end()) return false;
    const auto menu = firsts->second.find(prefix);
    if (menu == firsts->second.end() || menu->second.empty()) return false;
    return score < MixedTextLogProb(model, menu->second.front().first) - kPieceBehindMerged;
  }

  // A glide already supplies the boundaries. Keep raw offsets (including apostrophes)
  // and translate each Chinese piece once, without expanding every possible split.
  an<MixedCandidate> ExplicitPieces(const std::string& input, const Segment& segment,
                                    const T9NgramModel* model, size_t raw_size = 0) {
    const auto& lex = Lexicon::Get();
    bool chinese = false, english = false, completion = false, explicit_word = false;
    std::string text;
    size_t converted = 0;
    for (size_t start = 0; start < input.size();) {
      size_t end = input.find('\'', start);
      if (end == std::string::npos) end = input.size();
      const auto piece = input.substr(start, end - start);
      int node = 0;
      for (char c : piece) {
        node = lex.nodes()[node].next[Lower(c)-'a'];
        if (node < 0) break;
      }
      const bool caps = piece != LowerOf(piece);
      std::string word;
      if (node >= 0 && piece.size() >= 3) {
        for (int id : lex.nodes()[node].words) {
          const auto& w = lex.word(id);
          if (Admitted(input, start, end, w, model)) {
            word = WordText(input, start, end, w);
            if (word == piece) break;
          }
        }
      }
      if (raw_size && end == input.size() && !word.empty()) return nullptr;
      if (word.empty() && chinese && end == input.size() && piece.size() >= 3) {
        const auto lower = LowerOf(piece);
        const auto saved = personal_.find(lower);
        if (saved != personal_.end()) word = saved->second;
        if (word.empty() && node >= 0 && lex.nodes()[node].words.empty()) {
          // Bounded breadth-first search, preferring the shortest common completion.
          std::vector<int> queue{node};
          int best = -1;
          size_t best_len = kMaxWord + 1;
          for (size_t i = 0; i < queue.size(); ++i) {
            const auto& at = lex.nodes()[queue[i]];
            for (int id : at.words) {
              const auto& w = lex.word(id);
              if (w.text.size() > best_len || (w.weight <= 1 && !caps)) continue;
              if (best < 0 || w.text.size() < best_len || w.weight > lex.word(best).weight) {
                best = id;
                best_len = w.text.size();
              }
            }
            if (best < 0 && queue.size() < 96)
              for (int next : at.next) if (next >= 0 && queue.size() < 96) queue.push_back(next);
          }
          if (best >= 0) word = lex.word(best).text;
        }
        if (!word.empty()) {
          completion = word.size() > piece.size();
          if (caps && word == LowerOf(word)) word.replace(0, piece.size(), piece);
        }
      }
      // A short, ambiguous spelling such as wo/men must still be allowed to read as Chinese.
      if (!caps && !completion && !word.empty()) {
        std::set<size_t> full;
        int tail = -1;
        auto* dict = pinyin_->dict();
        Reach(*dict->prism(), dict->primary_table().get(), piece, 0, &full, &tail);
        if (piece.size() < 4 || (full.count(piece.size()) &&
            !(english && piece.size() >= 6 && lex.Weight(piece) > 1))) word.clear();
      }
      if (!word.empty()) {
        text += word;
        english = true;
        explicit_word |= !completion && (caps || piece.size() >= 5);
      } else {
        const auto* readings = Convert(piece, start == 0, segment, &converted);
        if (!readings || readings->empty()) return nullptr;
        auto reading = readings->begin();
        if (double_pinyin_ && piece.size() % 2 == 0) {
          // Two typed keys per syllable. A completion of a further syllable cannot
          // take a position that belongs to the next explicitly separated piece.
          auto exact = std::find_if(readings->begin(), readings->end(), [&](const auto& r) {
            return std::count_if(r.first.begin(), r.first.end(),
                [](unsigned char c) { return (c & 0xc0) != 0x80; }) * 2 == piece.size();
          });
          if (exact != readings->end()) reading = exact;
        }
        text += reading->first;
        chinese = true;
      }
      start = end + 1;
    }
    if (!english || !chinese) return nullptr;
    return New<MixedCandidate>(segment.start, segment.start + (raw_size ? raw_size : input.size()),
                               text, 0.0, true, false, completion, explicit_word);
  }

  std::unordered_map<std::string, std::string> personal_;
  void MakePinyin() {
    if (pinyin_) return;
    // Read only when enabling the translator, never from the key loop.
    std::ifstream file(Service::instance().deployer().user_data_dir.string() + "/cyime_en_memory.txt");
    std::string word;
    file.seekg(0, std::ios::end);
    if (file.tellg() > 8192) { file.seekg(-8192, std::ios::end); std::getline(file, word); }
    else file.seekg(0);
    for (size_t count = 0; count < 4000 && std::getline(file, word); ++count) {
      if (!word.empty() && word.back() == '\r') word.pop_back();
      if (word.size() < 3 || word.size() > 40 || !std::all_of(word.begin(), word.end(), IsLetter)) continue;
      const auto lower = LowerOf(word);
      for (size_t n = 3; n <= std::min(word.size(), kMaxWord); ++n) personal_[lower.substr(0, n)] = word;
    }
    pinyin_.reset(new QuietScriptTranslator(Ticket(engine_, "translator", "script_translator")));
  }

  // Dictionary words spelt by the typed keys from `at`, best first per span (the model's most likely spelling, then
  // the English list's order).
  void FindWords(const std::string& input, size_t at, const T9NgramModel* model,
                 std::vector<std::pair<size_t, std::vector<int>>>* out, bool* any) const {
    const auto& lexicon = Lexicon::Get();
    const auto& nodes = lexicon.nodes();
    struct Walk { int node; size_t end; };
    std::vector<Walk> walks{{0, at}};
    std::map<size_t, std::vector<int>> found;
    while (!walks.empty()) {
      Walk w = walks.back();
      walks.pop_back();
      const size_t length = w.end - at;
      if (length >= 2) {
        for (int i : nodes[w.node].words) {
          if (Admitted(input, at, w.end, lexicon.word(i), model)) found[w.end].push_back(i);
        }
      }
      if (w.end >= input.size() || length >= kMaxWord) continue;
      const unsigned char key = static_cast<unsigned char>(input[w.end]);
      if (key >= 128) continue;
      for (char c : keys_.letters[key]) {
        const int next = nodes[w.node].next[c - 'a'];
        if (next >= 0) walks.push_back({next, w.end + 1});
      }
    }
    for (auto& f : found) {
      auto& words = f.second;
      if (model) {
        std::stable_sort(words.begin(), words.end(), [&](int x, int y) {
          return Unigram(model, lexicon.word(x).text) > Unigram(model, lexicon.word(y).text);
        });
      }
      if (words.size() > 3) words.resize(3);
      out->push_back({f.first, words});
      *any = true;
    }
  }

  static double Unigram(const T9NgramModel* model, const std::string& text) {
    const int32_t id = EnglishId(model, text);
    return id == T9NgramModel::kUnseen ? UnknownEnglish(model, text) : model->Start(id, false);
  }

  // Which dictionary words count inside Chinese: two letters only for kTwoLetter or capitals typed as such; three
  // letters and more when explicitly capitalized, the model knows the word, it ranks among the top 10000, or it is an
  // acronym or a name with a capital inside. Without the model every listed word counts from three letters.
  bool Admitted(const std::string& input, size_t start, size_t end, const Word& word,
                const T9NgramModel* model) const {
    const size_t length = end - start;
    const bool typed_caps = !keys_.merged && std::all_of(input.begin() + start, input.begin() + end,
                                                         [](char c) { return c >= 'A' && c <= 'Z'; });
    // Merged keys spell several letters per key: two keys spell too many words to count any.
    if (length == 2) return !keys_.merged && (kTwoLetter.count(LowerOf(word.text)) || (typed_caps && word.caps));
    if (typed_caps) return true;
    if (!model) return true;
    // A single Shift also signals an English dictionary word (wodeGit). On merged layouts an uppercase
    // code can be a group of letters, and carries no such intent. Don't split across another capital.
    if (!keys_.merged && input[start] >= 'A' && input[start] <= 'Z' &&
        std::all_of(input.begin() + start + 1, input.begin() + end, [](char c) { return c >= 'a' && c <= 'z'; }))
      return true;
    // A capital inside the word (WeChat, iPhone, GitHub): a name the list holds on purpose.
    const bool inner_caps = std::any_of(word.text.begin() + 1, word.text.end(), [](char c) { return c >= 'A' && c <= 'Z'; });
    return word.weight > 1 || word.caps || inner_caps || EnglishId(model, word.text) != T9NgramModel::kUnseen;
  }

  // The word as written in the dictionary, or as typed when typed with capitals (DNA typed DNA).
  std::string WordText(const std::string& input, size_t start, size_t end, const Word& word) const {
    if (keys_.merged) return word.text;
    const std::string typed = input.substr(start, end - start);
    const bool has_caps = std::any_of(typed.begin(), typed.end(), [](char c) { return c >= 'A' && c <= 'Z'; });
    if (has_caps && LowerOf(word.text) == LowerOf(typed) && word.text == LowerOf(word.text)) return typed;
    return word.text;
  }

  // Up to kPieceReadings whole readings of a piece, from the main translator's settings, each with whether the
  // letters spell it in full (no correction, fuzzy spelling, abbreviation or completion); cached until a commit. The
  // piece the input starts with (`lead`) reads as the menu read it when it was all that was typed (MenuFirsts).
  const Readings* Convert(const std::string& piece, bool lead, const Segment& segment, size_t* converted) {
    if (lead) {
      const auto firsts = MenuFirsts().find(engine_);
      if (firsts != MenuFirsts().end()) {
        const auto menu = firsts->second.find(piece);
        if (menu != firsts->second.end()) return &menu->second;
      }
    }
    auto known = pieces_.find(piece);
    if (known != pieces_.end()) return known->second.empty() ? nullptr : &known->second;
    if (*converted >= kMaxNewPieces) return nullptr;
    ++*converted;
    if (pieces_.size() >= 256) pieces_.clear();
    auto& readings = pieces_[piece];
    Segment seg(0, piece.size());
    seg.tags = segment.tags;
    // CyLM keeps the menu's own input (it has one session, and a piece would replace that input's decode).
    struct CylmOff {
      CylmOff() { T9CylmSuspend(true); }
      ~CylmOff() { T9CylmSuspend(false); }
    } cylm_off;
    auto translation = pinyin_->Query(piece, seg);
    for (int seen = 0; translation && !translation->exhausted() && seen < 12 && readings.size() < kPieceReadings;
         ++seen, translation->Next()) {
      auto c = translation->Peek();
      if (!c || c->start() != 0 || c->end() != piece.size()) continue;
      const std::string text = c->text();
      if (text.empty() || std::any_of(text.begin(), text.end(), [](char ch) { return IsLetter(ch); })) continue;
      if (std::any_of(readings.begin(), readings.end(), [&](const auto& r) { return r.first == text; })) continue;
      auto phrase = As<Phrase>(Candidate::GetGenuineCandidate(c));
      readings.push_back({text, phrase && phrase->spelt_in_full()});
    }
    return readings.empty() ? nullptr : &readings;
  }

  // Whether the typed keys are not the syllable's own letters: rime-ice's 自动纠错 spellings (qui for qiu, hzi for
  // zhi), neighbouring-key spellings (sy for su), shortened ones (co for cong or cou, zhon for zhong) and old or
  // loose ones (jv for ju), which the schema derives as normal spellings. Keys that stand for the syllable's letters
  // (14-key and merged keys) do not count; nor do double pinyin codes, which never are the letters.
  bool Altered(const std::string& typed, const std::string& syllable) const {
    if (double_pinyin_) return false;
    if (typed.size() != syllable.size()) return true;
    for (size_t k = 0; k < typed.size(); ++k) {
      const unsigned char key = static_cast<unsigned char>(typed[k]);
      if (key >= 128 || keys_.letters[key].find(syllable[k]) == std::string::npos) return true;
    }
    return false;
  }

  // Where input[s..] reads as whole syllables (normal or fuzzy spellings, no corrections or altered letters), and
  // whether it reads to the end with the last syllable typed in part (an abbreviation or the start of a longer
  // spelling).
  void Reach(Prism& prism, Table* table, const std::string& input, size_t s, std::set<size_t>* full, int* tail) const {
    const size_t n = input.size();
    std::vector<char> reached(n + 1, 0);
    reached[s] = 1;
    std::vector<Prism::Match> matches;
    for (size_t i = s; i < n; ++i) {
      if (!reached[i]) continue;
      matches.clear();
      prism.CommonPrefixSearch(std::string_view(input).substr(i), &matches);
      bool partial_end = false;
      for (const auto& m : matches) {
        const size_t e = i + m.length;
        bool whole = false, any = false;
        for (auto a = prism.QuerySpelling(m.value); !a.exhausted(); a.Next()) {
          const auto p = a.properties();
          if (p.is_correction) continue;
          any = true;
          if (p.type > kFuzzySpelling) continue;
          if (table && p.type == kNormalSpelling &&
              Altered(input.substr(i, m.length), table->GetSyllableById(a.syllable_id())))
            continue;
          whole = true;
        }
        if (whole && !reached[e]) reached[e] = 1;
        if (!whole && any && e == n) partial_end = true;
      }
      if (!partial_end && i < n) {
        vector<Prism::Match> longer;
        prism.ExpandSearch(std::string_view(input).substr(i), &longer, 1);
        if (!longer.empty()) partial_end = true;
      }
      if (partial_end && *tail < 0) *tail = 1;
    }
    for (size_t e = s + 1; e <= n; ++e) if (reached[e]) full->insert(e);
    if (reached[n]) *tail = 0;
  }

  KeyMap keys_;
  bool double_pinyin_ = false;
  the<QuietScriptTranslator> pinyin_;
  an<const T9NgramModel> model_;
  bool model_checked_ = false;
  unsigned model_generation_ = 0;
  std::unordered_map<std::string, std::vector<std::pair<std::string, bool>>> pieces_;
  connection option_, commit_, left_context_;
};

// ---- The order ----

// Weighs the mixed sentence against the menu's first candidate (cyime_mixed_order, after cyime_candidate_policy).
// When the typed letters read as whole syllables (the last one perhaps still being typed) and the first candidate is
// no corrected or fuzzy reading of them, it is what was typed if pinyin was meant: the mixed sentence leads only when
// the model finds it kFullLead more likely, follows it when within kFullKeep, and is left out otherwise (danshi:
// 但是, never 大拿hi; women…: 我们, not women). Otherwise the first candidate is a corrected or abbreviated reading
// (meeting read as 么应该, owner as 我女儿), which the model cannot tell from what was typed: the mixed sentence leads
// unless it is kOtherKeep less likely, then follows unless it is kOtherDrop less likely. Without the model it leads
// only in the second case.
constexpr double kFullLead = 3.0;
constexpr double kFullKeep = 3.0;
constexpr double kOtherKeep = 12.0;
// Merged keys: the first candidate is corrected far more often (neighbouring keys), and one more English word fits
// the same keys (17 keys, a sentence typed with a slip: 会sir啊 took the place of the corrected reading).
constexpr double kOtherKeepMerged = 8.0;
constexpr double kOtherDrop = 20.0;

// An ordinary keyboard's Shift can explicitly spell an English word in the middle of Chinese.
// Only promote a mixed candidate over an engine-built sentence that lost the typed word.
bool LostTypedEnglish(std::string_view raw, std::string_view mixed, std::string_view first) {
  constexpr std::string_view upper = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
  if (raw.find_first_of(upper) == std::string_view::npos) return false;
  for (size_t i = 0; i < mixed.size();) {
    if (!IsLetter(mixed[i])) {
      ++i;
      continue;
    }
    size_t end = i + 1;
    while (end < mixed.size() && IsLetter(mixed[end])) ++end;
    auto word = mixed.substr(i, end - i);
    if (word.size() >= 2 && word.find_first_of(upper) != std::string_view::npos &&
        raw.find(word) != std::string_view::npos && first.find(word) == std::string_view::npos) return true;
    i = end;
  }
  return false;
}

class MixedOrder : public Filter {
 public:
  explicit MixedOrder(const Ticket& ticket) : Filter(ticket) {
    KeyMap keys;
    if (engine_) keys.Read(engine_->schema()->config());
    keys_merged_ = keys.merged;
  }

  an<Translation> Apply(an<Translation> translation, CandidateList*) override {
    if (!translation || !engine_->context()->get_option(kOption)) return translation;
    const auto& composition = engine_->context()->composition();
    if (composition.empty()) return translation;
    // The first kPieceReadings candidates, remembered for the inputs typed after this one; the mixed sentence goes
    // among them.
    std::vector<an<Candidate>> head;
    while (head.size() < kPieceReadings && !translation->exhausted()) {
      head.push_back(translation->Peek());
      translation->Next();
    }
    Remember(head, composition.back());
    const auto produced = Produced().find(engine_);
    if (produced == Produced().end() || !produced->second) return Rejoin(head, translation);
    const an<MixedCandidate> mixed = produced->second;
    if (composition.back().start != mixed->start() || composition.back().end != mixed->end())
      return Rejoin(head, translation);
    an<Candidate> first = head.empty() ? nullptr : head.front();
    const bool covers = first && first->start() == mixed->start() && first->end() == mixed->end();
    // Whether the first candidate is what was typed, if pinyin was meant: the letters read as whole syllables (the
    // last one perhaps still being typed) and it is no corrected or fuzzy reading (women…s: 我们没带钥匙 stays first).
    auto genuine = first ? Candidate::GetGenuineCandidate(first) : nullptr;
    auto phrase = As<Phrase>(genuine);
    const bool corrected = genuine && (genuine->type() == "cyime_omission" || genuine->type() == "cyime_spelling_edit" ||
                                       (phrase && (phrase->correction_marks().find('=') != std::string::npos ||
                                                   phrase->fuzzy_spelling())));
    const bool spelt = mixed->typed_full() && !corrected;
    double gap = 0;
    int place;  // 0 first, 1 second, -1 left out
    if (!covers) {
      place = 0;
    } else if (first->text() == mixed->text()) {
      place = -1;
    } else if (std::any_of(first->text().begin(), first->text().end(), [](char ch) { return IsLetter(ch); })) {
      // Keep existing English dictionary words and user phrases ahead. A sentence assembled from smaller
      // pieces may contain just D from woDebug; let the candidate that preserves Debug precede it.
      const std::string_view input = engine_->context()->input();
      place = 1;
      if (!keys_merged_ && genuine && genuine->type() == "sentence" && mixed->end() <= input.size()) {
        auto raw = input.substr(mixed->start(), mixed->end() - mixed->start());
        if (LostTypedEnglish(raw, mixed->text(), first->text())) place = 0;
      }
    } else {
      const auto generation = T9NgramModel::Generation();
      if (!model_checked_ || generation != model_generation_) {
        model_ = OpenModel(engine_);
        model_checked_ = true;
        model_generation_ = generation;
      }
      if (!model_ || !mixed->scored()) {
        place = spelt ? 1 : 0;
      } else {
        gap = mixed->score() - MixedTextLogProb(model_.get(), first->text());
        if (spelt) place = gap > kFullLead ? 0 : gap > -kFullKeep ? 1 : -1;
        else place = gap > -(keys_merged_ ? kOtherKeepMerged : kOtherKeep) ? 0 : gap > -kOtherDrop ? 1 : -1;
      }
    }
    if (mixed->completion() && first && place == 0) place = 1;
    if (!mixed->completion() && mixed->explicit_word() && genuine && genuine->type() == "sentence" &&
        first->text() != mixed->text()) place = 0;
    if (place >= 0) head.insert(head.begin() + std::min<size_t>(place, head.size()), mixed);
    return Rejoin(head, translation);
  }

 private:
  // The menu's first candidates for the input typed so far that read all of it in Chinese (MenuFirsts).
  void Remember(const std::vector<an<Candidate>>& head, const Segment& segment) {
    const std::string& input = engine_->context()->input();
    if (segment.end > input.size() || segment.end <= segment.start) return;
    Readings readings;
    for (const auto& c : head) {
      if (c->start() != segment.start || c->end() != segment.end) continue;
      const std::string& text = c->text();
      if (text.empty() || std::any_of(text.begin(), text.end(), [](char ch) { return static_cast<unsigned char>(ch) < 0x80; }))
        continue;
      auto phrase = As<Phrase>(Candidate::GetGenuineCandidate(c));
      readings.push_back({text, phrase && phrase->spelt_in_full()});
    }
    if (readings.empty()) return;
    auto& firsts = MenuFirsts()[engine_];
    if (firsts.size() >= 256) firsts.clear();
    const auto exact = keys_merged_ ? engine_->context()->get_property(exact_letter::kProperty) : std::string();
    firsts[std::string(exact_letter::Lookup(exact, input).substr(segment.start, segment.end - segment.start))] =
        std::move(readings);
  }

  static an<Translation> Rejoin(const std::vector<an<Candidate>>& head, an<Translation> rest) {
    auto front = New<FifoTranslation>();
    for (const auto& c : head) front->Append(c);
    if (rest->exhausted()) return front;
    return front + rest;
  }

  bool keys_merged_ = false;
  an<const T9NgramModel> model_;
  bool model_checked_ = false;
  unsigned model_generation_ = 0;
};

}  // namespace


double MixedTextLogProb(const T9NgramModel* model, const std::string& text) {
  std::vector<Token> tokens;
  Tokenize(model, text, &tokens);
  ChainState state;
  Extend(model, tokens, &state);
  return state.score;
}

void RegisterMixedInput() {
  auto& r = Registry::instance();
  r.Register("cyime_mixed_input", new Component<MixedTranslator>());
  r.Register("cyime_mixed_order", new Component<MixedOrder>());
}

}  // namespace cyime
