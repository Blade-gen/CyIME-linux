// SPDX-License-Identifier: GPL-3.0-only

#include "candidate_window.h"

#include <algorithm>

#include "candidate_renderer.h"

CandidateWindow::CandidateWindow()
    : shell_(candidate::Shell::create())
{
    if (shell_) {
        shell_->set_click_handler([this](int index) {
            if (select_handler_) {
                select_handler_(index);
            }
        });
        shell_->set_page_handler([this](bool next) {
            if (page_handler_) {
                page_handler_(next);
            }
        });
        shell_->set_hover_handler([this](int x, int y) { on_hover(x, y); });
    }
}

CandidateWindow::~CandidateWindow() = default;

candidate::Shell *CandidateWindow::shell()
{
    return shell_.get();
}

void CandidateWindow::set_select_handler(std::function<void(int)> handler)
{
    select_handler_ = std::move(handler);
}

void CandidateWindow::set_page_handler(std::function<void(bool)> handler)
{
    page_handler_ = std::move(handler);
}

void CandidateWindow::apply_candidate_options(bool show_comment,
                                              const std::string &position)
{
    style_.show_comment = show_comment;
    style_.comment_below = position != "right";
}

void CandidateWindow::apply_created_badge(bool enabled)
{
    style_.show_created_badge = enabled;
}

void CandidateWindow::apply_layout_options(const std::string &layout,
                                           int max_width)
{
    if (layout == "horizontal") {
        style_.layout = candidate::Layout::Horizontal;
    } else if (layout == "vertical") {
        style_.layout = candidate::Layout::Vertical;
    } else {
        // auto 与旧版写的 wrap 同义。
        style_.layout = candidate::Layout::AutoWrap;
    }
    // 0 表示不限制；负值也当作不限制，避免算出荒谬的宽度。
    style_.max_width = max_width > 0 ? max_width : 0;
}

void CandidateWindow::apply_opacity(double opacity)
{
    if (candidate::Shell *s = shell()) {
        s->set_opacity(opacity);
    }
}

void CandidateWindow::apply_style(int font_size, const std::string &accent,
                                  const std::string &background,
                                  const std::string &selected_background,
                                  const std::string &text_color)
{
    style_.font_size = std::clamp(font_size, 10, 40);
    style_.accent = accent;
    style_.background = background;
    style_.selected_background = selected_background;
    style_.text_color = text_color;
}

void CandidateWindow::update(const RimeKeyResult &result,
                             int x,
                             int y,
                             int w,
                             int h)
{
    if (result.candidates.empty()) {
        hide();
        return;
    }

    content_.items.clear();
    content_.items.reserve(result.candidates.size());
    for (const auto &item : result.candidates) {
        content_.items.push_back({item.text, item.comment, item.learned});
    }
    content_.highlighted = result.highlighted;
    content_.has_prev = result.page_no > 0;
    content_.has_next = !result.is_last_page;
    content_.hovered_item = -1;
    content_.hovered_pager = 0;

    caret_x_ = x;
    caret_y_ = y;
    caret_w_ = w;
    caret_h_ = h;
    repaint(true, x, y, w, h);
}

void CandidateWindow::repaint(bool reposition, int caret_x, int caret_y,
                              int caret_w, int caret_h)
{
    candidate::Shell *target = shell();
    if (target == nullptr) {
        return;
    }

    const int scale = std::max(1, target->scale_factor(caret_x, caret_y));
    candidate::RenderedCandidate rendered =
        candidate::render(content_, style_, scale);

    if (reposition) {
        target->show_at(rendered, caret_x, caret_y, caret_w, caret_h);
    } else {
        target->update_image(rendered);
    }

    hits_ = rendered.hits;
    if (rendered.surface != nullptr) {
        cairo_surface_destroy(rendered.surface);
    }
}

void CandidateWindow::on_hover(int x, int y)
{
    if (content_.items.empty()) {
        return;
    }

    // Re-render only when the hovered target actually changes; motion events
    // arrive for every pixel and a repaint per event is wasteful.
    int item = -1;
    int pager = 0;

    for (const auto &hit : hits_) {
        if (!hit.contains(x, y)) {
            continue;
        }
        if (hit.kind == candidate::CandidateHit::Kind::Candidate) {
            item = hit.index;
        } else {
            pager = hit.kind == candidate::CandidateHit::Kind::PageNext ? 1 : -1;
        }
        break;
    }

    if (item == content_.hovered_item && pager == content_.hovered_pager) {
        return;
    }
    content_.hovered_item = item;
    content_.hovered_pager = pager;
    repaint(false, caret_x_, caret_y_, caret_w_, caret_h_);
}

void CandidateWindow::hide()
{
    content_.items.clear();
    if (shell_) {
        shell_->hide();
    }
}
