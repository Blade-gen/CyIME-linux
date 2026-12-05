// Link with the host replay's rime-static and dependencies. Pass a fresh directory as argv[1].
#include "../candidate_learning.h"
#include <rime/dict/level_db.h>
#include <filesystem>
#include <iostream>

int main(int argc, char** argv) {
    using namespace rime;
    if (argc != 2 || !std::filesystem::create_directory(argv[1])) return 1;
    const auto root = rime::path(argv[1]);
    auto table = New<Table>(root / "test.table.bin");
    if (!table->Build({"feng", "jie", "xie"}, {}, 0) || !table->Save() || !table->Load()) return 2;
    Dictionary dict("test", {}, {table}, nullptr);
    auto db = New<LevelDb>(root / "test.userdb", "test", "userdb");
    UserDictionary user("test", db);
    user.Attach(table, nullptr);
    if (!user.Load()) return 3;
    auto entry = [](const std::string& text, std::initializer_list<int> code) {
        DictEntry e;
        e.text = text;
        e.code.assign(code);
        return e;
    };
    auto exists = [&](const std::string& key) {
        std::string row;
        return db->Fetch(key, &row);
    };
    const auto jie = entry("解", {1}), feng = entry("封", {0});
    // The shown sentence uses the system components (commit_count == 0).
    // 解 was also picked independently. 封 has only incidental credit.
    Sentence split(nullptr);
    split.Extend(jie, 3, 0);
    split.Extend(feng, 7, 0);
    if (!user.UpdateEntry(split.entry(), 2) || !user.UpdateEntry(jie, 3) ||
        !user.UpdateEntry(entry("解", {2}), 1) || !user.UpdateEntry(feng, 0) ||
        !user.UpdateEntry(entry("葑", {0}), 1)) return 4;
    if (!cyime::learning::ForgetPhrase(user, dict, split) ||
        exists("jie feng \t解封") || exists("feng \t封") || !exists("jie \t解") ||
        !exists("xie \t解") || !exists("feng \t葑")) return 5;
    if (cyime::learning::ForgetPhrase(user, dict, split)) return 6;
    Sentence single(nullptr);
    single.Extend(entry("葑", {0}), 4, 0);
    if (!cyime::learning::ForgetPhrase(user, dict, single) || exists("feng \t葑")) return 7;
    // A prefix match alone must never erase another zero-commit entry.
    if (!user.UpdateEntry(entry("封面", {0}), 0) ||
        cyime::learning::ForgetPhrase(user, dict, split) || !exists("feng \t封面")) return 8;
    Sentence empty(nullptr);
    if (cyime::learning::ForgetPhrase(user, dict, empty)) return 9;
    std::cout << "candidate learning checks passed\n";
    return 0;
}
