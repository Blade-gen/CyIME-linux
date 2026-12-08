// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <cstdint>
#include <string>

#include <rime_api.h>

struct RimeKeyResult {
    bool accepted = false;
    std::string commit;
    std::string preedit;
    int cursor = 0;
};

class RimeEngine {
public:
    RimeEngine() = default;
    ~RimeEngine();

    RimeEngine(const RimeEngine &) = delete;
    RimeEngine &operator=(const RimeEngine &) = delete;

    bool initialize();
    void focus_in();
    void focus_out();
    void reset();

    RimeKeyResult process_key(std::uint32_t keyval, std::uint32_t state);
    bool run_selftest();

private:
    bool ensure_session();

    RimeApi *api_ = nullptr;
    bool initialized_ = false;
    RimeSessionId session_ = 0;
    std::string shared_data_dir_;
    std::string user_data_dir_;
    std::string log_dir_;
};
