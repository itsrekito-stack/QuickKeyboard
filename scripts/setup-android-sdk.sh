#!/usr/bin/env bash
# Ubuntu GitHub-hosted runners may not include an Android SDK.
set -euo pipefail

sdk_root="${RUNNER_TEMP:-$HOME/.cache}/quickkeyboard-android-sdk"
tools_zip="${RUNNER_TEMP:-$HOME/.cache}/quickkeyboard-cmdline-tools.zip"
mkdir -p "$sdk_root/cmdline-tools" "$(dirname "$tools_zip")"

if [[ ! -x "$sdk_root/cmdline-tools/12.0/bin/sdkmanager" ]]; then
    curl -fsSL --retry 3 \
        https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip \
        -o "$tools_zip"
    printf '%s  %s\n' '2d2d50857e4eb553af5a6dc3ad507a17adf43d115264b1afc116f95c92e5e258' "$tools_zip" | sha256sum --check
    unzip -q "$tools_zip" -d "$sdk_root/cmdline-tools"
    mv "$sdk_root/cmdline-tools/cmdline-tools" "$sdk_root/cmdline-tools/12.0"
fi

export ANDROID_HOME="$sdk_root"
export ANDROID_SDK_ROOT="$sdk_root"
manager="$sdk_root/cmdline-tools/12.0/bin/sdkmanager"
# yes exits with SIGPIPE after sdkmanager consumes all answers. Keep sdkmanager's exit code.
set +o pipefail
yes | "$manager" --sdk_root="$sdk_root" --licenses > /dev/null
set -o pipefail
"$manager" --sdk_root="$sdk_root" "platforms;android-35" "build-tools;35.0.0" "ndk;27.2.12479018"

if [[ -n "${GITHUB_ENV:-}" ]]; then
    printf 'ANDROID_HOME=%s\nANDROID_SDK_ROOT=%s\n' "$sdk_root" "$sdk_root" >> "$GITHUB_ENV"
    printf '%s\n' "$sdk_root/cmdline-tools/12.0/bin" >> "$GITHUB_PATH"
fi
