// SPDX-License-Identifier: GPL-3.0-only
//
// 扩展词库（第 3 阶段）：导入其它输入法导出的词库、保存为本地 Rime 词表、
// 勾选/移除/应用；以及导出 Rime 用户词库（我学到的词）。
//
// 解析规则从 Android 的 TxtCellDictionary / ScelDictionary /
// DictionaryImportFormats / JsonCellDictionary 移植成 Linux 需要的子集：
//   - 文本：词 拼音 / 拼音 词 / 词<TAB>拼音<TAB>权重 / Gboard dictionary.txt
//   - Rime .dict.yaml（按 ... 头后的正文，读 columns: text/code/weight）
//   - CyIME JSON（format: cyime.dictionary.v1）
//   - 搜狗 SCEL 二进制
//   - 微软拼音 .dctx（去掉声调数字）
//   - Gboard 导出的 zip（取 dictionary.txt 或第一个 .txt）

#include "wordbook.h"

#include <glib.h>
#include <glib/gstdio.h>
#include <zlib.h>

#include <leveldb/c.h>
#include <nlohmann/json.hpp>
#include <rime/dict/user_db.h>

#include <algorithm>
#include <cctype>
#include <charconv>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <map>
#include <optional>
#include <set>
#include <stdexcept>
#include <string>
#include <unordered_set>
#include <utility>
#include <vector>
#include <filesystem>

namespace wordbook {
namespace {

// ── 文件工具 ───────────────────────────────────────────────────────────────

std::string trim_copy(const std::string &value)
{
    const auto begin = value.find_first_not_of(" \t\r\n");
    if (begin == std::string::npos) {
        return {};
    }
    const auto end = value.find_last_not_of(" \t\r\n");
    return value.substr(begin, end - begin + 1);
}

bool read_file(const std::string &path, std::string *out)
{
    gchar *contents = nullptr;
    gsize length = 0;
    GError *error = nullptr;
    if (!g_file_get_contents(path.c_str(), &contents, &length, &error)) {
        if (error != nullptr) {
            g_error_free(error);
        }
        return false;
    }
    out->assign(contents, length);
    g_free(contents);
    return true;
}

bool write_file(const std::string &path, const std::string &contents)
{
    const auto slash = path.find_last_of('/');
    if (slash != std::string::npos && slash > 0) {
        g_mkdir_with_parents(path.substr(0, slash).c_str(), 0700);
    }
    return g_file_set_contents(path.c_str(), contents.data(),
                               static_cast<gssize>(contents.size()), nullptr) != FALSE;
}

bool dir_exists(const std::string &path)
{
    return g_file_test(path.c_str(), G_FILE_TEST_IS_DIR) != FALSE;
}

bool ends_with_ci(const std::string &value, const std::string &suffix)
{
    if (value.size() < suffix.size()) {
        return false;
    }
    for (size_t i = 0; i < suffix.size(); ++i) {
        if (std::tolower(static_cast<unsigned char>(value[value.size() - suffix.size() + i])) !=
            std::tolower(static_cast<unsigned char>(suffix[i]))) {
            return false;
        }
    }
    return true;
}

std::vector<std::string> split_lines(const std::string &text)
{
    std::vector<std::string> lines;
    size_t start = 0;
    while (start <= text.size()) {
        const size_t at = text.find('\n', start);
        std::string line = at == std::string::npos ? text.substr(start)
                                                    : text.substr(start, at - start);
        if (!line.empty() && line.back() == '\r') {
            line.pop_back();
        }
        if (at == std::string::npos) {
            if (!line.empty()) {
                lines.push_back(line);
            }
            break;
        }
        lines.push_back(std::move(line));
        start = at + 1;
    }
    return lines;
}

std::vector<std::string> split_by(const std::string &value, char separator)
{
    std::vector<std::string> out;
    size_t start = 0;
    while (start <= value.size()) {
        const size_t at = value.find(separator, start);
        out.push_back(at == std::string::npos ? value.substr(start)
                                               : value.substr(start, at - start));
        if (at == std::string::npos) {
            break;
        }
        start = at + 1;
    }
    return out;
}

std::vector<std::string> split_whitespace(const std::string &value)
{
    std::vector<std::string> out;
    size_t i = 0;
    while (i < value.size()) {
        while (i < value.size() && std::isspace(static_cast<unsigned char>(value[i]))) {
            ++i;
        }
        const size_t start = i;
        while (i < value.size() && !std::isspace(static_cast<unsigned char>(value[i]))) {
            ++i;
        }
        if (i > start) {
            out.push_back(value.substr(start, i - start));
        }
    }
    return out;
}

std::string data_root()
{
    return std::string(g_get_user_data_dir()) + "/cyime-linux";
}

std::string imports_dir()
{
    return data_root() + "/dictionaries";
}

std::string import_state_path()
{
    return data_root() + "/dictionaries.json";
}

std::string file_stem(const std::string &path)
{
    const auto slash = path.find_last_of('/');
    std::string name = slash == std::string::npos ? path : path.substr(slash + 1);
    for (const char *suffix : {".dict.yaml", ".yaml", ".json", ".scel", ".dctx", ".zip", ".txt"}) {
        if (ends_with_ci(name, suffix)) {
            name = name.substr(0, name.size() - std::strlen(suffix));
            break;
        }
    }
    name = trim_copy(name);
    if (name.empty()) {
        name = "本地词库";
    }
    return name;
}

// ── 小工具：汉字 / UTF-8 / 拼音音节 ───────────────────────────────────────

bool is_han(gunichar cp)
{
    return (cp >= 0x3400 && cp <= 0x4DBF) || (cp >= 0x4E00 && cp <= 0x9FFF) ||
           (cp >= 0xF900 && cp <= 0xFAFF) || (cp >= 0x20000 && cp <= 0x2A6DF) ||
           (cp >= 0x2A700 && cp <= 0x2B73F) || (cp >= 0x2B740 && cp <= 0x2B81F) ||
           (cp >= 0x2B820 && cp <= 0x2CEAF) || (cp >= 0x2CEB0 && cp <= 0x2EBEF) ||
           (cp >= 0x30000 && cp <= 0x3134F);
}

bool contains_han(const std::string &text)
{
    const gchar *p = text.c_str();
    while (*p != '\0') {
        const gunichar cp = g_utf8_get_char(p);
        if (is_han(cp)) {
            return true;
        }
        p = g_utf8_next_char(p);
    }
    return false;
}

const std::unordered_set<std::string> &pinyin_syllables()
{
    static const std::unordered_set<std::string> set = [] {
        static const char *text =
            "a ai an ang ao ba bai ban bang bao bei ben beng bi bian biao bie bin bing bo bu "
            "ca cai can cang cao ce cen ceng cha chai chan chang chao che chen cheng chi chong "
            "chou chu chua chuai chuan chuang chui chun chuo ci cong cou cu cuan cui cun cuo "
            "da dai dan dang dao de dei den deng di dia dian diao die ding diu dong dou du duan "
            "dui dun duo e ei en eng er fa fan fang fei fen feng fiao fo fou fu ga gai gan gang "
            "gao ge gei gen geng gong gou gu gua guai guan guang gui gun guo ha hai han hang "
            "hao he hei hen heng hong hou hu hua huai huan huang hui hun huo ji jia jian jiang "
            "jiao jie jin jing jiong jiu ju juan jue jun ka kai kan kang kao ke kei ken keng "
            "kong kou ku kua kuai kuan kuang kui kun kuo la lai lan lang lao le lei leng li lia "
            "lian liang liao lie lin ling liu lo long lou lu luan lue lun luo lv ma mai man "
            "mang mao me mei men meng mi mian miao mie min ming miu mo mou mu na nai nan nang "
            "nao ne nei nen neng ni nian niang niao nie nin ning niu nong nou nu nuan nue nun "
            "nuo nv o ou pa pai pan pang pao pei pen peng pi pian piao pie pin ping po pou pu "
            "qi qia qian qiang qiao qie qin qing qiong qiu qu quan que qun ran rang rao re "
            "ren reng ri rong rou ru rua ruan rui run ruo sa sai san sang sao se sen seng sha "
            "shai shan shang shao she shei shen sheng shi shou shu shua shuai shuan shuang "
            "shui shun shuo si song sou su suan sui sun suo ta tai tan tang tao te tei teng "
            "ti tian tiao tie ting tong tou tu tuan tui tun tuo wa wai wan wang wei wen weng "
            "wo wu xi xia xian xiang xiao xie xin xing xiong xiu xu xuan xue xun ya yan yang "
            "yao ye yi yin ying yo yong you yu yuan yue yun za zai zan zang zao ze zei zen "
            "zeng zha zhai zhan zhang zhao zhe zhei zhen zheng zhi zhong zhou zhu zhua zhuai "
            "zhuan zhuang zhui zhun zhuo zi zong zou zu zuan zui zun zuo";
        std::unordered_set<std::string> result;
        for (const auto &token : split_whitespace(text)) {
            result.insert(token);
        }
        // Rime 使用 lve/nve 的写法；两个写法都认，输出时统一成 lve/nve。
        result.insert("lve");
        result.insert("nve");
        return result;
    }();
    return set;
}

std::vector<std::string> segment_any(const std::string &letters)
{
    const int n = static_cast<int>(letters.size());
    std::vector<int> prev(n + 1, -1);
    prev[0] = 0;
    for (int pos = 0; pos < n; ++pos) {
        if (prev[pos] < 0) {
            continue;
        }
        for (int len = 1; len <= 6 && pos + len <= n; ++len) {
            const std::string piece = letters.substr(pos, len);
            if (pinyin_syllables().count(piece) == 0 || prev[pos + len] >= 0) {
                continue;
            }
            prev[pos + len] = pos;
        }
    }
    if (prev[n] < 0) {
        return {};
    }
    std::vector<std::string> out;
    int at = n;
    while (at > 0) {
        const int start = prev[at];
        out.push_back(letters.substr(start, at - start));
        at = start;
    }
    std::reverse(out.begin(), out.end());
    return out;
}

std::vector<std::string> segment_expected(const std::string &letters, int expected)
{
    const int n = static_cast<int>(letters.size());
    if (expected <= 0 || expected > 100 || n <= 0) {
        return {};
    }
    std::vector<std::vector<int>> prev(n + 1, std::vector<int>(expected + 1, -1));
    prev[0][0] = -2;
    for (int pos = 0; pos < n; ++pos) {
        for (int count = 0; count < expected; ++count) {
            if (prev[pos][count] == -1) {
                continue;
            }
            for (int len = 1; len <= 6 && pos + len <= n; ++len) {
                const std::string piece = letters.substr(pos, len);
                if (pinyin_syllables().count(piece) == 0) {
                    continue;
                }
                if (prev[pos + len][count + 1] == -1) {
                    prev[pos + len][count + 1] = pos;
                }
            }
        }
    }
    if (prev[n][expected] == -1) {
        return {};
    }
    std::vector<int> ends;
    int pos = n;
    for (int count = expected; count > 0; --count) {
        ends.push_back(pos);
        pos = prev[pos][count];
        if (pos < 0) {
            return {};
        }
    }
    std::reverse(ends.begin(), ends.end());
    std::vector<std::string> out;
    int start = 0;
    for (int end : ends) {
        out.push_back(letters.substr(start, end - start));
        start = end;
    }
    return out;
}

std::string normalize_syllable(std::string piece)
{
    if (piece == "lue") {
        piece = "lve";
    } else if (piece == "nue") {
        piece = "nve";
    }
    return piece;
}

// 把「拼音」字段规范成 Rime 需要的「音节 空格 音节」：支持拼音里带空格、
// 撇号、竖线、声调数字，或者整串连写（nihao → ni hao），音节数必须和字数一致。
bool normalize_pinyin_code(const std::string &raw, int word_chars, std::string *out)
{
    std::string value = trim_copy(raw);
    if (value.empty()) {
        return false;
    }
    for (char &c : value) {
        c = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));
    }
    // ü 有 UTF-8 的两种写法（小写/大写已在上面转小写：ü = C3 BC）。
    for (const char *needle : {"ü", "Ü"}) {
        const std::string n(needle);
        size_t at = 0;
        while ((at = value.find(n, at)) != std::string::npos) {
            value.replace(at, n.size(), "v");
            ++at;
        }
    }
    // u: 也是 ü 的另一种写法。
    size_t colon = 0;
    while ((colon = value.find("u:", colon)) != std::string::npos) {
        value.replace(colon, 2, "v");
        ++colon;
    }
    std::string letters_only;
    std::vector<std::string> chunks;
    std::string current;
    for (unsigned char c : value) {
        if (c >= '0' && c <= '9') {
            continue;  // 声调数字
        }
        if ((c >= 'a' && c <= 'z') || c == 'v') {
            current.push_back(static_cast<char>(c));
            letters_only.push_back(static_cast<char>(c));
        } else if (c == '\'' || c == ' ' || c == '|' || c == ',' || c == '_') {
            if (!current.empty()) {
                chunks.push_back(current);
                current.clear();
            }
        } else {
            return false;  // 奇怪的字符（声调符号等）：跳过这一行
        }
    }
    if (!current.empty()) {
        chunks.push_back(current);
    }
    if (chunks.empty() || letters_only.empty()) {
        return false;
    }

