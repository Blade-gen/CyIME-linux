#!/bin/sh
# Install or remove an upstream Rime scheme package (雾凇拼音 / rime-ice).
#
# Rime resolves files from the user directory before the system one, so an
# upstream scheme package can be dropped into ~/.local/share/cyime-linux/rime
# without touching /usr/share/rime-data or needing root.
#
# Usage:
#   fetch-schemes.sh [--tag TAG] [--list] [--uninstall] [--yes]
#
# The pinned tag and its checksum are recorded below. Bumping the scheme means
# updating both. Nothing is installed without showing the download first.
set -eu

SCHEME_NAME="rime-ice"
SCHEME_TITLE="雾凇拼音 (rime-ice)"
DEFAULT_TAG="2026.06.30"
# sha256 of the GitHub tarball for DEFAULT_TAG; verified before unpacking.
DEFAULT_SHA256="ae1d8af6f4525e2454dd0afc7f583833d5a534e22889fb31ad62bace92fa1177"

DATA_HOME="${XDG_DATA_HOME:-$HOME/.local/share}"
RIME_DIR="$DATA_HOME/cyime-linux/rime"
STAMP="$RIME_DIR/.cyime-scheme-$SCHEME_NAME"

# Only these paths are copied: the repository also carries CI config, docs and
# generated build output that would just be dead weight in the user directory.
# `others/` is excluded: it only holds examples, docs and patch templates.
# `radical_pinyin` must stay — the double-pinyin schemas use it as a reverse
# lookup table and by the 部件拆字 lua filter, so dropping it makes those
# schemas warn on every build.
KEEP="cn_dicts en_dicts lua opencc custom_phrase.txt
      rime_ice.dict.yaml rime_ice.schema.yaml
      radical_pinyin.dict.yaml radical_pinyin.schema.yaml
      t9.schema.yaml
      double_pinyin.schema.yaml double_pinyin_abc.schema.yaml
      double_pinyin_flypy.schema.yaml double_pinyin_jiajia.schema.yaml
      double_pinyin_mspy.schema.yaml double_pinyin_sogou.schema.yaml
      double_pinyin_ziguang.schema.yaml
      melt_eng.dict.yaml melt_eng.schema.yaml
      symbols_v.yaml symbols_caps_v.yaml default.yaml LICENSE"

TAG="$DEFAULT_TAG"
SHA256="$DEFAULT_SHA256"
UNINSTALL=0
ASSUME_YES=0

usage() {
    sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'
    cat <<EOF

Current:
  scheme   $SCHEME_TITLE
  tag      $TAG
  target   $RIME_DIR
EOF
}

while [ $# -gt 0 ]; do
    case "$1" in
        --tag)       TAG="$2"; SHA256=""; shift 2 ;;
        --sha256)    SHA256="$2"; shift 2 ;;
        --uninstall) UNINSTALL=1; shift ;;
        --yes|-y)    ASSUME_YES=1; shift ;;
        --list)
            printf '%-12s %s\n' "$TAG" "$SCHEME_TITLE"
            exit 0 ;;
        -h|--help)   usage; exit 0 ;;
        *) echo "unknown option: $1" >&2; exit 2 ;;
    esac
done

if [ "$UNINSTALL" -eq 1 ]; then
    if [ ! -f "$STAMP" ]; then
        echo "$SCHEME_TITLE is not installed under $RIME_DIR" >&2
        exit 1
    fi
    # Remove only what we installed; anything the user added stays.
    for item in $KEEP; do
        rm -rf "$RIME_DIR/$item"
    done
    rm -rf "$RIME_DIR/build"
    rm -f "$STAMP"
    echo "removed $SCHEME_TITLE from $RIME_DIR"
    echo "note: other schemes may still be listed in $RIME_DIR/default.yaml"
    exit 0
fi

if [ "$ASSUME_YES" -eq 0 ]; then
    cat <<EOF
Will install $SCHEME_TITLE
  tag     $TAG
  url     https://codeload.github.com/iDvel/rime-ice/tar.gz/refs/tags/$TAG
  target  $RIME_DIR
  approx  17 MB download, 50 MB on disk

Existing files with the same names in the target directory will be replaced.
EOF
    printf 'Continue? [y/N] '
    read -r answer
    case "$answer" in y|Y|yes|YES) ;; *) echo "aborted"; exit 1 ;; esac
fi

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

URL="https://codeload.github.com/iDvel/rime-ice/tar.gz/refs/tags/$TAG"
echo "==> downloading $TAG"
if ! curl -fsSL -o "$WORK/scheme.tar.gz" "$URL"; then
    echo "download failed: $URL" >&2
    exit 1
fi

if [ -n "$SHA256" ]; then
    actual=$(sha256sum "$WORK/scheme.tar.gz" | cut -d' ' -f1)
    if [ "$actual" != "$SHA256" ]; then
        echo "checksum mismatch for $TAG" >&2
        echo "  expected $SHA256" >&2
        echo "  actual   $actual" >&2
        echo "refusing to install" >&2
        exit 1
    fi
    echo "==> checksum ok"
else
    echo "warning: no checksum pinned for tag $TAG; skipping verification" >&2
fi

echo "==> unpacking"
mkdir -p "$WORK/tree"
tar -xzf "$WORK/scheme.tar.gz" -C "$WORK/tree" --strip-components=1
rm -rf "$WORK/tree/.github" "$WORK/tree/build" "$WORK/tree/others"

install -d "$RIME_DIR"
missing=""
for item in $KEEP; do
    if [ -e "$WORK/tree/$item" ]; then
        cp -a "$WORK/tree/$item" "$RIME_DIR/"
    else
        missing="$missing $item"
    fi
done
if [ -n "$missing" ]; then
    echo "warning: upstream no longer ships:$missing" >&2
fi

{
    echo "scheme=$SCHEME_NAME"
    echo "tag=$TAG"
    echo "sha256=${SHA256:-unverified}"
    echo "installed=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
} > "$STAMP"

echo "==> installed $SCHEME_TITLE into $RIME_DIR"
echo
echo "The scheme is listed in $RIME_DIR/default.yaml."
echo "Open the settings panel, or run:"
echo "  $(dirname "$0")/../build/cyime-linux-engine --schemes"
echo "to see the available input methods."
