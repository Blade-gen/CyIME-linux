// SPDX-License-Identifier: GPL-3.0-only

#include "candidate_window.h"

#include <gtk/gtk.h>

#include <algorithm>
#include <string>
#include <utility>

namespace {
constexpr int kMaxCandidates = 10;
constexpr int kGap = 4;
}  // namespace

CandidateWindow::CandidateWindow()
{
    window_.set_decorated(false);
    window_.set_resizable(false);
    window_.set_skip_taskbar_hint(true);
    window_.set_skip_pager_hint(true);
    window_.set_accept_focus(false);
    window_.set_focus_on_map(false);
    window_.set_keep_above(true);
    window_.set_app_paintable(true);
    window_.set_type_hint(Gdk::WINDOW_TYPE_HINT_POPUP_MENU);
    window_.set_name("cyime-candidate-window");

    if (auto screen = window_.get_screen()) {
        if (auto visual = screen->get_rgba_visual()) {
            gtk_widget_set_visual(GTK_WIDGET(window_.gobj()), visual->gobj());
        }
        css_ = Gtk::CssProvider::create();
        apply_style(17, "#454545", "#e8e8ea", "#ffffff", "#202020");
        Gtk::StyleContext::add_provider_for_screen(
            screen, css_, GTK_STYLE_PROVIDER_PRIORITY_APPLICATION);
    }

    root_.get_style_context()->add_class("cyime-candidate-box");
    root_.pack_start(bar_, Gtk::PACK_SHRINK);
    bar_.set_spacing(4);
    pager_.set_spacing(1);
    prev_ = Gtk::manage(new Gtk::EventBox());
    next_ = Gtk::manage(new Gtk::EventBox());
    prev_label_ = Gtk::manage(new Gtk::Label("‹"));
    next_label_ = Gtk::manage(new Gtk::Label("›"));
    for (auto *box : {prev_, next_}) {
        box->get_style_context()->add_class("cyime-pager-arrow");
        box->set_can_focus(false);
        box->set_events(Gdk::BUTTON_PRESS_MASK);
        box->set_size_request(20, 20);
        box->show();
    }
    for (auto *label : {prev_label_, next_label_}) {
        label->get_style_context()->add_class("cyime-pager-arrow");
        label->set_can_focus(false);
        label->show();
    }
    prev_->add(*prev_label_);
    next_->add(*next_label_);
    prev_->set_tooltip_text("上一页");
    next_->set_tooltip_text("下一页");
    prev_->signal_button_press_event().connect([this](GdkEventButton *event) {
        if (event->button == 1 && page_handler_ && prev_->get_sensitive()) {
            page_handler_(true);
            return true;
        }
        return false;
    });
    next_->signal_button_press_event().connect([this](GdkEventButton *event) {
        if (event->button == 1 && page_handler_ && next_->get_sensitive()) {
            page_handler_(false);
            return true;
        }
        return false;
    });
    pager_.pack_start(*prev_, Gtk::PACK_SHRINK);
    pager_.pack_start(*next_, Gtk::PACK_SHRINK);
    pager_.show();
    bar_.pack_end(pager_, Gtk::PACK_SHRINK);

    for (int i = 0; i < kMaxCandidates; ++i) {
        auto *item = Gtk::manage(new Gtk::EventBox());
        auto *label = Gtk::manage(new Gtk::Label());
        label->set_xalign(0.0f);
        label->get_style_context()->add_class("cyime-candidate-label");
        item->get_style_context()->add_class("cyime-candidate-item");
        item->set_margin_left(2);
        item->set_margin_right(2);
        label->set_margin_left(4);
        label->set_margin_right(4);
        item->add(*label);
        item->set_can_focus(false);
        item->set_events(Gdk::BUTTON_PRESS_MASK);
        item->signal_button_press_event().connect(
            [this, i](GdkEventButton *event) {
                if (event->button == 1 && select_handler_) {
                    select_handler_(i);
                    return true;
                }
                return false;
            });
        bar_.pack_start(*item, Gtk::PACK_SHRINK);
        item->show();
        label->show();
        item->hide();
        items_.push_back(item);
        labels_.push_back(label);
    }

    root_.show();
    bar_.show();
    window_.add(root_);
    window_.set_visible(false);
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
    show_comment_ = show_comment;
    comment_below_ = position != "right";
}

