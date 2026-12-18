#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
usage() {
    echo "Usage: ./release.sh build|prepare | ./release.sh verify|internal|production <AAB>" >&2
    exit 2
}
case "${1:-}" in
    build|prepare) [[ $# == 1 ]] || usage ;;
    verify|internal|production) [[ $# == 2 && -f "$2" ]] || usage ;;
    *) usage ;;
esac
action=$1
args=("action:$action")
if [[ $# == 2 ]]; then
    args+=("aab:$(realpath "$2")")
fi
export PATH="${ANDROID_HOME:-$HOME/Android/Sdk}/cmake/4.1.2/bin:$HOME/.local/share/sumicar/ruby/bin:$PATH"
export BUNDLE_PATH="$PWD/vendor/bundle" FASTLANE_SKIP_UPDATE_CHECK=1 FASTLANE_OPT_OUT=1 GIT_TERMINAL_PROMPT=0
export SUPPLY_JSON_KEY="${SUPPLY_JSON_KEY:-$HOME/.android/play-service-account.json}"
export SUMICAR_KEY_DIR="${SUMICAR_KEY_DIR:-$HOME/.android/fermata-upload}"
: "${BUNDLETOOL_JAR:?Set BUNDLETOOL_JAR to the bundletool JAR path}"
[[ -r "$BUNDLETOOL_JAR" ]] || { echo "Missing bundletool JAR: $BUNDLETOOL_JAR" >&2; exit 1; }
export BUNDLETOOL_JAR="$(realpath "$BUNDLETOOL_JAR")"
mkdir -p .gradle
exec 9>.gradle/sumicar-release.lock
flock -n 9 || { echo "Another release is running" >&2; exit 1; }
if [[ $action == build || $action == prepare ]]; then
    for file in "$SUMICAR_KEY_DIR"/{upload.p12,password}; do
        [[ -s "$file" ]] || { echo "Missing signing file: $file" >&2; exit 1; }
    done
    export SUMICAR_KEY_DIR="$(realpath "$SUMICAR_KEY_DIR")"
fi
if [[ $action == prepare || $action == internal || $action == production ]]; then
    [[ -s "$SUPPLY_JSON_KEY" ]] || { echo "Missing Google Play service account: $SUPPLY_JSON_KEY" >&2; exit 1; }
    export SUPPLY_JSON_KEY="$(realpath "$SUPPLY_JSON_KEY")"
fi
bundle check >/dev/null 2>&1 || bundle install
exec bundle exec fastlane android release "${args[@]}"
