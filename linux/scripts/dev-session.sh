#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
#
# Development GUI session for tuning the Linux UI (settings panel, candidate
# window and anything else that needs a real X display).
#
# It starts a virtual X server, a window manager, x11vnc and noVNC so the
# desktop can be opened either from a browser (noVNC) or from any VNC client
# (TigerVNC, RealVNC, Remmina, CrossDesk, ...). Nothing here is part of the
# release install; it only exists for M3/M4 development.
#
# Usage:
#   linux/scripts/dev-session.sh             # start display + VNC + noVNC
#   linux/scripts/dev-session.sh --panel     # ... and open the settings panel
#   linux/scripts/dev-session.sh --status
#   linux/scripts/dev-session.sh --stop
#
# Environment:
#   DISPLAY_NUM   X display to create      (default :99)
#   GEOMETRY      screen size              (default 1440x900)
#   VNC_PORT      VNC port                 (default 5900)
#   WEB_PORT      noVNC http port          (default 6080)
#   VNC_BIND      VNC listen address       (default 127.0.0.1)
#                 set 0.0.0.0 only when the port is not exposed publicly.
#   VNC_PASSWORD  when set, VNC requires it (default: no password)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PROJECT_ROOT="$(cd "$ROOT/.." && pwd)"

DISPLAY_NUM="${DISPLAY_NUM:-:99}"
GEOMETRY="${GEOMETRY:-1440x900}"
VNC_PORT="${VNC_PORT:-5900}"
WEB_PORT="${WEB_PORT:-6080}"
VNC_BIND="${VNC_BIND:-127.0.0.1}"
VNC_PASSWORD="${VNC_PASSWORD:-}"

WEB_ROOT="/usr/share/novnc"
RUNDIR="${XDG_RUNTIME_DIR:-/tmp}/cyime-linux-dev"
PIDFILE="$RUNDIR/pids"
LOGDIR="$RUNDIR/logs"
PANEL_STAMP="$RUNDIR/panel.pid"
TUNNEL_STAMP="$RUNDIR/tunnel.pid"
TUNNEL_LOG="$LOGDIR/tunnel.log"
TUNNEL_HOST="a.pinggy.io"

require() {
    local missing=0 bin
    for bin in "$@"; do
        if ! command -v "$bin" >/dev/null 2>&1; then
            echo "missing: $bin" >&2
            missing=1
        fi
    done
    if (( missing )); then
        echo "install them with:" >&2
        echo "  sudo apt install xvfb openbox x11vnc novnc websockify fonts-noto-cjk xdotool" >&2
        exit 1
    fi
}

vnc_alive() {
    pgrep -f "x11vnc .*$DISPLAY_NUM" >/dev/null 2>&1
}

x_alive() {
    [[ -S "/tmp/.X11-unix/X${DISPLAY_NUM#:}" ]]
}

stop_all() {
    if [[ -f "$PIDFILE" ]]; then
        while read -r pid; do
            [[ -n "$pid" ]] && kill "$pid" 2>/dev/null || true
        done <"$PIDFILE"
        rm -f "$PIDFILE"
    fi
    if [[ -f "$PANEL_STAMP" ]]; then
        kill "$(cat "$PANEL_STAMP")" 2>/dev/null || true
        rm -f "$PANEL_STAMP"
    fi
    if [[ -f "$TUNNEL_STAMP" ]]; then
        kill "$(cat "$TUNNEL_STAMP")" 2>/dev/null || true
        rm -f "$TUNNEL_STAMP"
    fi
    pkill -f "Xvfb $DISPLAY_NUM " 2>/dev/null || true
    echo "stopped display $DISPLAY_NUM"
}

status() {
    if x_alive; then
        echo "display : $DISPLAY_NUM running"
    else
        echo "display : $DISPLAY_NUM stopped"
    fi
    if vnc_alive; then
        echo "vnc     : $VNC_BIND:$VNC_PORT running"
    else
        echo "vnc     : $VNC_BIND:$VNC_PORT stopped"
    fi
    echo "web     : http://127.0.0.1:$WEB_PORT/vnc.html"
    if [[ -f "$PANEL_STAMP" ]] && kill -0 "$(cat "$PANEL_STAMP")" 2>/dev/null; then
        echo "panel   : running (pid $(cat "$PANEL_STAMP"))"
    else
        echo "panel   : stopped"
    fi
    if [[ -f "$TUNNEL_STAMP" ]] && kill -0 "$(cat "$TUNNEL_STAMP")" 2>/dev/null; then
        echo "tunnel  : $(tunnel_url) (pid $(cat "$TUNNEL_STAMP"))"
    else
        echo "tunnel  : stopped"
    fi
}

tunnel_url() {
    grep -Eo "https://[a-z0-9.-]+pinggy\.[a-z]+" "$TUNNEL_LOG" 2>/dev/null \
        | grep -v dashboard | tail -1
}