    auto finish = [&](const std::vector<std::string> &syllables) {
        if (static_cast<int>(syllables.size()) != word_chars) {
            return false;
        }
        std::string joined;
        for (const auto &syllable : syllables) {
            if (!joined.empty()) {
                joined += ' ';
            }
            joined += normalize_syllable(syllable);
        }
        *out = joined;
        return true;
    };

    if (chunks.size() > 1) {
        std::vector<std::string> syllables;
        bool ok = true;
        for (const auto &chunk : chunks) {
            if (pinyin_syllables().count(chunk) != 0) {
                syllables.push_back(chunk);
                continue;
            }
            const auto segmented = segment_any(chunk);
            if (segmented.empty()) {
                ok = false;
                break;
            }
            syllables.insert(syllables.end(), segmented.begin(), segmented.end());
        }
        if (ok && finish(syllables)) {
            return true;
        }
    }
    const auto expected = segment_expected(letters_only, word_chars);
    if (!expected.empty() && finish(expected)) {
        return true;
    }
    return false;
}

int parse_weight(const std::string &raw, int fallback = 100)
{
    const std::string text = trim_copy(raw);
    if (text.empty()) {
        return fallback;
    }
    std::string number;
    const size_t commits = text.find("c=");
    if (commits != std::string::npos) {
        number = trim_copy(text.substr(commits + 2));
        const size_t space = number.find_first_of(" \t");
        if (space != std::string::npos) {
            number = number.substr(0, space);
        }
    } else {
        number = text;
        if (number.back() == '%') {
            return fallback;
        }
    }
    char *end = nullptr;
    const double value = std::strtod(number.c_str(), &end);
    if (end == number.c_str() || *end != '\0' || !std::isfinite(value)) {
        return fallback;
    }
    long long rounded = static_cast<long long>(std::llround(value));
    if (rounded < 0) {
        rounded = 0;
    }
    if (rounded > 2000000000LL) {
        rounded = 2000000000LL;
    }
    return static_cast<int>(rounded);
}

// ── 文本行解析 ────────────────────────────────────────────────────────────

struct DictRow {
    std::string word;
    std::string code;
    int weight = 100;
};

struct ParsedDict {
    std::string name;
    std::vector<DictRow> entries;
    int skipped = 0;
};

