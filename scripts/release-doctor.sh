#!/usr/bin/env bash
# Sourced by release.sh after resolving the shared release environment.
failed=0
check() {
    local label=$1
    shift
    if "$@" >/dev/null 2>&1; then
        echo "OK    $label"
    else
        echo "FAIL  $label" >&2
        failed=1
    fi
}

catalog_version() {
    sed -n "s/^$1 = \"\\([^\"]*\\)\"/\\1/p" gradle/libs.versions.toml
}

# check dispatches this function by name.
# shellcheck disable=SC2329
check_space() {
    local kb
    kb=$(df -Pk "$1" | awk 'END {print $4}')
    (( kb >= $2 * 1024 * 1024 ))
}

sdk=$(catalog_version sdkCompile)
ndk=$(catalog_version ndkVersion)
check "JDK 17 (javac)" bash -c 'javac -version | grep -q "^javac 17[. ]"'
check "Java 17 runtime" bash -c 'java -version 2>&1 | grep -q "version \"17[.]"'
check "Android SDK platform $sdk" test -r "$ANDROID_HOME/platforms/android-$sdk/android.jar"
check "Build Tools $sdk.0.0" test -x "$ANDROID_HOME/build-tools/$sdk.0.0/aapt2"
check "Platform Tools" "$ANDROID_HOME/platform-tools/adb" version
check "NDK $ndk" test -r "$ANDROID_HOME/ndk/$ndk/source.properties"
check "CMake 4.1.2" "$ANDROID_HOME/cmake/4.1.2/bin/cmake" --version
check "Workspace free space (4 GiB)" check_space . 4
check "Temporary space (1 GiB)" check_space "${TMPDIR:-/tmp}" 1
check "Android avdmanager" test -x "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager"
check "KVM access for the current user (/dev/kvm)" bash -c '[[ -r /dev/kvm && -w /dev/kvm ]]'
check "Emulator hardware acceleration" "$ANDROID_HOME/emulator/emulator" -accel-check
for item in image space; do
    if ! python3 scripts/emulator.py "check-release-$item"; then
        echo "FAIL  Release AVD $item" >&2
        failed=1
    fi
done
check "bundletool (BUNDLETOOL_JAR)" java -jar "$BUNDLETOOL_JAR" version
check "Fastlane dependencies (bundle install)" bundle check
check "Git push --dry-run origin HEAD:master" timeout 60 git push --dry-run origin HEAD:master
if [[ -n "${keyring_dir:-}" ]]; then
    if [[ -n "${SUMICAR_UPLOAD_PASSWORD_FILE:-}" ]]; then
        check "Private upload password (SUMICAR_UPLOAD_PASSWORD_FILE)" test -s "$keyring_dir/password"
    elif [[ -f "$credential" ]]; then
        check "User-scoped systemd credential (sumicar-upload)" test -s "$keyring_dir/password"
    else
        check "Unlocked Secret Service entry (dev.sumicar.Upload)" test -s "$keyring_dir/password"
    fi
fi
check "Upload alias ${SUMICAR_UPLOAD_KEY_ALIAS:-upload} and Play certificate SHA-256" \
    bundle exec ruby -r ./fastlane/sumicar_release -e 'SumicarRelease.check_signing_key'
check "Play service account (SUPPLY_JSON_KEY)" test -s "$SUPPLY_JSON_KEY"
next=$(($(catalog_version appVersionCode) + 1))
if highest=$(timeout 60 bundle exec ruby -r ./fastlane/sumicar_release -e '
    SumicarRelease.with_play_state do |tracks, bundles, apks|
      raise if tracks.empty?
      puts SumicarRelease.highest_version(tracks, bundles, apks)
    end' 2>/dev/null) && [[ $highest =~ ^[0-9]+$ ]]; then
    echo "OK    Google Play app access (temporary edit, read tracks and artifacts, discard)"
    if (( highest >= next )); then next=$((highest + 1)); fi
else
    echo "FAIL  Google Play app access (temporary edit, read tracks and artifacts, discard)" >&2
    failed=1
fi
check "Previous signed AAB and .sha256 for upgrade to $next (SUMICAR_PREVIOUS_AAB)" \
    bundle exec ruby -r ./fastlane/sumicar_release -e '
        code, file = SumicarRelease.previous_bundle("fermata/build/outputs", Integer(ARGV.first))
        SumicarRelease.check_bundle(file, code)' "$next"
exit "$failed"
