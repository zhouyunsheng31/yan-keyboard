#!/usr/bin/env bash
# Fetch pinned White Frost / Rime Wubi dictionary sources (GPL-3 data; see README).
set -euo pipefail
out=${1:?usage: bash fetch_sources.sh OUT_DIR}
mkdir -p "$out"
cd "$out"
commit=584a9d9a916cbed41265d4e1a7b29d83217c3c98
base="https://raw.githubusercontent.com/gaboolic/rime-wubi-sentence/$commit/cn_dicts_wb"
fetch() {
  local name=$1 hash=$2 url=$3
  if printf '%s  %s\n' "$hash" "$name" | sha256sum --check --status 2>/dev/null; then return; fi
  rm -f -- "$name.part"
  curl --noproxy '*' -fsSL --retry 2 --retry-max-time 330 --connect-timeout 12 --max-time 240 "$url" -o "$name.part"
  printf '%s  %s\n' "$hash" "$name.part" | sha256sum --check
  mv -- "$name.part" "$name"
}
fetch 8105.dict.yaml 95e79420c265e2fd5383b39f7e4b396e6d68aeaf7f430175fb93e970ab649572 "$base/8105.dict.yaml"
fetch 41448.dict.yaml c1361ea651d2398700ac07402f24a9380408dea4dd61193bbd7d7eec6af1ed25 "$base/41448.dict.yaml"
fetch base.dict.yaml 469c4953dc60bff8c2f10d7ac94cc57114af30845bc8d259a19a9ee3ebaf235b "$base/base.dict.yaml"
fetch ext.dict.yaml 7a71d6844bedb10f676e214ac19ae5fc516f670c30b5a86ec5f796eab7eac136 "$base/ext.dict.yaml"