bool parse_text_line(const std::string &raw, DictRow *out)
{
    const std::string line = trim_copy(raw);
    if (line.empty() || line[0] == '#') {
        return false;
    }
    std::string word;
    std::string code_raw;
    std::string weight_raw;

    if (line.find('\t') != std::string::npos) {
        std::vector<std::string> fields = split_by(line, '\t');
        for (auto &field : fields) {
            field = trim_copy(field);
        }
        int word_index = -1;
        for (int i = 0; i < static_cast<int>(fields.size()); ++i) {
            if (contains_han(fields[i])) {
                word_index = i;
                break;
            }
        }
        if (word_index < 0) {
            return false;
        }
        word = fields[word_index];
        if (word_index == 0) {
            if (fields.size() < 2) {
                return false;
            }
            code_raw = fields[1];
        } else if (word_index == 1) {
            code_raw = fields[0];
        } else {
            return false;
        }
        if (fields.size() > 2) {
            weight_raw = fields[2];
        }
    } else {
        std::string normalized = line;
        std::replace(normalized.begin(), normalized.end(), ',', ' ');
        const std::vector<std::string> tokens = split_whitespace(normalized);
        int word_index = -1;
        for (int i = 0; i < static_cast<int>(tokens.size()); ++i) {
            if (contains_han(tokens[i])) {
                word_index = i;
                break;
            }
        }
        if (word_index < 0) {
            return false;
        }
        word = tokens[word_index];
        const size_t paren = word.find('(');
        if (paren != std::string::npos) {
            const size_t close = word.rfind(')');
            if (close != std::string::npos && close > paren) {
                code_raw = word.substr(paren + 1, close - paren - 1);
                for (char &c : code_raw) {
                    if (c == '|') {
                        c = ' ';
                    }
                }
                word = word.substr(0, paren);
            }
        }
        auto is_digits = [](const std::string &t) {
            return !t.empty() &&
                   t.find_first_not_of("0123456789") == std::string::npos;
        };
        if (code_raw.empty()) {
            if (word_index == 0) {
                for (size_t j = 1; j < tokens.size(); ++j) {
                    if (is_digits(tokens[j])) {
                        weight_raw = tokens[j];
                        break;
                    }
                    if (contains_han(tokens[j])) {
                        break;
                    }
                    if (!code_raw.empty()) {
                        code_raw += ' ';
                    }
                    code_raw += tokens[j];
                }
            } else {
                for (int j = 0; j < word_index; ++j) {
                    if (contains_han(tokens[j])) {
                        break;
                    }
                    if (!code_raw.empty()) {
                        code_raw += ' ';
                    }
                    code_raw += tokens[j];
                }
                for (size_t j = word_index + 1; j < tokens.size(); ++j) {
                    if (is_digits(tokens[j])) {
                        weight_raw = tokens[j];
                        break;
                    }
                }
            }
        } else {
            for (size_t j = word_index + 1; j < tokens.size(); ++j) {
                if (is_digits(tokens[j])) {
                    weight_raw = tokens[j];
                    break;
                }
            }
        }
    }

    word = trim_copy(word);
    if (word.empty() || !contains_han(word) || word.size() > 1024 ||
        word.find_first_of("\t\r\n") != std::string::npos) {
        return false;
    }
    const int word_chars = g_utf8_strlen(word.c_str(), -1);
    if (word_chars <= 0 || word_chars > 100) {
        return false;
    }
    std::string code;
    if (!normalize_pinyin_code(code_raw, word_chars, &code)) {
        return false;
    }
    out->word = word;
    out->code = code;
    out->weight = parse_weight(weight_raw);
    return true;
}

ParsedDict parse_plain_text(const std::string &text)
{
    ParsedDict parsed;
    std::set<std::pair<std::string, std::string>> seen;
    for (const auto &line : split_lines(text)) {
        const std::string trimmed = trim_copy(line);
        if (trimmed.empty() || trimmed[0] == '#') {
            continue;
        }
        DictRow row;
        if (!parse_text_line(line, &row)) {
            ++parsed.skipped;
            continue;
        }
        if (seen.insert({row.word, row.code}).second) {
            parsed.entries.push_back(std::move(row));
        }
    }
    return parsed;
}

bool has_rime_header(const std::string &text)
{
    const auto lines = split_lines(text);
    for (size_t i = 1; i < lines.size(); ++i) {
        if (trim_copy(lines[i]) == "...") {
            return true;
        }
    }
    return false;
}

struct RimeColumns {
    int text = 0;
    int code = 1;
    int weight = 2;
};

RimeColumns rime_columns(const std::vector<std::string> &header)
{
    std::vector<std::string> names;
    for (size_t i = 0; i < header.size(); ++i) {
        std::string line = trim_copy(header[i].substr(0, header[i].find('#')));
        if (line.compare(0, 8, "columns:") != 0) {
            continue;
        }
        std::string inline_value = trim_copy(line.substr(8));
        if (!inline_value.empty() && inline_value[0] == '[') {
            const size_t close = inline_value.rfind(']');
            if (close != std::string::npos) {
                inline_value = inline_value.substr(0, close + 1);
            }
            for (auto &part : split_by(inline_value.substr(1, inline_value.size() - 2), ',')) {
                part = trim_copy(part);
                if (part.size() >= 2 &&
                    ((part.front() == '"' && part.back() == '"') ||
                     (part.front() == '\'' && part.back() == '\''))) {
                    part = part.substr(1, part.size() - 2);
                }
                names.push_back(part);
            }
        } else {
            for (size_t j = i + 1; j < header.size(); ++j) {
                std::string next = trim_copy(header[j].substr(0, header[j].find('#')));
                if (next.empty()) {
                    continue;
                }
                if (next[0] != '-') {
                    break;
                }
                std::string name = trim_copy(next.substr(1));
                if (name.size() >= 2 &&
                    ((name.front() == '"' && name.back() == '"') ||
                     (name.front() == '\'' && name.back() == '\''))) {
                    name = name.substr(1, name.size() - 2);
                }
                names.push_back(name);
            }
        }
        break;
    }
    RimeColumns columns;
    if (names.empty() ||
        std::find(names.begin(), names.end(), "text") == names.end()) {
        return columns;
    }
    auto index_of = [&](const std::string &name) {
        const auto it = std::find(names.begin(), names.end(), name);
        return it == names.end() ? -1 : static_cast<int>(it - names.begin());
    };
    columns.text = index_of("text");
    columns.code = index_of("code");
    columns.weight = index_of("weight");
    return columns;
}

bool parse_rime_dict(const std::string &text, ParsedDict *parsed, std::string *error)
{
    const auto lines = split_lines(text);
    int header_end = -1;
    for (size_t i = 1; i < lines.size(); ++i) {
        if (trim_copy(lines[i]) == "...") {
            header_end = static_cast<int>(i);
            break;
        }
    }
    if (header_end < 0) {
        if (error != nullptr) {
            *error = "不是有效的 Rime 词典（找不到 ... 表头结尾）";
        }
        return false;
    }
    const RimeColumns columns =
        rime_columns(std::vector<std::string>(lines.begin(), lines.begin() + header_end));
    std::set<std::pair<std::string, std::string>> seen;
    for (size_t i = header_end + 1; i < lines.size(); ++i) {
        const std::string raw = lines[i];
        const std::string trimmed = trim_copy(raw);
        if (trimmed.empty() || trimmed[0] == '#') {
            continue;
        }
        const auto fields = split_by(raw, '\t');
        if (columns.text < 0 || static_cast<size_t>(columns.text) >= fields.size()) {
            ++parsed->skipped;
            continue;
        }
        std::string word = trim_copy(fields[columns.text]);
        if (word.empty() || !contains_han(word) || word.size() > 1024) {
            ++parsed->skipped;
            continue;
        }
        std::string code_raw;
        if (columns.code >= 0 && static_cast<size_t>(columns.code) < fields.size()) {
            code_raw = trim_copy(fields[columns.code]);
        }
        if (code_raw.empty()) {
            ++parsed->skipped;
            continue;
        }
        const int word_chars = g_utf8_strlen(word.c_str(), -1);
        std::string code;
        if (!normalize_pinyin_code(code_raw, word_chars, &code)) {
            ++parsed->skipped;
            continue;
        }
        int weight = 100;
        if (columns.weight >= 0 && static_cast<size_t>(columns.weight) < fields.size()) {
            const std::string raw_weight = trim_copy(fields[columns.weight]);
            if (!raw_weight.empty() && raw_weight.back() != '%') {
                weight = parse_weight(raw_weight, 100);
            }
        }
        if (seen.insert({word, code}).second) {
            parsed->entries.push_back({word, code, weight});
        }
    }
    return true;
}

// ── 文本解码 ──────────────────────────────────────────────────────────────

