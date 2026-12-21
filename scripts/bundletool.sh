#!/usr/bin/env bash
# Use the same verified bundletool in CI and on release machines.
set -euo pipefail
version=1.18.3
sha=a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29
dir="${XDG_CACHE_HOME:-$HOME/.cache}/sumicar"
jar="$dir/bundletool-$version.jar"
matches() {
    [[ -r "$1" ]] && [[ "$(sha256sum "$1" | cut -d' ' -f1)" == "$sha" ]]
}
if ! matches "$jar"; then
    mkdir -p "$dir"
    tmp=$(mktemp "$dir/bundletool.XXXXXXXX")
    trap 'rm -f "$tmp"' EXIT
    curl --fail --silent --show-error --location --retry 2 --max-time 120 \
        "https://github.com/google/bundletool/releases/download/$version/bundletool-all-$version.jar" \
        --output "$tmp"
    matches "$tmp" || { echo "Unexpected bundletool SHA-256" >&2; exit 1; }
    mv "$tmp" "$jar"
fi
echo "$jar"