void CandidateWindow::apply_style(int font_size, const std::string &accent,
                                  const std::string &background,
                                  const std::string &selected_background,
                                  const std::string &text_color)
{
    font_size_ = std::clamp(font_size, 10, 40);
    accent_ = accent;
    background_ = background;
    selected_background_ = selected_background;
    text_color_ = text_color;
    if (!css_) {
        return;
    }

    const std::string css = R"(
.cyime-candidate-box {
  background-color: )" + background_ + R"(;
  border: 1px solid rgba(0, 0, 0, 0.12);
  border-radius: 10px;
  padding: 6px;
}
.cyime-candidate-item {
  padding: 4px 8px;
  border-radius: 6px;
}
.cyime-candidate-item.selected {
  background-color: )" + selected_background_ + R"(;
}
.cyime-candidate-item:hover {
  background-color: rgba(0, 0, 0, 0.06);
}
.cyime-candidate-label {
  font-size: )" + std::to_string(font_size_) + R"(px;
  color: )" + text_color_ + R"(;
}
.cyime-candidate-label.selected {
  color: )" + accent_ + R"(;
}
.cyime-pager-arrow {
  font-size: )" + std::to_string(std::max(12, font_size_ - 2)) + R"(px;
  color: #746b80;
  padding: 0;
  min-width: 0;
  min-height: 0;
  border: none;
  background: transparent;
  box-shadow: none;
  border-radius: 6px;
}
.cyime-pager-arrow:hover {
  color: )" + accent_ + R"(;
  background-color: rgba(0, 0, 0, 0.06);
}
.cyime-pager-arrow:disabled {
  color: rgba(116, 107, 128, 0.35);
}
)";
    css_->load_from_data(css);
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

    for (std::size_t i = 0; i < items_.size(); ++i) {
        const bool used = i < result.candidates.size();
        items_[i]->set_visible(used);
        if (!used) {
            continue;
        }

        const auto &candidate = result.candidates[i];
        std::string text = std::to_string(i + 1) + " " + candidate.text;
        if (show_comment_ && !candidate.comment.empty()) {
            text += comment_below_ ? "\n" + candidate.comment
                                   : "  " + candidate.comment;
        }
        labels_[i]->set_text(text);
        labels_[i]->set_justify(comment_below_ ? Gtk::JUSTIFY_CENTER
                                               : Gtk::JUSTIFY_LEFT);

        auto context = items_[i]->get_style_context();
        auto label_context = labels_[i]->get_style_context();
        if (static_cast<int>(i) == result.highlighted) {
            context->add_class("selected");
            label_context->add_class("selected");
        } else {
            context->remove_class("selected");
            label_context->remove_class("selected");
        }
        if (!candidate.comment.empty()) {
            items_[i]->set_tooltip_text(candidate.comment);
        } else {
            items_[i]->set_has_tooltip(false);
        }
    }

    const bool has_prev = result.page_no > 0;
    const bool has_next = !result.is_last_page;
    prev_->set_sensitive(has_prev);
    next_->set_sensitive(has_next);

    window_.show();
    if (position_conn_) {
        position_conn_.disconnect();
    }
    position_conn_ = Glib::signal_idle().connect([this, x, y, w, h]() {
        Gtk::Requisition minimum;
        Gtk::Requisition natural;
        window_.get_preferred_size(minimum, natural);
        window_.resize(std::max(1, natural.width), std::max(1, natural.height));
        position(x, y, w, h);
        return false;
    });
}

void CandidateWindow::hide()
{
    window_.hide();
}

void CandidateWindow::position(int x, int y, int w, int h)
{
    (void)w;
    auto screen = window_.get_screen();
    if (!screen) {
        return;
    }

    const int monitor = screen->get_monitor_at_point(x, y);
    const int scale = std::max(1, screen->get_monitor_scale_factor(monitor));
    if (scale > 1) {
        // IBus reports X11 root coordinates, while Gtk::Window::move() and
        // Gdk::Rectangle use application (logical) pixels.
        x /= scale;
        y /= scale;
        w /= scale;
        h /= scale;
    }
    const Gdk::Rectangle area = screen->get_monitor_workarea(monitor);
    if (area.get_width() <= 0 || area.get_height() <= 0) {
        window_.move(x, y + h + kGap);
        return;
    }

    Gtk::Requisition minimum;
    Gtk::Requisition natural;
    window_.get_preferred_size(minimum, natural);
    const int width = std::max(1, natural.width);
    const int height = std::max(1, natural.height);

    int px = x;
    int py = y + h + kGap;
    if (py + height > area.get_y() + area.get_height()) {
        py = y - height - kGap;
    }

    px = std::clamp(px, area.get_x(),
                    std::max(area.get_x(),
                             area.get_x() + area.get_width() - width));
    py = std::clamp(py, area.get_y(),
                    std::max(area.get_y(),
                             area.get_y() + area.get_height() - height));

    window_.move(px, py);
    window_.raise();
}
