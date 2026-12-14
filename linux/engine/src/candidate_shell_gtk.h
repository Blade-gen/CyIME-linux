// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <gtkmm.h>

#include <vector>

#include "candidate_shell.h"

namespace candidate {

// GTK3 implementation of Shell: an override-redirect popup holding a single
// image. All drawing happens in the renderer; this class only places the
// surface, tracks the pointer and forwards clicks.
class GtkShell : public Shell {
public:
    GtkShell();
    ~GtkShell() override;

    void show_at(const RenderedCandidate &rendered,
                 int caret_x, int caret_y, int caret_w, int caret_h) override;
    void hide() override;
    void update_image(const RenderedCandidate &rendered) override;
    void set_opacity(double opacity) override;
    void set_click_handler(std::function<void(int)> handler) override;
    void set_page_handler(std::function<void(bool)> handler) override;
    void set_hover_handler(std::function<void(int, int)> handler) override;
    int scale_factor(int root_x, int root_y) override;

private:
    void set_image(const RenderedCandidate &rendered);
    void place(int caret_x, int caret_y, int caret_w, int caret_h);
    const CandidateHit *hit_at(int x, int y) const;
    bool on_button_press(GdkEventButton *event);
    bool on_motion(GdkEventMotion *event);

    Gtk::Window window_{Gtk::WINDOW_POPUP};
    Gtk::EventBox event_box_;
    Gtk::Image image_;

    std::vector<CandidateHit> hits_;
    int width_ = 0;
    int height_ = 0;

    std::function<void(int)> click_handler_;
    std::function<void(bool)> page_handler_;
    std::function<void(int, int)> hover_handler_;
};

}  // namespace candidate
