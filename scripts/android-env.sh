#!/usr/bin/env bash
# Load with: source scripts/android-env.sh

if [ "${BASH_SOURCE[0]:-}" = "$0" ] && [ -n "${BASH_VERSION:-}" ]; then
    printf '%s\n' 'Load this script with: source scripts/android-env.sh' >&2
    exit 2
fi

case "$(uname -s)" in
    Darwin)
        : "${JAVA_HOME:=/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
        : "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
        ;;
    *)
        : "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-}}"
        ;;
esac

if [ ! -x "${JAVA_HOME:-}/bin/java" ] || [ ! -x "${ANDROID_HOME:-}/platform-tools/adb" ] || [ -z "${JAVA_HOME:-}" ] || [ -z "${ANDROID_HOME:-}" ]; then
    printf '%s\n' 'Set JAVA_HOME to a JDK and ANDROID_HOME to an Android SDK with platform-tools.' >&2
    return 1
fi

export JAVA_HOME ANDROID_HOME
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
