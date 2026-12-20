// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <functional>
#include <memory>
#include <vector>

#include "candidate_model.h"
#include "candidate_shell.h"
#include "rime_engine.h"

// Thin facade over the candidate stack.
//
// It owns the current content and style, asks the renderer for pixels, and lets
// a Shell place them. It deliberately holds no toolkit types: replacing the GTK
// shell with XCB or a Wayland surface does not change this file.
class CandidateWindow {
public:
    CandidateWindow();
    ~CandidateWindow();

    void update(const RimeKeyResult &result, int x, int y, int w, int h);
    void hide();
    void apply_style(int font_size, const std::string &accent,
                     const std::string &background,
                     const std::string &selected_background,
                     const std::string &text_color);
    void apply_candidate_options(bool show_comment, const std::string &position);
    void apply_created_badge(bool enabled);
    // 候选排列与最大宽度。「horizontal」永不换行，「vertical」每候一行，
    // 「auto」按 max_width 换行（Windows 默认）。max_width <= 0 表示不限制。
    void apply_layout_options(const std::string &layout, int max_width);
    // 窗口透明度，与悬浮工具栏共用（toolbar.opacity）。
    void apply_opacity(double opacity);
    void set_select_handler(std::function<void(int)> handler);
    void set_page_handler(std::function<void(bool)> handler);

private:
    void repaint(bool reposition, int caret_x, int caret_y, int caret_w,
                 int caret_h);
    void on_hover(int x, int y);

    candidate::Shell *shell();

    std::unique_ptr<candidate::Shell> shell_;
    candidate::CandidateContent content_;
    candidate::CandidateStyle style_;
    std::vector<candidate::CandidateHit> hits_;
    int caret_x_ = 0;
    int caret_y_ = 0;
    int caret_w_ = 0;
    int caret_h_ = 0;
    std::function<void(int)> select_handler_;
    std::function<void(bool)> page_handler_;
};
