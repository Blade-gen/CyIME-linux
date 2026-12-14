// SPDX-License-Identifier: GPL-3.0-only

#include "candidate_shell_gtk.h"

#include <algorithm>

namespace candidate {
namespace {

constexpr int kGap = 4;

}  // namespace

GtkShell::GtkShell()
{
    window_.set_decorated(false);

    // The renderer paints rounded corners and leaves the outside transparent.
    // Without an RGBA visual the popup still has an opaque theme background, so
    // those corners show up white.
    window_.set_app_paintable(true);
    // gtkmm3 does not expose set_visual() on Gtk::Window, so go through the C
    // API. Without an RGBA visual the compositor has nothing to composite the
    // transparent corners against.
    GdkScreen *gscreen = gtk_widget_get_screen(GTK_WIDGET(window_.gobj()));
    if (gscreen != nullptr) {
        GdkVisual *rgba = gdk_screen_get_rgba_visual(gscreen);
        if (rgba != nullptr) {
            gtk_widget_set_visual(GTK_WIDGET(window_.gobj()), rgba);
        }
    }
    window_.override_background_color(Gdk::RGBA("rgba(0,0,0,0)"));
    event_box_.override_background_color(Gdk::RGBA("rgba(0,0,0,0)"));
    window_.set_skip_pager_hint(true);
    window_.set_skip_taskbar_hint(true);
    window_.set_accept_focus(false);
    window_.set_focus_on_map(false);
    window_.set_resizable(false);
    window_.set_can_focus(false);

    event_box_.set_above_child(true);
    event_box_.add_events(Gdk::BUTTON_PRESS_MASK | Gdk::POINTER_MOTION_MASK);
    event_box_.add(image_);
    window_.add(event_box_);
    window_.set_visible(false);

    event_box_.signal_button_press_event().connect(
        [this](GdkEventButton *event) { return on_button_press(event); });
    event_box_.signal_motion_notify_event().connect(
        [this](GdkEventMotion *event) { return on_motion(event); });
}

GtkShell::~GtkShell() = default;

void GtkShell::set_click_handler(std::function<void(int)> handler)
{
    click_handler_ = std::move(handler);
}

void GtkShell::set_page_handler(std::function<void(bool)> handler)
{
    page_handler_ = std::move(handler);
}

void GtkShell::show_at(const RenderedCandidate &rendered,
                       int caret_x, int caret_y, int caret_w, int caret_h)
{
    if (rendered.surface == nullptr || rendered.width <= 0 || rendered.height <= 0) {
        hide();
        return;
    }

    hits_ = rendered.hits;
    width_ = rendered.width;
    height_ = rendered.height;

    set_image(rendered);

    window_.set_size_request(width_, height_);
    window_.show_all();
    place(caret_x, caret_y, caret_w, caret_h);
}

void GtkShell::update_image(const RenderedCandidate &rendered)
{
    if (rendered.surface == nullptr) {
        return;
    }
    hits_ = rendered.hits;
    set_image(rendered);
}

void GtkShell::set_opacity(double opacity)
{
    // 0.2 是「空闲淡出」的下限；这里不能再低，否则候选窗会看不见。
    window_.set_opacity(std::clamp(opacity, 0.2, 1.0));
}

void GtkShell::set_image(const RenderedCandidate &rendered)
{
    // Hand the cairo surface straight to GtkImage and declare its device scale.
    // Going through a GdkPixbuf loses the scale hint, so on HiDPI the bitmap was
    // drawn at 2x its logical size. GtkImage honours the surface's device scale.
    cairo_surface_set_device_scale(rendered.surface, rendered.scale,
                                   rendered.scale);
    cairo_surface_reference(rendered.surface);
    Cairo::RefPtr<Cairo::Surface> surface(
        new Cairo::Surface(rendered.surface, true));
    image_.set(surface);
}

void GtkShell::hide()
{
    window_.hide();
}

const CandidateHit *GtkShell::hit_at(int x, int y) const
{
    for (const auto &hit : hits_) {
        if (hit.contains(x, y)) {
            return &hit;
        }
    }
    return nullptr;
}

bool GtkShell::on_button_press(GdkEventButton *event)
{
    if (event->button != 1) {
        return false;
    }
    const CandidateHit *hit =
        hit_at(static_cast<int>(event->x), static_cast<int>(event->y));
    if (hit == nullptr) {
        return false;
    }
    if (hit->kind == CandidateHit::Kind::Candidate) {
        if (click_handler_) {
            click_handler_(hit->index);
        }
    } else if (page_handler_) {
        page_handler_(hit->kind == CandidateHit::Kind::PageNext);
    }
    return true;
}

bool GtkShell::on_motion(GdkEventMotion *event)
{
    if (hover_handler_) {
        hover_handler_(static_cast<int>(event->x), static_cast<int>(event->y));
    }
    return false;
}

void GtkShell::set_hover_handler(std::function<void(int, int)> handler)
{
    hover_handler_ = std::move(handler);
}

int GtkShell::scale_factor(int root_x, int root_y)
{
    auto screen = window_.get_screen();
    if (!screen) {
        return 1;
    }
    const int monitor = screen->get_monitor_at_point(root_x, root_y);
    return std::max(1, screen->get_monitor_scale_factor(monitor));
}

void GtkShell::place(int caret_x, int caret_y, int caret_w, int caret_h)
{
    auto screen = window_.get_screen();
    if (!screen) {
        return;
    }

    const int monitor = screen->get_monitor_at_point(caret_x, caret_y);
    const int scale = std::max(1, screen->get_monitor_scale_factor(monitor));
    if (scale > 1) {
        // IBus reports X11 root coordinates; Gtk::Window::move() expects
        // application (logical) pixels.
        caret_x /= scale;
        caret_y /= scale;
        caret_w /= scale;
        caret_h /= scale;
    }

    const Gdk::Rectangle area = screen->get_monitor_workarea(monitor);
    int px = caret_x;
    int py = caret_y + caret_h + kGap;
    if (area.get_width() > 0 && area.get_height() > 0) {
        if (py + height_ > area.get_y() + area.get_height()) {
            py = caret_y - height_ - kGap;
        }
        px = std::clamp(px, area.get_x(),
                        std::max(area.get_x(),
                                 area.get_x() + area.get_width() - width_));
        py = std::clamp(py, area.get_y(),
                        std::max(area.get_y(),
                                 area.get_y() + area.get_height() - height_));
    }

    window_.move(px, py);
    window_.raise();
}

std::unique_ptr<Shell> Shell::create()
{
    return std::make_unique<GtkShell>();
}

}  // namespace candidate