# noVNC over SSH remote forward: works behind NAT and gives an https URL, so a
# browser can reach it without any client install. Free tunnels expire after
# about an hour, so this is a convenience, not a deployment story.
start_tunnel() {
    if [[ -f "$TUNNEL_STAMP" ]] && kill -0 "$(cat "$TUNNEL_STAMP")" 2>/dev/null; then
        echo "tunnel already running: $(tunnel_url)"
        return
    fi
    if [[ -z "$VNC_PASSWORD" ]]; then
        VNC_PASSWORD="$(head -c 9 /dev/urandom | base64 | tr -d '/+=' | cut -c1-10)"
        echo "no VNC_PASSWORD given; generated: $VNC_PASSWORD"
        echo "  (the running x11vnc keeps its old password; restart the session to apply)"
    fi
    # Pinggy prints the assigned URL on the session banner, which is only sent
    # when no -N is used; keep stdin open with a sleeping writer so the remote
    # shell does not get EOF and close the tunnel right away.
    : >"$TUNNEL_LOG"
    ssh -T -p 443 -o StrictHostKeyChecking=accept-new \
        -o UserKnownHostsFile=/dev/null -o ServerAliveInterval=30 \
        -o ExitOnForwardFailure=yes -R 80:localhost:"$WEB_PORT" \
        "nokey@$TUNNEL_HOST" < <(sleep infinity >/dev/null 2>&1) >"$TUNNEL_LOG" 2>&1 &
    echo $! >"$TUNNEL_STAMP"
    for _ in $(seq 1 40); do
        if [[ -n "$(tunnel_url)" ]]; then
            break
        fi
        sleep 0.5
    done
    local url
    url="$(tunnel_url)"
    if [[ -z "$url" ]]; then
        echo "tunnel did not come up, see $TUNNEL_LOG" >&2
        return 1
    fi
    echo "public URL: $url/vnc.html?autoconnect=1&resize=scale"
    echo "  expires after ~60 min; rerun with --tunnel to renew"
}

TUNNEL=0
PANEL=0
RELOAD=0
for arg in "$@"; do
    case "$arg" in
        --stop) stop_all; exit 0 ;;
        --status) status; exit 0 ;;
        --panel) PANEL=1 ;;
        --reload) PANEL=1; RELOAD=1 ;;
        --tunnel) TUNNEL=1 ;;
        *) echo "unknown option: $arg" >&2; exit 2 ;;
    esac
done

require Xvfb openbox x11vnc websockify gjs
mkdir -p "$RUNDIR" "$LOGDIR"

if x_alive; then
    echo "display $DISPLAY_NUM already running; reusing it"
else
    Xvfb "$DISPLAY_NUM" -screen 0 "${GEOMETRY}x24" -dpi 96 -nolisten tcp \
        >"$LOGDIR/xvfb.log" 2>&1 &
    echo $! >>"$PIDFILE"
    for _ in $(seq 1 50); do
        x_alive && break
        sleep 0.1
    done
    if ! x_alive; then
        echo "Xvfb failed to start, see $LOGDIR/xvfb.log" >&2
        exit 1
    fi
    echo "started Xvfb $DISPLAY_NUM (${GEOMETRY})"
fi

export DISPLAY="$DISPLAY_NUM"

# A window manager is needed for focus, stacking and window activation; the
# settings panel uses CSD so it will not get extra decorations from openbox.
if ! pgrep -f "^openbox" >/dev/null 2>&1; then
    openbox >"$LOGDIR/openbox.log" 2>&1 &
    echo $! >>"$PIDFILE"
fi

if vnc_alive; then
    echo "x11vnc already running on port $VNC_PORT"
else
    vnc_args=(-display "$DISPLAY_NUM" -rfbport "$VNC_PORT" -forever -shared
              -noxdamage -repeat -nolookup)
    if [[ -n "$VNC_PASSWORD" ]]; then
        vnc_args+=(-passwd "$VNC_PASSWORD")
    else
        vnc_args+=(-nopw)
    fi
    if [[ "$VNC_BIND" == "127.0.0.1" || "$VNC_BIND" == "localhost" ]]; then
        vnc_args+=(-localhost)
    fi
    x11vnc "${vnc_args[@]}" >"$LOGDIR/x11vnc.log" 2>&1 &
    echo $! >>"$PIDFILE"
    echo "started x11vnc on $VNC_BIND:$VNC_PORT"
fi

if ! pgrep -f "websockify .*$WEB_PORT" >/dev/null 2>&1; then
    websockify --web="$WEB_ROOT" "$WEB_PORT" "127.0.0.1:$VNC_PORT" \
        >"$LOGDIR/websockify.log" 2>&1 &
    echo $! >>"$PIDFILE"
    echo "started noVNC on http://127.0.0.1:$WEB_PORT/vnc.html"
fi

if (( PANEL )); then
    # gjs loads main.js and style.css once at startup, so edits need a restart.
    if (( RELOAD )) && [[ -f "$PANEL_STAMP" ]] \
        && kill -0 "$(cat "$PANEL_STAMP")" 2>/dev/null; then
        kill "$(cat "$PANEL_STAMP")" 2>/dev/null || true
        for _ in $(seq 1 30); do
            kill -0 "$(cat "$PANEL_STAMP")" 2>/dev/null || break
            sleep 0.1
        done
        rm -f "$PANEL_STAMP"
        echo "stopped old settings panel"
    fi
    if [[ -f "$PANEL_STAMP" ]] && kill -0 "$(cat "$PANEL_STAMP")" 2>/dev/null; then
        echo "settings panel already running (pid $(cat "$PANEL_STAMP"))"
    else
        CYIME_ENGINE="$PROJECT_ROOT/build/cyime-linux-engine" \
            gjs -m "$ROOT/settings/main.js" >"$LOGDIR/panel.log" 2>&1 &
        echo $! >"$PANEL_STAMP"
        echo "started settings panel (log: $LOGDIR/panel.log)"
    fi
fi

if (( TUNNEL )); then
    start_tunnel
fi

cat <<EOF

session ready
  browser : http://127.0.0.1:$WEB_PORT/vnc.html   (noVNC, then "Connect")
  vnc     : vnc://$VNC_BIND:$VNC_PORT
  display : DISPLAY=$DISPLAY_NUM
  logs    : $LOGDIR

next steps
  settings panel : CYIME_ENGINE=$PROJECT_ROOT/build/cyime-linux-engine gjs -m $ROOT/settings/main.js
  screenshot     : DISPLAY=$DISPLAY_NUM scrot -o /tmp/cyime.png
  stop session   : linux/scripts/dev-session.sh --stop
EOF