bool decode_text(const std::string &bytes, std::string *utf8, std::string *error)
{
    if (bytes.size() >= 2 && static_cast<unsigned char>(bytes[0]) == 0xFF &&
        static_cast<unsigned char>(bytes[1]) == 0xFE) {
        gsize written = 0;
        GError *gerror = nullptr;
        gchar *converted = g_convert(bytes.data() + 2,
                                     static_cast<gssize>(bytes.size() - 2), "UTF-8",
                                     "UTF-16LE", nullptr, &written, &gerror);
        if (converted == nullptr) {
            if (gerror != nullptr) {
                g_error_free(gerror);
            }
            if (error != nullptr) {
                *error = "无法识别文本编码（支持 UTF-8、UTF-16 和 GB18030）";
            }
            return false;
        }
        utf8->assign(converted, written);
        g_free(converted);
        return true;
    }
    if (bytes.size() >= 2 && static_cast<unsigned char>(bytes[0]) == 0xFE &&
        static_cast<unsigned char>(bytes[1]) == 0xFF) {
        gsize written = 0;
        GError *gerror = nullptr;
        gchar *converted = g_convert(bytes.data() + 2,
                                     static_cast<gssize>(bytes.size() - 2), "UTF-8",
                                     "UTF-16BE", nullptr, &written, &gerror);
        if (converted == nullptr) {
            if (gerror != nullptr) {
                g_error_free(gerror);
            }
            if (error != nullptr) {
                *error = "无法识别文本编码（支持 UTF-8、UTF-16 和 GB18030）";
            }
            return false;
        }
        utf8->assign(converted, written);
        g_free(converted);
        return true;
    }
    std::size_t start = 0;
    if (bytes.size() >= 3 && static_cast<unsigned char>(bytes[0]) == 0xEF &&
        static_cast<unsigned char>(bytes[1]) == 0xBB &&
        static_cast<unsigned char>(bytes[2]) == 0xBF) {
        start = 3;
    }
    if (g_utf8_validate(bytes.data() + start, static_cast<gssize>(bytes.size() - start),
                        nullptr)) {
        utf8->assign(bytes.data() + start, bytes.size() - start);
        return true;
    }
    gsize written = 0;
    GError *gerror = nullptr;
    gchar *converted = g_convert(bytes.data() + start,
                                 static_cast<gssize>(bytes.size() - start), "UTF-8",
                                 "GB18030", nullptr, &written, &gerror);
    if (converted == nullptr) {
        if (gerror != nullptr) {
            g_error_free(gerror);
        }
        if (error != nullptr) {
            *error = "无法识别文本编码（支持 UTF-8、UTF-16 和 GB18030）";
        }
        return false;
    }
    utf8->assign(converted, written);
    g_free(converted);
    return true;
}

// ── Gboard zip ─────────────────────────────────────────────────────────────

uint16_t le16(const std::string &data, size_t at)
{
    return static_cast<uint16_t>(static_cast<unsigned char>(data[at])) |
           (static_cast<uint16_t>(static_cast<unsigned char>(data[at + 1])) << 8);
}

uint32_t le32(const std::string &data, size_t at)
{
    return static_cast<uint32_t>(static_cast<unsigned char>(data[at])) |
           (static_cast<uint32_t>(static_cast<unsigned char>(data[at + 1])) << 8) |
           (static_cast<uint32_t>(static_cast<unsigned char>(data[at + 2])) << 16) |
           (static_cast<uint32_t>(static_cast<unsigned char>(data[at + 3])) << 24);
}

std::string extract_zip_text(const std::string &data)
{
    if (data.size() < 22) {
        throw std::runtime_error("zip 文件不完整");
    }
    // End of central directory：从尾部往前找 PK\x05\x06。
    size_t eocd = std::string::npos;
    const size_t lowest = data.size() > 65557 ? data.size() - 65557 : 0;
    for (size_t i = data.size() - 22;; --i) {
        if (data[i] == 'P' && data[i + 1] == 'K' && data[i + 2] == 5 && data[i + 3] == 6) {
            eocd = i;
            break;
        }
        if (i == lowest) {
            break;
        }
    }
    if (eocd == std::string::npos) {
        throw std::runtime_error("zip 文件不完整");
    }
    const uint16_t total = le16(data, eocd + 10);
    const uint32_t central_offset = le32(data, eocd + 16);
    size_t pos = central_offset;
    bool found = false;
    uint16_t found_method = 0;
    uint32_t found_compressed = 0;
    uint32_t found_uncompressed = 0;
    uint32_t found_local = 0;
    bool found_preferred = false;
    for (int entry = 0; entry < total && pos + 46 <= data.size(); ++entry) {
        if (le32(data, pos) != 0x02014b50) {
            throw std::runtime_error("zip 中央目录损坏");
        }
        const uint16_t flags = le16(data, pos + 8);
        const uint16_t method = le16(data, pos + 10);
        const uint32_t compressed = le32(data, pos + 20);
        const uint32_t uncompressed = le32(data, pos + 24);
        const uint16_t name_len = le16(data, pos + 28);
        const uint16_t extra_len = le16(data, pos + 30);
        const uint16_t comment_len = le16(data, pos + 32);
        const uint32_t local = le32(data, pos + 42);
        if (pos + 46 + name_len > data.size()) {
            throw std::runtime_error("zip 中央目录损坏");
        }
        const std::string name = data.substr(pos + 46, name_len);
        const auto slash = name.find_last_of('/');
        const std::string base = slash == std::string::npos ? name : name.substr(slash + 1);
        (void)flags;
        const bool is_text = ends_with_ci(name, ".txt");
        const bool preferred = base == "dictionary.txt";
        if (is_text && ((preferred && !found_preferred) ||
                        (!found && !preferred))) {
            found = true;
            found_preferred = preferred;
            found_method = method;
            found_compressed = compressed;
            found_uncompressed = uncompressed;
            found_local = local;
        }
        pos += 46 + name_len + extra_len + comment_len;
    }
    if (!found) {
        throw std::runtime_error(
            "压缩包里没有词库文本（Gboard 导出的应有 dictionary.txt）");
    }
    if (found_uncompressed > 128u * 1024u * 1024u) {
        throw std::runtime_error("词库超过 128 MB，请拆分后导入");
    }
    if (found_local + 30 > data.size() || le32(data, found_local) != 0x04034b50) {
        throw std::runtime_error("zip 文件不完整");
    }
    const uint16_t local_name = le16(data, found_local + 26);
    const uint16_t local_extra = le16(data, found_local + 28);
    const size_t data_start = found_local + 30 + local_name + local_extra;
    if (data_start + found_compressed > data.size()) {
        throw std::runtime_error("zip 文件不完整");
    }
    if (found_method == 0) {
        return data.substr(data_start, found_compressed);
    }
    if (found_method != 8) {
        throw std::runtime_error("不支持的 zip 压缩方式（只支持存储和 deflate）");
    }
    z_stream stream{};
    if (inflateInit2(&stream, -MAX_WBITS) != Z_OK) {
        throw std::runtime_error("解压词库失败");
    }
    stream.next_in = reinterpret_cast<Bytef *>(
        const_cast<char *>(data.data() + data_start));
    stream.avail_in = found_compressed;
    std::string output;
    output.reserve(std::min<uint32_t>(found_uncompressed + 16, 128u * 1024u * 1024u));
    unsigned char buffer[65536];
    int status = Z_OK;
    while (status == Z_OK) {
        stream.next_out = buffer;
        stream.avail_out = sizeof(buffer);
        status = inflate(&stream, Z_NO_FLUSH);
        const size_t produced = sizeof(buffer) - stream.avail_out;
        if (output.size() + produced > 128u * 1024u * 1024u) {
            inflateEnd(&stream);
            throw std::runtime_error("词库超过 128 MB，请拆分后导入");
        }
        output.append(reinterpret_cast<char *>(buffer), produced);
    }
    const int end_status = stream.avail_out;
    (void)end_status;
    inflateEnd(&stream);
    if (status != Z_STREAM_END) {
        throw std::runtime_error("解压词库失败");
    }
    return output;
}

// ── 微软拼音 dctx ─────────────────────────────────────────────────────────

std::string unescape_xml(std::string text)
{
    const std::pair<const char *, const char *> table[] = {
        {"&lt;", "<"}, {"&gt;", ">"}, {"&quot;", "\""},
        {"&apos;", "'"}, {"&amp;", "&"}};
    for (const auto &[from, to] : table) {
        size_t at = 0;
        while ((at = text.find(from, at)) != std::string::npos) {
            text.replace(at, std::strlen(from), to);
            at += std::strlen(to);
        }
    }
    return text;
}

