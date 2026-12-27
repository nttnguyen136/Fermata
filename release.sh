#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
usage() {
    echo "Usage: ./release.sh doctor|build|prepare | ./release.sh verify|test|internal|production <AAB>" >&2
    exit 2
}
case "${1:-}" in
    doctor|build|prepare) [[ $# == 1 ]] || usage ;;
    verify|test|internal|production) [[ $# == 2 && -f "$2" ]] || usage ;;
    *) usage ;;
esac
action=$1
args=("action:$action")
if [[ $# == 2 ]]; then
    args+=("aab:$(realpath "$2")")
fi
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
export PATH="$ANDROID_HOME/cmake/4.1.2/bin:$HOME/.local/share/sumicar/ruby/bin:$PATH"
export BUNDLE_PATH="$PWD/vendor/bundle" FASTLANE_SKIP_UPDATE_CHECK=1 FASTLANE_OPT_OUT=1 GIT_TERMINAL_PROMPT=0
export SUPPLY_JSON_KEY="${SUPPLY_JSON_KEY:-$HOME/.android/play-service-account.json}"
mkdir -p .gradle
exec 9>.gradle/sumicar-release.lock
flock -n 9 || { echo "Another release is running" >&2; exit 1; }

if [[ -z "${BUNDLETOOL_JAR:-}" ]]; then
    BUNDLETOOL_JAR=$(bash scripts/bundletool.sh) || [[ $action == doctor ]]
fi
export BUNDLETOOL_JAR
if [[ $action == doctor || $action == prepare ]]; then
    # Reuse the logged-in GitHub account only when Git lacks a credential helper.
    if [[ "$(git remote get-url --push origin)" == https://github.com/* ]] &&
       ! git config --get-urlmatch credential.helper https://github.com >/dev/null &&
       command -v gh >/dev/null && gh auth status --hostname github.com >/dev/null 2>&1; then
        n=${GIT_CONFIG_COUNT:-0}
        export "GIT_CONFIG_KEY_$n=credential.https://github.com.helper" "GIT_CONFIG_VALUE_$n=!gh auth git-credential"
        export GIT_CONFIG_COUNT=$((n + 1))
    fi
fi
if [[ $action == doctor || $action == build || $action == prepare ]]; then
    key="$HOME/.config/sumicar/upload.p12"
    if [[ -n "${SUMICAR_UPLOAD_PASSWORD_FILE:-}" && ( -n "${SUMICAR_KEY_DIR:-}" || ! -s "$key" ) ]]; then
        echo "SUMICAR_UPLOAD_PASSWORD_FILE requires ~/.config/sumicar/upload.p12 and no SUMICAR_KEY_DIR" >&2
        exit 1
    fi
    if [[ -z "${SUMICAR_KEY_DIR:-}" && -s "$key" ]]; then
        keyring_dir=$(mktemp -d "${TMPDIR:-/tmp}/sumicar-sign.XXXXXXXX")
        trap 'rm -f "$keyring_dir/password" "$keyring_dir/upload.p12"; rmdir "$keyring_dir"' EXIT
        ln -s "$key" "$keyring_dir/upload.p12"
        credential="$HOME/.config/sumicar/upload.cred"
        if [[ -z "${SUMICAR_UPLOAD_PASSWORD_FILE:-}" && -f "$credential" ]]; then
            (umask 077; systemd-creds decrypt --user --name=sumicar-upload --refuse-null \
                "$credential" - > "$keyring_dir/password") || exit 1
        else
            /usr/bin/python3 scripts/signing-password.py "$key" "$keyring_dir/password" || [[ $action == doctor ]]
        fi
        export SUMICAR_KEY_DIR="$keyring_dir" SUMICAR_UPLOAD_KEY_ALIAS="${SUMICAR_UPLOAD_KEY_ALIAS:-sumicar-upload}"
    fi
    export SUMICAR_KEY_DIR="${SUMICAR_KEY_DIR:-$HOME/.android/fermata-upload}"
    if [[ $action == doctor ]]; then
        source scripts/release-doctor.sh
    fi
    for file in "$SUMICAR_KEY_DIR"/{upload.p12,password}; do
        [[ -s "$file" ]] || { echo "Missing signing file: $file" >&2; exit 1; }
    done
    SUMICAR_KEY_DIR="$(realpath "$SUMICAR_KEY_DIR")"
fi
[[ -r "$BUNDLETOOL_JAR" ]] || { echo "Missing bundletool JAR: $BUNDLETOOL_JAR" >&2; exit 1; }
BUNDLETOOL_JAR="$(realpath "$BUNDLETOOL_JAR")"
if [[ $action == prepare || $action == internal || $action == production ]]; then
    [[ -s "$SUPPLY_JSON_KEY" ]] || { echo "Missing Google Play service account: $SUPPLY_JSON_KEY" >&2; exit 1; }
    SUPPLY_JSON_KEY="$(realpath "$SUPPLY_JSON_KEY")"
fi
bundle check >/dev/null 2>&1 || bundle install
# Keep the parent shell alive so its EXIT trap removes the temporary keyring files.
bundle exec fastlane android release "${args[@]}"
