// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <cairo/cairo.h>

#include <vector>

#include "candidate_model.h"

// Draws the candidate popup into an image and reports where each clickable
// region ended up. No toolkit types cross this boundary, so the same renderer
// can feed a GTK image, an XCB pixmap or a Wayland buffer.
namespace candidate {

struct RenderedCandidate {
    cairo_surface_t *surface = nullptr;  // device pixels, owned by the caller
    int width = 0;                       // logical pixels
    int height = 0;                      // logical pixels
    int scale = 1;
    std::vector<CandidateHit> hits;      // logical pixels
};

// `scale` is the output scale factor (2 on a HiDPI monitor). The returned
// surface is sized width*scale by height*scale and filled with premultiplied
// ARGB32. Call cairo_surface_destroy() when done.
RenderedCandidate render(const CandidateContent &content,
                         const CandidateStyle &style,
                         int scale);

}  // namespace candidate