bool find_element(const std::string &xml, size_t start, const std::string &suffix,
                  std::string *content, size_t *end_pos)
{
    size_t pos = start;
    while (pos < xml.size()) {
        const size_t lt = xml.find('<', pos);
        if (lt == std::string::npos) {
            return false;
        }
        if (lt + 1 < xml.size() && xml[lt + 1] == '/') {
            const size_t gt = xml.find('>', lt + 1);
            if (gt == std::string::npos) {
                return false;
            }
            pos = gt + 1;
            continue;
        }
        const size_t gt = xml.find('>', lt + 1);
        if (gt == std::string::npos) {
            return false;
        }
        std::string name = trim_copy(xml.substr(lt + 1, gt - lt - 1));
        if (!name.empty() && name.back() == '/') {
            pos = gt + 1;
            continue;
        }
        std::string local = name;
        const auto colon = local.rfind(':');
        if (colon != std::string::npos) {
            local = local.substr(colon + 1);
        }
        if (local == suffix) {
            size_t p = gt + 1;
            while (true) {
                const size_t close = xml.find("</", p);
                if (close == std::string::npos) {
                    return false;
                }
                const size_t close_end = xml.find('>', close + 2);
                if (close_end == std::string::npos) {
                    return false;
                }
                const std::string cname =
                    trim_copy(xml.substr(close + 2, close_end - close - 2));
                std::string clocal = cname;
                const auto ccolon = clocal.rfind(':');
                if (ccolon != std::string::npos) {
                    clocal = clocal.substr(ccolon + 1);
                }
                if (clocal == suffix || cname == name) {
                    *content = xml.substr(gt + 1, close - gt - 1);
                    *end_pos = close_end + 1;
                    return true;
                }
                p = close_end + 1;
            }
        }
        pos = gt + 1;
    }
    return false;
}

ParsedDict parse_dctx(const std::string &xml)
{
    std::string text;
    size_t pos = 0;
    while (pos < xml.size()) {
        std::string input;
        size_t after_input = 0;
        if (!find_element(xml, pos, "InputString", &input, &after_input)) {
            break;
        }
        std::string output;
        size_t after_output = 0;
        if (!find_element(xml, after_input, "OutputString", &output, &after_output)) {
            break;
        }
        std::string pinyin = trim_copy(unescape_xml(input));
        std::string cleaned;
        for (unsigned char c : pinyin) {
            if (c >= '0' && c <= '9') {
                continue;
            }
            cleaned.push_back(static_cast<char>(std::tolower(c)));
        }
        std::string word = trim_copy(unescape_xml(output));
        if (!word.empty() && !cleaned.empty()) {
            text += word;
            text += '\t';
            text += cleaned;
            text += '\n';
        }
        pos = after_output;
    }
    return parse_plain_text(text);
}

// ── 搜狗 SCEL ─────────────────────────────────────────────────────────────

class ScelParser {
public:
    explicit ScelParser(const std::string &data) : bytes_(data) {}

    ParsedDict parse()
    {
        if (bytes_.size() < 0x1540u + 4u || bytes_.size() > 16u * 1024u * 1024u ||
            static_cast<unsigned char>(bytes_[0]) != 0x40 ||
            static_cast<unsigned char>(bytes_[1]) != 0x15 ||
            bytes_[2] != 0 || bytes_[3] != 0 ||
            static_cast<unsigned char>(bytes_[6]) != 0x53 || bytes_[7] != 1) {
            throw std::runtime_error(
                "文件不是支持的搜狗 SCEL 词库，可能是下载失败或网页内容");
        }
        ParsedDict parsed;
        const size_t name_end = find_name_end();
        parsed.name = trim_copy(decode(0x130, name_end - 0x130).value_or("")).substr(0, 100);

        const uint32_t listed = u32(0x1540);
        if (listed > 1000) {
            throw std::runtime_error("词库拼音表损坏");
        }
        std::map<uint32_t, std::string> syllables;
        std::map<uint32_t, bool> bad_syllable;
        size_t at = 0x1540 + 4;
        for (uint32_t i = 0; i < listed; ++i) {
            const uint32_t index = u16(at);
            const uint32_t length = u16(at + 2);
            if (length < 2 || length > 32 || syllables.count(index) != 0 ||
                bad_syllable.count(index) != 0) {
                throw std::runtime_error("词库拼音表损坏");
            }
            if (length % 2 != 0 || at + 4 + length > bytes_.size()) {
                throw std::runtime_error("词库拼音表损坏");
            }
            std::string syllable = lower_ascii(decode(at + 4, length).value_or(""));
            replace_all(syllable, "ü", "v");
            if (syllable == "lue") {
                syllable = "lve";
            } else if (syllable == "nue") {
                syllable = "nve";
            }
            if (is_letters(syllable)) {
                syllables[index] = syllable;
            } else {
                bad_syllable[index] = true;
            }
            at += 4 + length;
        }
        if (syllables.empty()) {
            static const char *text =
                "a ai an ang ao ba bai ban bang bao bei ben beng bi bian biao bie bin bing bo bu "
                "ca cai can cang cao ce cen ceng cha chai chan chang chao che chen cheng chi chong "
                "chou chu chua chuai chuan chuang chui chun chuo ci cong cou cu cuan cui cun cuo "
                "da dai dan dang dao de dei den deng di dia dian diao die ding diu dong dou du duan "
                "dui dun duo e ei en eng er fa fan fang fei fen feng fiao fo fou fu ga gai gan gang "
                "gao ge gei gen geng gong gou gu gua guai guan guang gui gun guo ha hai han hang "
                "hao he hei hen heng hong hou hu hua huai huan huang hui hun huo ji jia jian jiang "
                "jiao jie jin jing jiong jiu ju juan jue jun ka kai kan kang kao ke kei ken keng "
                "kong kou ku kua kuai kuan kuang kui kun kuo la lai lan lang lao le lei leng li lia "
                "lian liang liao lie lin ling liu lo long lou lu luan lue lun luo lv ma mai man "
                "mang mao me mei men meng mi mian miao mie min ming miu mo mou mu na nai nan nang "
                "nao ne nei nen neng ni nian niang niao nie nin ning niu nong nou nu nuan nue nun "
                "nuo nv o ou pa pai pan pang pao pei pen peng pi pian piao pie pin ping po pou pu "
                "qi qia qian qiang qiao qie qin qing qiong qiu qu quan que qun ran rang rao re "
                "ren reng ri rong rou ru rua ruan rui run ruo sa sai san sang sao se sen seng sha "
                "shai shan shang shao she shei shen sheng shi shou shu shua shuai shuan shuang "
                "shui shun shuo si song sou su suan sui sun suo ta tai tan tang tao te tei teng "
                "ti tian tiao tie ting tong tou tu tuan tui tun tuo wa wai wan wang wei wen weng "
                "wo wu xi xia xian xiang xiao xie xin xing xiong xiu xu xuan xue xun ya yan yang "
                "yao ye yi yin ying yo yong you yu yuan yue yun za zai zan zang zao ze zei zen "
                "zeng zha zhai zhan zhang zhao zhe zhei zhen zheng zhi zhong zhou zhu zhua zhuai "
                "zhuan zhuang zhui zhun zhuo zi zong zou zu zuan zui zun zuo";
            const auto list = split_whitespace(text);
            for (size_t i = 0; i < list.size() && i < 1000; ++i) {
                syllables[static_cast<uint32_t>(i)] = list[i];
            }
            for (char c = 'a'; c <= 'z'; ++c) {
                syllables[static_cast<uint32_t>(syllables.size())] = std::string(1, c);
            }
        }

        auto code_at = [&](size_t start, size_t code_bytes, std::string *code) {
            std::string result;
            for (size_t offset = 0; offset < code_bytes; offset += 2) {
                const uint32_t index = u16(start + offset);
                const auto it = syllables.find(index);
                if (it == syllables.end()) {
                    return false;
                }
                if (!result.empty()) {
                    result += ' ';
                }
                result += it->second;
            }
            *code = result;
            return !result.empty();
        };

        std::map<std::pair<std::string, std::string>, DictRow> entries;
        long long total = 0;
        auto add = [&](const std::string &word, const std::string &code,
                       bool needs_han) {
            ++total;
            if (total > 250001) {
                throw std::runtime_error("词库超过 25 万条，请拆分后导入");
            }
            if (word.empty() || code.empty() || word[0] == '#' ||
                word.size() > 512 || word.find('\t') != std::string::npos ||
                word.find('\n') != std::string::npos ||
                word.find('\r') != std::string::npos ||
                word.find("\xEF\xBF\xBD") != std::string::npos ||
                (needs_han && !contains_han(word))) {
                ++parsed.skipped;
                return;
            }
            const auto key = std::make_pair(word, code);
            if (entries.count(key) == 0) {
                entries[key] = DictRow{word, code, 100};
            }
        };

        const uint32_t phrase_count = u32(0x5C);
        const uint32_t phrase_start = u32(0x60);
        const uint32_t phrase_end = phrase_start + u32(0x64);
        const bool has_phrases = phrase_count > 0 && phrase_start >= at &&
                                 phrase_end <= bytes_.size();
        const uint32_t deleted_start = u32(0x78);
        size_t word_end = bytes_.size();
        if (has_phrases) {
            word_end = std::min(word_end, static_cast<size_t>(phrase_start));
        }
        if (u32(0x74) > 0 && deleted_start >= at && deleted_start <= bytes_.size()) {
            word_end = std::min(word_end, static_cast<size_t>(deleted_start));
        }
        const uint32_t groups = u32(0x120);
        uint32_t group = 0;
        while (at < word_end && (groups == 0 || group < groups)) {
            ++group;
            const uint32_t count = u16(at);
            const uint32_t code_bytes = u16(at + 2);
            at += 4;
            if (count == 0 || code_bytes == 0 || code_bytes % 2 != 0 ||
                code_bytes > 256) {
                throw std::runtime_error("词库词条结构损坏");
            }
            if (code_bytes > bytes_.size() - at) {
                throw std::runtime_error("词库数据不完整");
            }
            std::string code;
            if (!code_at(at, code_bytes, &code)) {
                code.clear();
            }
            at += code_bytes;
            for (uint32_t i = 0; i < count; ++i) {
                const uint32_t length = u16(at);
                if (at + 2 + length > bytes_.size()) {
                    throw std::runtime_error("词库数据不完整");
                }
                const auto word = decode(at + 2, length);
                at += 2 + length;
                if (at + 2 > bytes_.size()) {
                    throw std::runtime_error("词库数据不完整");
                }
                const uint32_t extra = u16(at);
                at += 2;
                if (extra < 2 || extra > bytes_.size() - at) {
                    throw std::runtime_error("词库数据不完整");
                }
                at += extra;
                if (word.has_value() && !code.empty()) {
                    add(*word, code, false);
                } else {
                    ++parsed.skipped;
                }
            }
        }

        if (has_phrases) {
            at = phrase_start;
            const size_t end = phrase_end;
            const uint32_t limit =
                std::min<uint32_t>(phrase_count, 250001);
            for (uint32_t i = 0; i < limit; ++i) {
                if (end - at < 21) {
                    break;
                }
                const bool pinyin = static_cast<unsigned char>(bytes_[at + 2]) == 1;
                at += 17;
                if (at + 2 > end) {
                    throw std::runtime_error("词库数据不完整");
                }
                const uint32_t code_bytes = u16(at);
                at += 2;
                if (code_bytes > end - at - 2) {
                    throw std::runtime_error("词库数据不完整");
                }
                std::string code;
                if (pinyin && code_bytes % 2 == 0 && code_bytes >= 2 &&
                    code_bytes <= 256) {
                    if (!code_at(at, code_bytes, &code)) {
                        code.clear();
                    }
                }
                at += code_bytes;
                const uint32_t length = u16(at);
                at += 2;
                if (length > end - at) {
                    throw std::runtime_error("词库数据不完整");
                }
                const auto word =
                    (length % 2 == 0) ? decode(at, length) : std::nullopt;
                at += length;
                if (word.has_value() && !code.empty()) {
                    add(*word, code, true);
                } else {
                    ++parsed.skipped;
                }
            }
        }
        if (entries.empty()) {
            throw std::runtime_error("词库没有可用词条");
        }
        for (const auto &[key, row] : entries) {
            (void)key;
            parsed.entries.push_back(row);
        }
        return parsed;
    }

private:
    uint32_t u16(size_t at) const
    {
        if (at + 2 > bytes_.size()) {
            throw std::runtime_error("词库数据不完整");
        }
        return static_cast<unsigned char>(bytes_[at]) |
               (static_cast<uint32_t>(static_cast<unsigned char>(bytes_[at + 1])) << 8);
    }

