// 中英混输 (Rime option cyime_mixed_input, default off): English words typed in the middle of Chinese pinyin, on every
// letter layout that has the option (full pinyin and double pinyin on 26 keys, both 14-key layouts, the keyboard's
// own merged-key layouts). zhegefeaturemingtianreviewyixia -> 这个feature明天review一下.
//
// cyime_mixed_input (translator) cuts the input into pinyin pieces and English words, converts each piece with a
// second copy of the main translator (no user dictionary, no CyLM), and lets the word model (t9/ngram_model, which
// knows the common English words) choose the pieces' readings and the English words over the whole sentence. It
// hands that sentence to cyime_mixed_order (filter, right after cyime_candidate_policy, so the candidate rules order
// the menu as if it were not there), which weighs it against the menu's first candidate with the same model: when
// the typed letters read as pinyin (danshi, women, meeting typed as me'e'ting) and the first candidate is no corrected
// reading of them, the pinyin reading keeps first place unless the mixed sentence is clearly more likely; otherwise
// (feature, review) the first candidate is a corrected or abbreviated reading and the mixed sentence goes first unless
// clearly less likely.
#ifndef CYIME_MIXED_INPUT_H_
#define CYIME_MIXED_INPUT_H_

#include <string>

class T9NgramModel;

namespace cyime {

// ln P(text) under the word model from the start of an input (not a sentence start): Chinese runs split into model
// words as T9NgramModel::Decompose does, each run of Latin letters one word (looked up as written, then lower case,
// capitalized, upper case); an English word the model lacks is priced by its rank in the English word list.
double MixedTextLogProb(const T9NgramModel* model, const std::string& text);

void RegisterMixedInput();

}  // namespace cyime

#endif  // CYIME_MIXED_INPUT_H_
