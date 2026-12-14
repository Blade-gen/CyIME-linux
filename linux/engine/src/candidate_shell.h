// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <functional>
#include <memory>
#include <vector>

#include "candidate_model.h"
#include "candidate_renderer.h"

namespace candidate {

// A platform window that shows a rendered bitmap and reports pointer presses.
//
// The interface knows nothing about Rime or GTK: a shell receives pixels plus
// hit rectangles and places them under the caret. GTK3 implements it today;
// an XCB shell (lighter, no toolkit in the input path) and a Wayland surface
// can be added later without touching the engine or the renderer.
class Shell {
public:
    virtual ~Shell() = default;

    // Places the popup under the caret rectangle. Coordinates are X11 root
    // pixels as reported by IBus; `w`/`h` describe the caret.
    virtual void show_at(const RenderedCandidate &rendered,
                         int caret_x, int caret_y, int caret_w, int caret_h) = 0;
    virtual void hide() = 0;

    // Replaces the bitmap without moving the window (used for hover feedback).
    virtual void update_image(const RenderedCandidate &rendered) = 0;

    // 窗口整体透明度（0.2-1.0），与悬浮工具栏共用同一个设置。
    // 没有合成器的桌面上窗口管理器会忽略它。
    virtual void set_opacity(double opacity) = 0;

    // Reports pointer motion inside the popup, in logical popup coordinates.
    virtual void set_hover_handler(std::function<void(int, int)> handler) = 0;

    // Output scale factor for the monitor containing the given root point.
    // Kept on the shell so the facade does not need GDK/X11.
    virtual int scale_factor(int root_x, int root_y) = 0;

    // Called when a candidate is clicked (index) or the pager is used
    // (true = next page).
    virtual void set_click_handler(std::function<void(int)> handler) = 0;
    virtual void set_page_handler(std::function<void(bool)> handler) = 0;

    // Creates the best shell for the current session. Returns nullptr when no
    // backend is available.
    static std::unique_ptr<Shell> create();
};

}  // namespace candidate