    uint32_t u32(size_t at) const
    {
        if (at + 4 > bytes_.size()) {
            throw std::runtime_error("词库数据不完整");
        }
        return static_cast<unsigned char>(bytes_[at]) |
               (static_cast<uint32_t>(static_cast<unsigned char>(bytes_[at + 1])) << 8) |
               (static_cast<uint32_t>(static_cast<unsigned char>(bytes_[at + 2])) << 16) |
               (static_cast<uint32_t>(static_cast<unsigned char>(bytes_[at + 3])) << 24);
    }

    size_t find_name_end() const
    {
        for (size_t at = 0x130; at < 0x338; at += 2) {
            if (u16(at) == 0) {
                return at;
            }
        }
        return 0x338;
    }

    std::optional<std::string> decode(size_t start, size_t length) const
    {
        if (length % 2 != 0 || start > bytes_.size() || length > bytes_.size() - start) {
            throw std::runtime_error("词库数据不完整");
        }
        const size_t units = length / 2;
        std::vector<gunichar2> buffer;
        buffer.reserve(units + 1);
        for (size_t i = 0; i < units; ++i) {
            const unsigned char lo = static_cast<unsigned char>(bytes_[start + i * 2]);
            const unsigned char hi = static_cast<unsigned char>(bytes_[start + i * 2 + 1]);
            buffer.push_back(static_cast<gunichar2>(lo | (hi << 8)));
        }
        buffer.push_back(0);
        GError *error = nullptr;
        glong written = 0;
        gchar *utf8 = g_utf16_to_utf8(buffer.data(), static_cast<glong>(units), nullptr,
                                      &written, &error);
        if (utf8 == nullptr) {
            if (error != nullptr) {
                g_error_free(error);
            }
            return std::nullopt;
        }
        std::string result(utf8, written);
        g_free(utf8);
        return result;
    }

    static std::string lower_ascii(std::string value)
    {
        for (char &c : value) {
            if (c >= 'A' && c <= 'Z') {
                c = static_cast<char>(c - 'A' + 'a');
            }
        }
        return value;
    }

    static void replace_all(std::string &value, const std::string &from,
                            const std::string &to)
    {
        if (from.empty()) {
            return;
        }
        size_t at = 0;
        while ((at = value.find(from, at)) != std::string::npos) {
            value.replace(at, from.size(), to);
            at += to.size();
        }
    }

    static bool is_letters(const std::string &value)
    {
        if (value.empty() || value.size() > 8) {
            return false;
        }
        for (unsigned char c : value) {
            if (c < 'a' || c > 'z') {
                return false;
            }
        }
        return true;
    }

    const std::string &bytes_;
};

// ── CyIME JSON ────────────────────────────────────────────────────────────

bool looks_like_json(const std::string &bytes)
{
    for (unsigned char c : bytes) {
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
            continue;
        }
        return c == '{';
    }
    return false;
}

ParsedDict parse_cyime_json(const std::string &bytes)
{
    try {
        const nlohmann::json root = nlohmann::json::parse(bytes);
        if (!root.is_object() ||
            root.value("format", std::string()) != "cyime.dictionary.v1") {
            throw std::runtime_error("不支持的 JSON 词库格式");
        }
        if (root.value("language", std::string()) != "zh" ||
            root.value("scheme", std::string()) != "pinyin") {
            throw std::runtime_error("此词库入口仅支持中文拼音词条");
        }
        ParsedDict parsed;
        parsed.name = trim_copy(root.value("name", std::string()));
        if (parsed.name.empty() || parsed.name.size() > 400) {
            throw std::runtime_error("词库名称无效");
        }
        const auto entries = root.value("entries", nlohmann::json::array());
        if (!entries.is_array() || entries.empty() || entries.size() > 250000) {
            throw std::runtime_error("词库必须包含 1 至 25 万条词语");
        }
        std::set<std::pair<std::string, std::string>> seen;
        for (const auto &item : entries) {
            if (!item.is_object()) {
                throw std::runtime_error("词条文字或拼音格式有误");
            }
            std::string word = trim_copy(item.value("word", std::string()));
            std::string code = trim_copy(item.value("code", std::string()));
            if (word.empty() || !contains_han(word) || code.empty() ||
                word.find_first_of("\t\r\n") != std::string::npos) {
                throw std::runtime_error("词条文字或拼音格式有误");
            }
            const int chars = g_utf8_strlen(word.c_str(), -1);
            std::string normalized;
            if (!normalize_pinyin_code(code, chars, &normalized)) {
                throw std::runtime_error("词条文字或拼音格式有误");
            }
            if (seen.insert({word, normalized}).second) {
                parsed.entries.push_back({word, normalized, 100});
            }
        }
        if (parsed.entries.empty()) {
            throw std::runtime_error("词库没有可用词条");
        }
        return parsed;
    } catch (const nlohmann::json::exception &) {
        throw std::runtime_error("JSON 词库解析失败");
    }
}

