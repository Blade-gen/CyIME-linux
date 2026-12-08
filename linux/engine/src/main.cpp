// SPDX-License-Identifier: GPL-3.0-only
//
// CyIME-linux: unofficial Linux port of CyIME.
// M1 skeleton: IBus engine backed by librime. Candidate rendering is still
// handled by the surrounding IBus panel; the custom GTK3 window arrives in M2.

#include "candidate_window.h"
#include "rime_engine.h"

#include <ibus.h>

#include <cstring>
#include <memory>

typedef struct _CyimeEngine {
    IBusEngine parent;
} CyimeEngine;

typedef struct _CyimeEngineClass {
    IBusEngineClass parent;
} CyimeEngineClass;

G_DEFINE_TYPE(CyimeEngine, cyime_engine, IBUS_TYPE_ENGINE)

static RimeEngine *g_rime = nullptr;
static IBusEngine *g_engine = nullptr;
static std::unique_ptr<CandidateWindow> g_candidate_window;
static int g_cursor_x = 0;
static int g_cursor_y = 0;
static int g_cursor_w = 0;
static int g_cursor_h = 0;

static void apply_result(IBusEngine *engine, const RimeKeyResult &result)
{
    if (!result.commit.empty()) {
        IBusText *text = ibus_text_new_from_string(result.commit.c_str());
        ibus_engine_commit_text(engine, text);
    }

    IBusText *preedit = ibus_text_new_from_string(result.preedit.c_str());
    ibus_engine_update_preedit_text(engine,
                                    preedit,
                                    static_cast<guint>(result.cursor),
                                    result.preedit.empty() ? FALSE : TRUE);

    if (g_candidate_window) {
        g_candidate_window->update(result, g_cursor_x, g_cursor_y,
                                   g_cursor_w, g_cursor_h);
    }
}

static void cyime_engine_init(CyimeEngine *self)
{
    g_engine = IBUS_ENGINE(self);
}

static gboolean cyime_engine_process_key_event(IBusEngine *engine,
                                               guint keyval,
                                               guint keycode,
                                               guint state)
{
    (void)keycode;

    if (g_rime == nullptr) {
        return FALSE;
    }
    if ((state & IBUS_RELEASE_MASK) != 0) {
        return FALSE;
    }

    RimeKeyResult result = g_rime->process_key(keyval, state);
    apply_result(engine, result);
    return result.accepted ? TRUE : FALSE;
}

static void cyime_engine_focus_in(IBusEngine *engine)
{
    (void)engine;
    if (g_rime != nullptr) {
        g_rime->focus_in();
    }
}

static void cyime_engine_focus_out(IBusEngine *engine)
{
    (void)engine;
    if (g_rime != nullptr) {
        g_rime->focus_out();
    }
    if (g_candidate_window) {
        g_candidate_window->hide();
    }
}

static void cyime_engine_reset(IBusEngine *engine)
{
    (void)engine;
    if (g_rime != nullptr) {
        g_rime->reset();
    }
    if (g_candidate_window) {
        g_candidate_window->hide();
    }
}

static void cyime_engine_enable(IBusEngine *engine)
{
    (void)engine;
    if (g_rime != nullptr) {
        g_rime->focus_in();
    }
}

static void cyime_engine_disable(IBusEngine *engine)
{
    (void)engine;
    if (g_rime != nullptr) {
        g_rime->reset();
    }
}

static void cyime_engine_set_cursor_location(IBusEngine *engine,
                                             gint x,
                                             gint y,
                                             gint w,
                                             gint h)
{
    (void)engine;
    g_cursor_x = x;
    g_cursor_y = y;
    g_cursor_w = w;
    g_cursor_h = h;
}

static void cyime_engine_set_capabilities(IBusEngine *engine, guint caps)
{
    (void)engine;
    (void)caps;
}

static void cyime_engine_property_activate(IBusEngine *engine,
                                           const gchar *prop_name,
                                           guint prop_state)
{
    (void)engine;
    (void)prop_name;
    (void)prop_state;
}

static void cyime_engine_candidate_clicked(IBusEngine *engine,
                                           guint index,
                                           guint button,
                                           guint state)
{
    (void)engine;
    (void)index;
    (void)button;
    (void)state;
}

static void cyime_engine_class_init(CyimeEngineClass *klass)
{
    IBusEngineClass *engine_class = IBUS_ENGINE_CLASS(klass);

    engine_class->process_key_event = cyime_engine_process_key_event;
    engine_class->focus_in = cyime_engine_focus_in;
    engine_class->focus_out = cyime_engine_focus_out;
    engine_class->reset = cyime_engine_reset;
    engine_class->enable = cyime_engine_enable;
    engine_class->disable = cyime_engine_disable;
    engine_class->set_cursor_location = cyime_engine_set_cursor_location;
    engine_class->set_capabilities = cyime_engine_set_capabilities;
    engine_class->property_activate = cyime_engine_property_activate;
    engine_class->candidate_clicked = cyime_engine_candidate_clicked;
}

int main(int argc, char **argv)
{
    const bool selftest =
        argc > 1 && std::strcmp(argv[1], "--selftest") == 0;

    if (selftest) {
        ibus_init();
        RimeEngine rime;
        if (!rime.initialize()) {
            return 1;
        }
        return rime.run_selftest() ? 0 : 2;
    }

    Gtk::Main kit(argc, argv);
    ibus_init();

    RimeEngine rime;
    if (!rime.initialize()) {
        return 1;
    }
    g_rime = &rime;

    g_candidate_window = std::make_unique<CandidateWindow>();
    g_candidate_window->set_select_handler([](int index) {
        if (g_rime == nullptr || g_engine == nullptr || index < 0) {
            return;
        }
        RimeKeyResult result =
            g_rime->select_candidate(static_cast<std::size_t>(index));
        apply_result(g_engine, result);
    });
    g_candidate_window->set_page_handler([](bool backward) {
        if (g_rime == nullptr || g_engine == nullptr) {
            return;
        }
        apply_result(g_engine, g_rime->change_page(backward));
    });

    IBusBus *bus = ibus_bus_new();
    if (bus == nullptr || !ibus_bus_is_connected(bus)) {
        g_printerr("cyime-linux-engine: cannot connect to IBus\n");
        return 1;
    }

    GDBusConnection *connection = ibus_bus_get_connection(bus);
    IBusFactory *factory = ibus_factory_new(connection);
    ibus_factory_add_engine(factory, "cyime-linux", cyime_engine_get_type());

    if (ibus_bus_request_name(bus, "org.freedesktop.IBus.CyimeLinux", 0) == 0) {
        g_printerr("cyime-linux-engine: cannot request IBus service name\n");
        return 1;
    }

    kit.run();

    g_candidate_window.reset();
    g_rime = nullptr;
    return 0;
}
