// SPDX-License-Identifier: GPL-3.0-only

#include "candidate_renderer.h"

#include <pango/pangocairo.h>

#include <algorithm>
#include <cmath>
#include <cstring>
#include <string>
#include <vector>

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

// 候选注释的字号：比候选小 5px，与设置页预览保持一致。
int comment_font_size(const CandidateStyle &style)
{
    return std::max(9, style.font_size - 5);
}

// 注释的浅灰色，与设置页预览的 #8a8a8a 一致。
constexpr const char *kCommentColor = "#8a8a8a";

// 用「候选字号」量一行文字（不含注释）。
Measured measure_text(cairo_t *cr, const CandidateStyle &style,
                      PangoAlignment align, const std::string &text, int font_size)
{
    PangoLayout *layout = make_layout(cr, style, align);
    if (font_size != style.font_size) {
        PangoFontDescription *desc = pango_font_description_from_string("Sans");
        pango_font_description_set_absolute_size(desc, font_size * PANGO_SCALE);
        pango_layout_set_font_description(layout, desc);
        pango_font_description_free(desc);
    }
    pango_layout_set_text(layout, text.c_str(), -1);
    int w = 0;
    int h = 0;
    pango_layout_get_pixel_size(layout, &w, &h);
    g_object_unref(layout);
    return {w, h};
}

// 自造词角标（小铅笔）的尺寸：约 0.4 倍候选字号，与字之间留约 0.1 字高。
double created_badge_size(int font_size)
{
    return std::max(7.0, font_size * 0.40);
}

double created_badge_gap(int font_size)
{
    return std::max(1.5, font_size * 0.10);
}

// 小铅笔（Material 编辑图标的轮廓，24×24 归一化坐标放大到 size）。
// 画在文字右侧外面，不压字。
void draw_created_badge(cairo_t *cr, double x, double y, double size,
                        const Rgba &color)
{
    cairo_save(cr);
    cairo_translate(cr, x, y);
    cairo_scale(cr, size / 24.0, size / 24.0);
    set_source(cr, color);
    cairo_new_path(cr);
    cairo_move_to(cr, 3.0, 17.25);
    cairo_line_to(cr, 3.0, 21.0);
    cairo_line_to(cr, 6.75, 21.0);
    cairo_line_to(cr, 17.81, 9.94);
    cairo_line_to(cr, 14.06, 6.19);
    cairo_close_path(cr);
    cairo_fill(cr);
    cairo_new_path(cr);
    cairo_move_to(cr, 20.71, 7.04);
    cairo_curve_to(cr, 21.1, 6.65, 21.1, 6.02, 20.71, 5.63);
    cairo_line_to(cr, 18.37, 3.29);
    cairo_curve_to(cr, 17.98, 2.9, 17.35, 2.9, 16.96, 3.29);
    cairo_line_to(cr, 15.13, 5.12);
    cairo_line_to(cr, 18.88, 8.87);
    cairo_close_path(cr);
    cairo_fill(cr);
    cairo_restore(cr);
}

// 一个候选在最终画布上的位置。
struct Placed {
    double x = 0;
    double y = 0;
    double w = 0;
    double h = 0;
};