// ── 导入状态 ──────────────────────────────────────────────────────────────

struct ImportState {
    std::vector<ImportedDictionary> entries;
    std::set<std::string> selected;
    std::set<std::string> applied;
};

bool load_state(ImportState *state, std::string *error)
{
    state->entries.clear();
    state->selected.clear();
    state->applied.clear();
    std::string text;
    if (!read_file(import_state_path(), &text)) {
        return true;
    }
    try {
        const nlohmann::json root = nlohmann::json::parse(text);
        if (!root.is_object()) {
            return true;
        }
        if (root.contains("imports") && root["imports"].is_array()) {
            for (const auto &item : root["imports"]) {
                if (!item.is_object()) {
                    continue;
                }
                ImportedDictionary info;
                info.id = item.value("id", std::string());
                if (info.id.empty() ||
                    info.id.find_first_not_of(
                        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_") !=
                        std::string::npos) {
                    continue;
                }
                info.name = item.value("name", std::string("本地词库"));
                info.category = item.value("category", std::string("本地导入"));
                info.count = item.value("count", 0);
                info.skipped = item.value("skipped", 0);
                info.sha256 = item.value("sha256", std::string());
                state->entries.push_back(info);
            }
        }
        if (root.contains("selected") && root["selected"].is_array()) {
            for (const auto &item : root["selected"]) {
                if (item.is_string()) {
                    state->selected.insert(item.get<std::string>());
                }
            }
        }
        if (root.contains("applied") && root["applied"].is_array()) {
            for (const auto &item : root["applied"]) {
                if (item.is_string()) {
                    state->applied.insert(item.get<std::string>());
                }
            }
        }
        return true;
    } catch (const nlohmann::json::exception &exception) {
        if (error != nullptr) {
            *error = std::string("读取词库状态失败：") + exception.what();
        }
        return false;
    }
}

bool save_state(const ImportState &state, std::string *error)
{
    nlohmann::json root;
    nlohmann::json list = nlohmann::json::array();
    std::set<std::string> ids;
    for (const auto &info : state.entries) {
        ids.insert(info.id);
        list.push_back({{"id", info.id},
                        {"name", info.name},
                        {"category", info.category},
                        {"count", info.count},
                        {"skipped", info.skipped},
                        {"sha256", info.sha256}});
    }
    nlohmann::json selected = nlohmann::json::array();
    nlohmann::json applied = nlohmann::json::array();
    for (const auto &info : state.entries) {
        if (state.selected.count(info.id) != 0) {
            selected.push_back(info.id);
        }
        if (state.applied.count(info.id) != 0) {
            applied.push_back(info.id);
        }
    }
    root["imports"] = std::move(list);
    root["selected"] = std::move(selected);
    root["applied"] = std::move(applied);
    if (!write_file(import_state_path(), root.dump(2) + "\n")) {
        if (error != nullptr) {
            *error = "无法写入 " + import_state_path();
        }
        return false;
    }
    return true;
}

void apply_flags(ImportState *state)
{
    for (auto &info : state->entries) {
        info.selected = state->selected.count(info.id) != 0;
        info.applied = state->applied.count(info.id) != 0;
    }
}

ImportState load_state_or_error(std::string *error)
{
    ImportState state;
    load_state(&state, error);
    apply_flags(&state);
    return state;
}

std::string sanitize_name(const std::string &raw)
{
    std::string name;
    for (char c : raw) {
        if (static_cast<unsigned char>(c) < 0x20 || c == 0x7F) {
            continue;
        }
        name.push_back(c);
    }
    name = trim_copy(name);
    if (name.empty()) {
        name = "本地词库";
    }
    const glong chars = g_utf8_strlen(name.c_str(), -1);
    if (chars > 100) {
        const char *end = g_utf8_offset_to_pointer(name.c_str(), 100);
        name = name.substr(0, end - name.c_str());
    }
    return name;
}

// ── 调用外部工具做目录清理 ─────────────────────────────────────────────────

void remove_tree(const std::string &path)
{
    if (dir_exists(path)) {
        GDir *dir = g_dir_open(path.c_str(), 0, nullptr);
        if (dir != nullptr) {
            while (const char *name = g_dir_read_name(dir)) {
                remove_tree(path + "/" + name);
            }
            g_dir_close(dir);
        }
        g_rmdir(path.c_str());
    } else {
        g_remove(path.c_str());
    }
}

bool copy_tree(const std::string &source, const std::string &target)
{
    if (!dir_exists(source)) {
        return false;
    }
    g_mkdir_with_parents(target.c_str(), 0700);
    GDir *dir = g_dir_open(source.c_str(), 0, nullptr);
    if (dir == nullptr) {
        return false;
    }
    bool ok = true;
    while (const char *name = g_dir_read_name(dir)) {
        const std::string entry(name);
        if (entry == "LOCK" || entry == "LOG") {
            continue;
        }
        const std::string from = source + "/" + entry;
        const std::string to = target + "/" + entry;
        if (dir_exists(from)) {
            ok = copy_tree(from, to) && ok;
        } else {
            std::string data;
            if (!read_file(from, &data) || !write_file(to, data)) {
                ok = false;
            }
        }
    }
    g_dir_close(dir);
    return ok;
}

std::string collapse_spaces(const std::string &raw)
{
    std::string out;
    for (unsigned char c : trim_copy(raw)) {
        if (c == ' ' || c == '\t') {
            if (!out.empty() && out.back() != ' ') {
                out.push_back(' ');
            }
        } else {
            out.push_back(static_cast<char>(c));
        }
    }
    if (!out.empty() && out.back() == ' ') {
        out.pop_back();
    }
    return out;
}

}  // namespace

std::string imported_file_path(const std::string &id)
{
    return imports_dir() + "/cell_" + id + ".dict.yaml";
}

std::vector<ImportedDictionary> imports()
{
    std::string error;
    ImportState state = load_state_or_error(&error);
    return state.entries;
}

