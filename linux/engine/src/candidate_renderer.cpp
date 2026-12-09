// SPDX-License-Identifier: GPL-3.0-only

#include "candidate_renderer.h"

#include <pango/pangocairo.h>

#include <algorithm>
#include <cmath>
#include <cstring>
#include <string>

namespace candidate {
namespace {

// Geometry lifted from the CSS the GTK version used, so the two renderers look
// the same while we migrate.
constexpr double kBoxRadius = 10.0;
constexpr double kBoxPadding = 6.0;
constexpr double kItemPadX = 8.0;
constexpr double kItemPadY = 4.0;
constexpr double kItemRadius = 6.0;
constexpr double kItemGap = 2.0;
constexpr double kBorderWidth = 1.0;

struct Rgba {
    double r = 0, g = 0, b = 0, a = 1;
};

Rgba parse_color(const std::string &value, double alpha = 1.0)
{
    Rgba out;
    out.a = alpha;
    if (value.size() == 7 && value.front() == '#') {
        const auto hex = [&](int i) {
            return std::strtol(value.substr(i, 2).c_str(), nullptr, 16) / 255.0;
        };
        out.r = hex(1);
        out.g = hex(3);
        out.b = hex(5);
    }
    return out;
}

void set_source(cairo_t *cr, const Rgba &c)
{
    cairo_set_source_rgba(cr, c.r, c.g, c.b, c.a);
}

void rounded_rect(cairo_t *cr, double x, double y, double w, double h, double r)
{
    const double radius = std::min({r, w / 2.0, h / 2.0});
    cairo_new_sub_path(cr);
    cairo_arc(cr, x + w - radius, y + radius, radius, -M_PI / 2, 0);
    cairo_arc(cr, x + w - radius, y + h - radius, radius, 0, M_PI / 2);
    cairo_arc(cr, x + radius, y + h - radius, radius, M_PI / 2, M_PI);
    cairo_arc(cr, x + radius, y + radius, radius, M_PI, 3 * M_PI / 2);
    cairo_close_path(cr);
}

struct Measured {
    int width = 0;
    int height = 0;
};

// A layout needs a cairo target; measure on a throwaway surface first, then
// allocate the real one at the computed size.
PangoLayout *make_layout(cairo_t *cr, const CandidateStyle &style,
                         PangoAlignment align)
{
    PangoLayout *layout = pango_cairo_create_layout(cr);
    // pango_layout_set_font_description() copies, so the local description is
    // ours to free; the layout keeps its own reference.
    PangoFontDescription *desc = pango_font_description_from_string("Sans");
    // set_size() is in POINTS (1/72"), which made an "18px" setting render at
    // 24px on a 96 DPI desktop. absolute_size is in device units and follows the
    // cairo CTM, so it is the pixel value the user actually configured.
    pango_font_description_set_absolute_size(desc, style.font_size * PANGO_SCALE);
    pango_layout_set_font_description(layout, desc);
    pango_font_description_free(desc);
    pango_layout_set_alignment(layout, align);
    return layout;
}

std::string item_text(const CandidateItem &item, std::size_t index,
                      const CandidateStyle &style)
{
    std::string text = std::to_string(index + 1) + " " + item.text;
    if (style.show_comment && !item.comment.empty()) {
        text += style.comment_below ? "\n" + item.comment
                                    : "  " + item.comment;
    }
    return text;
}

}  // namespace

RenderedCandidate render(const CandidateContent &content,
                         const CandidateStyle &style,
                         int scale)
{
    RenderedCandidate result;
    result.scale = std::max(1, scale);
    if (content.items.empty()) {
        return result;
    }

    // --- measure -----------------------------------------------------------
    cairo_surface_t *probe =
        cairo_image_surface_create(CAIRO_FORMAT_ARGB32, 1, 1);
    cairo_t *pcr = cairo_create(probe);

    const PangoAlignment align =
        style.comment_below ? PANGO_ALIGN_CENTER : PANGO_ALIGN_LEFT;

    std::vector<Measured> sizes;
    sizes.reserve(content.items.size());
    int bar_height = 0;
    int total_width = static_cast<int>(kBoxPadding * 2);

    for (std::size_t i = 0; i < content.items.size(); ++i) {
        PangoLayout *layout = make_layout(pcr, style, align);
        pango_layout_set_text(layout, item_text(content.items[i], i, style).c_str(), -1);

        int text_width = 0;
        int text_height = 0;
        pango_layout_get_pixel_size(layout, &text_width, &text_height);

        Measured m;
        m.width = text_width + static_cast<int>(kItemPadX * 2);
        m.height = text_height + static_cast<int>(kItemPadY * 2);
        sizes.push_back(m);
        bar_height = std::max(bar_height, m.height);
        total_width += m.width + static_cast<int>(kItemGap);

        g_object_unref(layout);
    }

    // Pager arrows sit at the end of the bar.
    PangoLayout *pager = make_layout(pcr, style, PANGO_ALIGN_LEFT);
    pango_layout_set_text(pager, "‹ ›", -1);
    int pager_width = 0;
    int pager_height = 0;
    pango_layout_get_pixel_size(pager, &pager_width, &pager_height);
    g_object_unref(pager);

    const int arrow_width = std::max(pager_width / 2, 14) + 8;
    total_width += arrow_width * 2 + static_cast<int>(kBoxPadding * 2);
    bar_height = std::max(bar_height, pager_height + static_cast<int>(kItemPadY * 2));

    result.width = total_width;
    result.height = bar_height + static_cast<int>(kBoxPadding * 2);

    cairo_destroy(pcr);
    cairo_surface_destroy(probe);

    // --- draw --------------------------------------------------------------
    result.surface = cairo_image_surface_create(
        CAIRO_FORMAT_ARGB32, result.width * result.scale,
        result.height * result.scale);
    cairo_t *cr = cairo_create(result.surface);
    cairo_scale(cr, result.scale, result.scale);
    cairo_set_antialias(cr, CAIRO_ANTIALIAS_BEST);

    // Popup background + hairline border.
    rounded_rect(cr, kBorderWidth / 2.0, kBorderWidth / 2.0,
                 result.width - kBorderWidth, result.height - kBorderWidth,
                 kBoxRadius);
    set_source(cr, parse_color(style.background));
    cairo_fill_preserve(cr);
    set_source(cr, parse_color("#000000", 0.12));
    cairo_set_line_width(cr, kBorderWidth);
    cairo_stroke(cr);

    const Rgba text_color = parse_color(style.text_color);
    const Rgba accent = parse_color(style.accent);
    const Rgba selected_bg = parse_color(style.selected_background);

    double cursor_x = kBoxPadding;

    for (std::size_t i = 0; i < content.items.size(); ++i) {
        const double item_x = cursor_x;
        const double item_y = kBoxPadding;
        const double item_w = sizes[i].width;
        const double item_h = bar_height;

        const bool selected = static_cast<int>(i) == content.highlighted;
        const bool hovered = static_cast<int>(i) == content.hovered_item;

        if (selected || hovered) {
            rounded_rect(cr, item_x, item_y, item_w, item_h, kItemRadius);
            if (selected) {
                set_source(cr, selected_bg);
            } else {
                set_source(cr, parse_color("#000000", 0.06));
            }
            cairo_fill(cr);
        }

        PangoLayout *layout = make_layout(cr, style, align);
        pango_layout_set_text(
            layout, item_text(content.items[i], i, style).c_str(), -1);
        set_source(cr, selected ? accent : text_color);
        cairo_move_to(cr, item_x + (item_w - sizes[i].width) / 2.0 + kItemPadX,
                      item_y + (item_h - sizes[i].height) / 2.0 + kItemPadY);
        pango_cairo_show_layout(cr, layout);
        g_object_unref(layout);

        CandidateHit hit;
        hit.kind = CandidateHit::Kind::Candidate;
        hit.index = static_cast<int>(i);
        hit.x = static_cast<int>(item_x);
        hit.y = static_cast<int>(item_y);
        hit.width = static_cast<int>(item_w);
        hit.height = static_cast<int>(item_h);
        result.hits.push_back(hit);

        cursor_x += item_w + kItemGap;
    }

    // Pager arrows.
    auto draw_arrow = [&](const char *glyph, double x, bool enabled,
                          bool hovered, CandidateHit::Kind kind) {
        if (hovered && enabled) {
            rounded_rect(cr, x, kBoxPadding, arrow_width, bar_height, kItemRadius);
            set_source(cr, parse_color("#000000", 0.06));
            cairo_fill(cr);
        }

        PangoLayout *layout = make_layout(cr, style, PANGO_ALIGN_LEFT);
        PangoFontDescription *small = pango_font_description_from_string("Sans");
        pango_font_description_set_absolute_size(
            small, std::max(12, style.font_size - 2) * PANGO_SCALE);
        pango_layout_set_font_description(layout, small);
        pango_font_description_free(small);
        pango_layout_set_text(layout, glyph, -1);
        int w = 0;
        int h = 0;
        pango_layout_get_pixel_size(layout, &w, &h);

        if (!enabled) {
            set_source(cr, parse_color("#746b80", 0.35));
        } else {
            set_source(cr, hovered ? accent : parse_color("#746b80"));
        }
        cairo_move_to(cr, x + (arrow_width - w) / 2.0,
                      kBoxPadding + (bar_height - h) / 2.0);
        pango_cairo_show_layout(cr, layout);
        g_object_unref(layout);

        CandidateHit hit;
        hit.kind = kind;
        hit.x = static_cast<int>(x);
        hit.y = static_cast<int>(kBoxPadding);
        hit.width = arrow_width;
        hit.height = bar_height;
        result.hits.push_back(hit);
    };

    draw_arrow("‹", cursor_x, content.has_prev,
               content.hovered_pager == -1, CandidateHit::Kind::PagePrev);
    cursor_x += arrow_width;
    draw_arrow("›", cursor_x, content.has_next,
               content.hovered_pager == 1, CandidateHit::Kind::PageNext);

    cairo_destroy(cr);
    cairo_surface_flush(result.surface);
    return result;
}

}  // namespace candidate