// 按 style.layout 把候选排进画布，返回每个候选的位置。
//
// 三种排列的关键差别只在「何时换行」与「换行后往哪走」：
//   Horizontal  永不换行，一行排到底
//   Vertical    每个候选独占一行
//   AutoWrap    横排，但累计宽度超过 max_width 时换行（Windows 的默认）
//
// pager（翻页箭头）始终排在所有候选之后，AutoWrap 下也跟随换行。
std::vector<Placed> layout_items(const std::vector<Measured> &sizes,
                                 const CandidateStyle &style,
                                 double arrow_width, double content_width_limit,
                                 double *out_width, double *out_height)
{
    std::vector<Placed> placed(sizes.size());
    double cursor_x = 0;
    double cursor_y = 0;
    double line_height = 0;
    double used_width = 0;

    const bool vertical = style.layout == Layout::Vertical;
    const bool wrap = style.layout == Layout::AutoWrap;

    for (std::size_t i = 0; i < sizes.size(); ++i) {
        const double w = sizes[i].width;
        const double h = sizes[i].height;

        if (vertical) {
            placed[i] = {0, cursor_y, w, h};
            cursor_y += h + kItemGap;
            used_width = std::max(used_width, w);
            continue;
        }

        // 横排 / 自动换行：先判断这一行还放不放得下。
        if (wrap && cursor_x > 0 &&
            cursor_x + w > content_width_limit) {
            cursor_y += line_height + kItemGap;
            cursor_x = 0;
            line_height = 0;
        }

        placed[i] = {cursor_x, cursor_y, w, h};
        cursor_x += w + kItemGap;
        line_height = std::max(line_height, h);
        used_width = std::max(used_width, cursor_x - kItemGap);
    }

    // 翻页箭头接在最后一个候选后面；放不下就另起一行（AutoWrap 时）。
    double arrow_x = cursor_x;
    double arrow_y = cursor_y;
    if (wrap && arrow_x > 0 && arrow_x + arrow_width > content_width_limit) {
        arrow_y += line_height + kItemGap;
        arrow_x = 0;
        line_height = 0;
    }

    *out_width = std::max(used_width, arrow_x + arrow_width);
    *out_height = arrow_y + std::max(line_height, sizes.empty() ? 0.0
                                                                : sizes[0].height);
    return placed;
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
    // 每个候选的注释单独量：注释字号更小，混在一起量会算错行高。
    std::vector<Measured> comments;
    comments.reserve(content.items.size());
    // 「1 」这段序号前缀的宽度。注释在下面时要跳过它、对齐到候选字本身
    // （Windows 的行为），否则注释会跑到序号底下，看着跟候选字错位。
    std::vector<double> prefix_widths;
    prefix_widths.reserve(content.items.size());
    // 自造词角标预留的宽度（含与文字的间距）。不显示角标时为 0。
    std::vector<int> badge_widths;
    badge_widths.reserve(content.items.size());

    const int csize = comment_font_size(style);

    for (std::size_t i = 0; i < content.items.size(); ++i) {
        const std::string prefix = std::to_string(i + 1) + " ";
        const std::string head = prefix + content.items[i].text;
        Measured head_m = measure_text(pcr, style, align, head, style.font_size);

        const Measured prefix_m =
            measure_text(pcr, style, align, prefix, style.font_size);
        prefix_widths.push_back(prefix_m.width);

        const bool has_comment =
            style.show_comment && !content.items[i].comment.empty();
        const bool has_badge =
            style.show_created_badge && content.items[i].learned;
        const int badge_extra =
            has_badge ? static_cast<int>(std::ceil(
                            created_badge_size(style.font_size) +
                            created_badge_gap(style.font_size)))
                      : 0;
        badge_widths.push_back(badge_extra);
        Measured comment_m{0, 0};
        if (has_comment) {
            comment_m = measure_text(pcr, style, align,
                                     content.items[i].comment, csize);
        }
        comments.push_back(comment_m);

        Measured m;
        if (has_comment && style.comment_below) {
            // 上字下注：宽度取「候选字宽度」与「注释宽度」较大者，再加上
            // 序号前缀——注释对齐候选字，所以格子至少要能放下
            // 前缀 + max(候选字, 注释)。
            const int word_w = head_m.width - prefix_m.width;
            m.width = prefix_m.width + std::max(word_w + badge_extra, comment_m.width);
            m.height = head_m.height + comment_m.height + 1;
        } else if (has_comment) {
            // 注释在右边：同一行，中间留 6px。
            m.width = head_m.width + badge_extra + 6 + comment_m.width;
            m.height = std::max(head_m.height, comment_m.height);
        } else {
            m.width = head_m.width + badge_extra;
            m.height = head_m.height;
        }
        m.width += static_cast<int>(kItemPadX * 2);
        m.height += static_cast<int>(kItemPadY * 2);
        sizes.push_back(m);
    }

    // Pager arrows sit after the candidates.
    PangoLayout *pager = make_layout(pcr, style, PANGO_ALIGN_LEFT);
    pango_layout_set_text(pager, "‹ ›", -1);
    int pager_width = 0;
    int pager_height = 0;
    pango_layout_get_pixel_size(pager, &pager_width, &pager_height);
    g_object_unref(pager);

    const double arrow_width = std::max(pager_width / 2, 14) + 8;

    // AutoWrap / Vertical 的宽度上限扣掉两侧内边距，否则会稳定超出 max_width。
    double limit = 0;
    if (style.max_width > 0 && style.layout != Layout::Horizontal) {
        limit = std::max(static_cast<double>(style.max_width) - kBoxPadding * 2,
                         arrow_width * 2 + 8.0);
    } else if (style.layout == Layout::Horizontal) {
        limit = 1e9;  // 永不换行
    } else {
        limit = 1e9;
    }

    double content_w = 0;
    double content_h = 0;
    std::vector<Placed> placed =
        layout_items(sizes, style, arrow_width * 2, limit, &content_w, &content_h);

    // 最后一行可能只有箭头，高度也要算进去。
    const double last_row_h = std::max(content_h, static_cast<double>(pager_height));

    result.width = static_cast<int>(std::ceil(content_w + kBoxPadding * 2));
    result.height = static_cast<int>(std::ceil(last_row_h + kBoxPadding * 2));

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
    const bool vertical_layout = style.layout == Layout::Vertical;

    for (std::size_t i = 0; i < content.items.size(); ++i) {
        const double item_x = placed[i].x + kBoxPadding;
        const double item_y = placed[i].y + kBoxPadding;
        const double item_w = placed[i].w;
        const double item_h = placed[i].h;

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

        // 候选与注释分两段画：候选用正常字号和文字色，注释用小一号的字号
        // 和浅灰色。原来两者拼进同一个 PangoLayout，字号颜色完全一样，
        // 注释看起来就像正文的一部分。
        const std::string head =
            std::to_string(i + 1) + " " + content.items[i].text;
        const Measured head_m =
            measure_text(cr, style, align, head, style.font_size);
        const bool has_comment =
            style.show_comment && !content.items[i].comment.empty();

        double text_x = item_x + kItemPadX;
        double text_y = item_y + kItemPadY;

        if (has_comment && style.comment_below) {
            // 上字下注：两行整体在格子里垂直居中。
            const double total =
                head_m.height + comments[i].height + 1;
            text_y = item_y + (item_h - total) / 2.0;
        } else {
            text_y = item_y + (item_h - head_m.height) / 2.0;
        }
        // 注释在右边时按候选文字宽度往后排；在下面时与文字左对齐。
        const double centered_head_width = head_m.width + badge_widths[i];
        const double head_x =
            (style.comment_below && !vertical_layout)
                ? item_x + (item_w - centered_head_width) / 2.0
                : text_x;

        PangoLayout *layout = make_layout(cr, style, align);
        pango_layout_set_text(layout, head.c_str(), -1);
        set_source(cr, selected ? accent : text_color);
        cairo_move_to(cr, head_x, text_y);
        pango_cairo_show_layout(cr, layout);
        g_object_unref(layout);

        if (style.show_created_badge && content.items[i].learned) {
            // 画在字右上方、字外面一点（Android 同款：不压字、不挤行高）。
            const double badge_size = created_badge_size(style.font_size);
            const double badge_x = head_x + head_m.width +
                                   created_badge_gap(style.font_size);
            const double badge_y = text_y + 1.0;
            draw_created_badge(cr, badge_x, badge_y, badge_size, accent);
        }

        if (has_comment) {
            PangoLayout *cl = make_layout(cr, style, align);
            PangoFontDescription *cd = pango_font_description_from_string("Sans");
            pango_font_description_set_absolute_size(
                cd, csize * PANGO_SCALE);
            pango_layout_set_font_description(cl, cd);
            pango_font_description_free(cd);
            pango_layout_set_text(cl, content.items[i].comment.c_str(), -1);
            set_source(cr, parse_color(kCommentColor));
            double cx = head_x;
            double cy = text_y + head_m.height + 1;
            if (!style.comment_below) {
                cx = head_x + head_m.width + badge_widths[i] + 6;
                cy = text_y + (head_m.height - comments[i].height) / 2.0;
            } else {
                // 跳过「1 」序号，让注释左边缘与候选字左边缘对齐——Windows
                // 就是这样，注释落在候选字下面而不是序号下面。
                cx = head_x + prefix_widths[i];
            }
            cairo_move_to(cr, cx, cy);
            pango_cairo_show_layout(cr, cl);
            g_object_unref(cl);
        }

        CandidateHit hit;
        hit.kind = CandidateHit::Kind::Candidate;
        hit.index = static_cast<int>(i);
        hit.x = static_cast<int>(item_x);
        hit.y = static_cast<int>(item_y);
        hit.width = static_cast<int>(item_w);
        hit.height = static_cast<int>(item_h);
        result.hits.push_back(hit);
    }

    // 翻页箭头的起点：最后一个候选之后，必要时换行。
    double arrow_x = 0;
    double arrow_y = 0;
    if (!placed.empty()) {
        const Placed &last = placed.back();
        arrow_x = last.x + last.w + kItemGap;
        arrow_y = last.y;
        // 与 layout_items 里的判断保持一致：放不下就另起一行。
        if (style.layout == Layout::AutoWrap && limit < 1e8 &&
            arrow_x > 0 && arrow_x + arrow_width > limit) {
            double row_bottom = last.y + last.h;
            arrow_y = row_bottom + kItemGap;
            arrow_x = 0;
        }
    }

    // Pager arrows.
    auto draw_arrow = [&](const char *glyph, double x, double y, bool enabled,
                          bool hovered, CandidateHit::Kind kind) {
        const double h = std::max(pager_height + kItemPadY * 2,
                                  placed.empty() ? 0.0 : placed.back().h);
        if (hovered && enabled) {
            rounded_rect(cr, x, y, arrow_width, h, kItemRadius);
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
        int hh = 0;
        pango_layout_get_pixel_size(layout, &w, &hh);

        if (!enabled) {
            set_source(cr, parse_color("#746b80", 0.35));
        } else {
            set_source(cr, hovered ? accent : parse_color("#746b80"));
        }
        cairo_move_to(cr, x + (arrow_width - w) / 2.0,
                      y + (h - hh) / 2.0 + kItemPadY / 2.0);
        pango_cairo_show_layout(cr, layout);
        g_object_unref(layout);

        CandidateHit hit;
        hit.kind = kind;
        hit.x = static_cast<int>(x + kBoxPadding);
        hit.y = static_cast<int>(y + kBoxPadding);
        hit.width = arrow_width;
        hit.height = static_cast<int>(h);
        result.hits.push_back(hit);
    };

    draw_arrow("‹", arrow_x, arrow_y, content.has_prev,
               content.hovered_pager == -1, CandidateHit::Kind::PagePrev);
    draw_arrow("›", arrow_x + arrow_width, arrow_y, content.has_next,
               content.hovered_pager == 1, CandidateHit::Kind::PageNext);

    cairo_destroy(cr);
    cairo_surface_flush(result.surface);
    return result;
}

}  // namespace candidate
