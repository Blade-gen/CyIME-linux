// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <string>
#include <vector>

namespace candidate {

// Toolkit-free description of what the candidate popup should show.
//
// This header deliberately pulls in no toolkit: the renderer only needs a
// description of the content, and the window shells only need the rendered
// pixels. Keeping the model here is what lets us swap GTK for XCB or a Wayland
// surface without touching the engine.
struct CandidateStyle {
    int font_size = 17;
    std::string accent = "#454545";
    std::string background = "#e8e8ea";
    std::string selected_background = "#ffffff";
    std::string text_color = "#202020";
    bool show_comment = false;
    // Comment under the word (default) or on the same line, to its right.
    bool comment_below = true;
};

struct CandidateItem {
    std::string text;
    std::string comment;
};

struct CandidateContent {
    std::vector<CandidateItem> items;
    int highlighted = -1;
    bool has_prev = false;
    bool has_next = false;
    // Pointer hover, kept here because the renderer draws the highlight and
    // the shell only reports where the pointer is.
    int hovered_item = -1;
    int hovered_pager = 0;  // -1 previous, 1 next, 0 none
};

// Where a pointer press landed. Coordinates are in logical (unscaled) pixels,
// relative to the popup.
struct CandidateHit {
    enum class Kind { Candidate, PagePrev, PageNext };
    Kind kind = Kind::Candidate;
    int index = -1;  // candidate index for Kind::Candidate
    int x = 0;
    int y = 0;
    int width = 0;
    int height = 0;

    bool contains(int px, int py) const
    {
        return px >= x && px < x + width && py >= y && py < y + height;
    }
};

}  // namespace candidate
