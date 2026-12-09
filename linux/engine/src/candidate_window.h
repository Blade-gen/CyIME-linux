// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <gtkmm.h>

#include <functional>
#include <vector>

#include "rime_engine.h"

class CandidateWindow {
public:
    CandidateWindow();

    void update(const RimeKeyResult &result, int x, int y, int w, int h);
    void hide();
    void apply_style(int font_size, const std::string &accent,
                     const std::string &background,
                     const std::string &selected_background,
                     const std::string &text_color);
    void apply_candidate_options(bool show_comment, const std::string &position);
    void set_select_handler(std::function<void(int)> handler);
    void set_page_handler(std::function<void(bool)> handler);

private:
    void position(int x, int y, int w, int h);

    Gtk::Window window_{Gtk::WINDOW_POPUP};
    Gtk::Box root_{Gtk::ORIENTATION_VERTICAL};
    Gtk::Box bar_{Gtk::ORIENTATION_HORIZONTAL};
    Gtk::Box pager_{Gtk::ORIENTATION_HORIZONTAL};
    Gtk::EventBox *prev_ = nullptr;
    Gtk::EventBox *next_ = nullptr;
    Gtk::Label *prev_label_ = nullptr;
    Gtk::Label *next_label_ = nullptr;
    std::vector<Gtk::EventBox *> items_;
    std::vector<Gtk::Label *> labels_;
    std::function<void(int)> select_handler_;
    std::function<void(bool)> page_handler_;
    Glib::RefPtr<Gtk::CssProvider> css_;
    int font_size_ = 17;
    std::string accent_ = "#454545";
    bool show_comment_ = false;
    bool comment_below_ = true;
    std::string background_ = "#e8e8ea";
    std::string selected_background_ = "#ffffff";
    std::string text_color_ = "#202020";
    sigc::connection position_conn_;
};