bool import_file(const std::string &path, std::string *result_json,
                 std::string *error)
{
    std::string bytes;
    if (!read_file(path, &bytes)) {
        if (error != nullptr) {
            *error = "无法读取文件：" + path;
        }
        return false;
    }
    if (bytes.empty()) {
        if (error != nullptr) {
            *error = "词库文件为空";
        }
        return false;
    }
    if (bytes.size() > 128u * 1024u * 1024u) {
        if (error != nullptr) {
            *error = "词库超过 128 MB，请拆分后导入";
        }
        return false;
    }
    const std::string stem = file_stem(path);
    ParsedDict parsed;
    try {
        const bool scel =
            bytes.size() >= 8 && static_cast<unsigned char>(bytes[0]) == 0x40 &&
            static_cast<unsigned char>(bytes[1]) == 0x15 && bytes[2] == 0 &&
            bytes[3] == 0 && static_cast<unsigned char>(bytes[6]) == 0x53 &&
            bytes[7] == 1;
        const bool zip =
            bytes.size() >= 4 && bytes[0] == 'P' && bytes[1] == 'K' &&
            bytes[2] == 3 && bytes[3] == 4;
        if (scel) {
            if (bytes.size() > 16u * 1024u * 1024u) {
                throw std::runtime_error("词库超过 16 MB，请选择较小的词库");
            }
            ScelParser parser(bytes);
            parsed = parser.parse();
        } else if (looks_like_json(bytes)) {
            if (bytes.size() > 16u * 1024u * 1024u) {
                throw std::runtime_error("词库超过 16 MB");
            }
            parsed = parse_cyime_json(bytes);
        } else if (zip) {
            const std::string text = extract_zip_text(bytes);
            parsed = parse_plain_text(text);
        } else {
            std::string text;
            std::string decode_error;
            if (!decode_text(bytes, &text, &decode_error)) {
                throw std::runtime_error(decode_error);
            }
            const std::string head = bytes.substr(0, std::min<size_t>(4096, bytes.size()));
            const bool dctx = head.find("microsoft.com/ime/dctx") != std::string::npos;
            if (dctx) {
                if (bytes.size() > 32u * 1024u * 1024u) {
                    throw std::runtime_error("微软拼音词库超过 32 MB，请拆分后导入");
                }
                parsed = parse_dctx(text);
            } else if (has_rime_header(text)) {
                if (!parse_rime_dict(text, &parsed, error)) {
                    return false;
                }
            } else {
                parsed = parse_plain_text(text);
            }
        }
    } catch (const std::exception &exception) {
        if (error != nullptr) {
            *error = exception.what();
        }
        return false;
    }
    if (parsed.entries.empty()) {
        if (error != nullptr) {
            *error = "没有读到带拼音的词条（每行“词 拼音”或“拼音 词”）";
        }
        return false;
    }

    const gchar *checksum =
        g_compute_checksum_for_data(G_CHECKSUM_SHA256,
                                    reinterpret_cast<const guchar *>(bytes.data()),
                                    bytes.size());
    const std::string sha256 = checksum != nullptr ? checksum : "";
    if (checksum != nullptr) {
        g_free(const_cast<gchar *>(checksum));
    }
    const std::string id = "local_" + sha256.substr(0, 24);
    const std::string name =
        sanitize_name(parsed.name.empty() ? stem : parsed.name);

    std::string body =
        "# Imported dictionary; managed by CyIME-linux\n"
        "---\nname: cell_" +
        id +
        "\nversion: \"2\"\nsort: by_weight\nuse_preset_vocabulary: false\n...\n";
    for (const auto &row : parsed.entries) {
        body += row.word;
        body += '\t';
        body += row.code;
        body += '\t';
        body += std::to_string(row.weight);
        body += '\n';
    }
    if (!write_file(imported_file_path(id), body)) {
        if (error != nullptr) {
            *error = "无法写入 " + imported_file_path(id);
        }
        return false;
    }

    ImportState state;
    if (!load_state(&state, error)) {
        return false;
    }
    bool found = false;
    for (auto &info : state.entries) {
        if (info.id == id) {
            info.name = name;
            info.category = "本地导入";
            info.count = static_cast<int>(parsed.entries.size());
            info.skipped = parsed.skipped;
            info.sha256 = sha256;
            found = true;
            break;
        }
    }
    if (!found) {
        ImportedDictionary info;
        info.id = id;
        info.name = name;
        info.category = "本地导入";
        info.count = static_cast<int>(parsed.entries.size());
        info.skipped = parsed.skipped;
        info.sha256 = sha256;
        state.entries.push_back(std::move(info));
    }
    state.selected.insert(id);
    if (!save_state(state, error)) {
        return false;
    }
    if (result_json != nullptr) {
        nlohmann::json result;
        result["id"] = id;
        result["name"] = name;
        result["count"] = parsed.entries.size();
        result["skipped"] = parsed.skipped;
        *result_json = result.dump();
    }
    return true;
}

bool select_import(const std::string &id, bool enabled, std::string *error)
{
    ImportState state;
    if (!load_state(&state, error)) {
        return false;
    }
    bool found = false;
    for (const auto &info : state.entries) {
        if (info.id == id) {
            found = true;
            break;
        }
    }
    if (!found) {
        if (error != nullptr) {
            *error = "词库不存在";
        }
        return false;
    }
    if (enabled) {
        std::string file;
        if (!read_file(imported_file_path(id), &file)) {
            if (error != nullptr) {
                *error = "词库文件不见了，请重新导入";
            }
            return false;
        }
        state.selected.insert(id);
    } else {
        state.selected.erase(id);
    }
    return save_state(state, error);
}

bool remove_import(const std::string &id, std::string *error)
{
    ImportState state;
    if (!load_state(&state, error)) {
        return false;
    }
    if (state.applied.count(id) != 0) {
        if (error != nullptr) {
            *error = "请先取消勾选并点击「应用词库」，再移除";
        }
        return false;
    }
    const auto it = std::find_if(state.entries.begin(), state.entries.end(),
                                 [&](const ImportedDictionary &info) {
                                     return info.id == id;
                                 });
    if (it == state.entries.end()) {
        if (error != nullptr) {
            *error = "词库不存在";
        }
        return false;
    }
    state.entries.erase(it);
    state.selected.erase(id);
    state.applied.erase(id);
    g_remove(imported_file_path(id).c_str());
    return save_state(state, error);
}

bool mark_imports_applied(std::string *error)
{
    ImportState state;
    if (!load_state(&state, error)) {
        return false;
    }
    state.applied = state.selected;
    return save_state(state, error);
}

bool export_learned(const std::string &output_path, std::string *result_json,
                    std::string *error)
{
    const std::string source = user_dir() + "/cyime.userdb";
    if (!dir_exists(source)) {
        if (error != nullptr) {
            *error = "没有可导出的学习词（当前方案还没有用户词库）";
        }
        return false;
    }
    const std::string cache_dir = std::string(g_get_user_cache_dir());
    const std::string temp =
        cache_dir + "/cyime-linux/learned-" + std::to_string(g_get_real_time()) + ".userdb";
    remove_tree(temp);
    if (!copy_tree(source, temp)) {
        remove_tree(temp);
        if (error != nullptr) {
            *error = "无法读取用户词库（复制快照失败）";
        }
        return false;
    }

    leveldb_options_t *options = leveldb_options_create();
    leveldb_readoptions_t *read_options = leveldb_readoptions_create();
    char *db_error = nullptr;
    leveldb_t *db = leveldb_open(options, temp.c_str(), &db_error);
    std::map<std::pair<std::string, std::string>, long long> counts;
    if (db == nullptr) {
        if (error != nullptr) {
            *error = std::string("无法读取用户词库") +
                     (db_error != nullptr ? std::string("：") + db_error : "");
        }
        if (db_error != nullptr) {
            leveldb_free(db_error);
        }
        leveldb_readoptions_destroy(read_options);
        leveldb_options_destroy(options);
        remove_tree(temp);
        return false;
    }
    leveldb_iterator_t *it = leveldb_create_iterator(db, read_options);
    for (leveldb_iter_seek_to_first(it); leveldb_iter_valid(it);
         leveldb_iter_next(it)) {
        size_t key_len = 0;
        size_t value_len = 0;
        const char *key_data = leveldb_iter_key(it, &key_len);
        const char *value_data = leveldb_iter_value(it, &value_len);
        if (key_data == nullptr || value_data == nullptr) {
            continue;
        }
        const std::string key(key_data, key_len);
        const std::string value(value_data, value_len);
        const auto tab = key.find('\t');
        if (tab == std::string::npos) {
            continue;
        }
        rime::UserDbValue db_value;
        if (!db_value.Unpack(value) || db_value.commits <= 0) {
            continue;
        }
        const std::string code = collapse_spaces(key.substr(0, tab));
        const std::string word = trim_copy(key.substr(tab + 1));
        if (code.empty() || word.empty()) {
            continue;
        }
        counts[{code, word}] += db_value.commits;
    }
    leveldb_iter_destroy(it);
    leveldb_close(db);
    leveldb_readoptions_destroy(read_options);
    leveldb_options_destroy(options);
    remove_tree(temp);

    if (counts.empty()) {
        if (error != nullptr) {
            *error = "没有可导出的学习词";
        }
        return false;
    }
    struct LearnedRow {
        std::string code;
        std::string word;
        long long commits = 0;
    };
    std::vector<LearnedRow> rows;
    rows.reserve(counts.size());
    for (const auto &[key, commits] : counts) {
        rows.push_back({key.first, key.second, commits});
    }
    std::sort(rows.begin(), rows.end(), [](const LearnedRow &a, const LearnedRow &b) {
        if (a.commits != b.commits) {
            return a.commits > b.commits;
        }
        if (a.code != b.code) {
            return a.code < b.code;
        }
        return a.word < b.word;
    });
    std::string out;
    for (const auto &row : rows) {
        out += row.word;
        out += '\t';
        out += row.code;
        out += '\t';
        out += std::to_string(row.commits);
        out += '\n';
    }
    if (!write_file(output_path, out)) {
        if (error != nullptr) {
            *error = "无法写入导出文件：" + output_path;
        }
        return false;
    }
    if (result_json != nullptr) {
        nlohmann::json result;
        result["count"] = rows.size();
        result["path"] = output_path;
        *result_json = result.dump();
    }
    return true;
}

}  // namespace wordbook
