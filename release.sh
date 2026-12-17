#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ $# != 1 || ! $1 =~ ^(build|internal|production)$ ]]; then
    echo "Usage: ./release.sh build|internal|production" >&2
    exit 2
fi
track=$1
export PATH="${ANDROID_HOME:-$HOME/Android/Sdk}/cmake/4.1.2/bin:$HOME/.local/share/sumicar/ruby/bin:$PATH"
export BUNDLE_PATH="$PWD/vendor/bundle" FASTLANE_SKIP_UPDATE_CHECK=1 FASTLANE_OPT_OUT=1
export SUPPLY_JSON_KEY="${SUPPLY_JSON_KEY:-$HOME/.android/play-service-account.json}"
export SUMICAR_KEY_DIR="${SUMICAR_KEY_DIR:-$HOME/.android/fermata-upload}"
mkdir -p .gradle
exec 9>.gradle/sumicar-release.lock
flock -n 9 || { echo "Another release is running" >&2; exit 1; }
for file in "$SUMICAR_KEY_DIR"/{upload.p12,password}; do
    [[ -s "$file" ]] || { echo "Missing signing file: $file" >&2; exit 1; }
done
if [[ $track != build ]]; then
    [[ -s "$SUPPLY_JSON_KEY" ]] || { echo "Missing Google Play service account: $SUPPLY_JSON_KEY" >&2; exit 1; }
    export SUPPLY_JSON_KEY="$(realpath "$SUPPLY_JSON_KEY")"
fi
bundle check >/dev/null 2>&1 || bundle install
exec bundle exec fastlane android release track:"$track"
