#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OS_NAME="$(uname -s)"
ARCH_NAME="$(uname -m)"

REQUIRED_SDK_PLATFORM="platforms;android-34"
REQUIRED_BUILD_TOOLS="build-tools;34.0.0"
REQUIRED_CMAKE="cmake;3.22.1"
REQUIRED_NDK="ndk;27.0.12077973"
REQUIRED_GRADLE_VERSION="8.10.2"
LINUX_CMDLINE_TOOLS_URL="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"

log() {
    printf '[setup] %s\n' "$*"
}

fail() {
    printf '[setup] ERROR: %s\n' "$*" >&2
    exit 1
}

ensure_homebrew() {
    if command -v brew >/dev/null 2>&1; then
        return 0
    fi
    if [ -x /opt/homebrew/bin/brew ]; then
        eval "$(/opt/homebrew/bin/brew shellenv)"
        return 0
    fi
    if [ -x /usr/local/bin/brew ]; then
        eval "$(/usr/local/bin/brew shellenv)"
        return 0
    fi
    fail "Homebrew is required on macOS. Install it from https://brew.sh and re-run ./scripts/setup.sh."
}

linux_install_pkg() {
    if command -v apt-get >/dev/null 2>&1; then
        sudo apt-get update -y
        sudo apt-get install -y "$@"
    elif command -v dnf >/dev/null 2>&1; then
        sudo dnf install -y "$@"
    elif command -v pacman >/dev/null 2>&1; then
        sudo pacman -Sy --noconfirm "$@"
    else
        fail "Unsupported Linux package manager. Please install: $*"
    fi
}

java_major_version() {
    local java_bin="$1"
    "$java_bin" -version 2>&1 | awk -F '[\".]' '/version/ {print ($2 == "1" ? $3 : $2); exit}'
}

find_jdk17() {
    if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
        if [ "$(java_major_version "$JAVA_HOME/bin/java")" = "17" ]; then
            echo "$JAVA_HOME"
            return 0
        fi
    fi

    for candidate in \
        "/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" \
        "/usr/local/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" \
        "/usr/lib/jvm/java-17-openjdk-amd64" \
        "/usr/lib/jvm/java-17-openjdk-arm64" \
        "/usr/lib/jvm/java-17-openjdk" \
        "/usr/lib/jvm/java-17"; do
        if [ -x "$candidate/bin/java" ] && [ "$(java_major_version "$candidate/bin/java")" = "17" ]; then
            echo "$candidate"
            return 0
        fi
    done

    if [ "$OS_NAME" = "Darwin" ] && [ -x /usr/libexec/java_home ]; then
        local mac_jdk
        mac_jdk="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
        if [ -n "$mac_jdk" ] && [ -x "$mac_jdk/bin/java" ]; then
            echo "$mac_jdk"
            return 0
        fi
    fi

    if command -v java >/dev/null 2>&1; then
        local sys_java
        sys_java="$(command -v java)"
        if [ "$sys_java" != "/usr/bin/java" ] || [ "$OS_NAME" != "Darwin" ]; then
            if [ "$(java_major_version "$sys_java" 2>/dev/null || true)" = "17" ]; then
                dirname "$(dirname "$(readlink -f "$sys_java" 2>/dev/null || echo "$sys_java")")"
                return 0
            fi
        fi
    fi
    return 1
}

ensure_jdk17() {
    local jdk
    if jdk="$(find_jdk17)"; then
        export JAVA_HOME="$jdk"
        export PATH="$JAVA_HOME/bin:$PATH"
        log "JDK 17 found: $JAVA_HOME"
        return 0
    fi

    log "JDK 17 not found; installing..."
    if [ "$OS_NAME" = "Darwin" ]; then
        ensure_homebrew
        brew install openjdk@17
    elif [ "$OS_NAME" = "Linux" ]; then
        if command -v apt-get >/dev/null 2>&1; then
            linux_install_pkg openjdk-17-jdk
        elif command -v dnf >/dev/null 2>&1; then
            linux_install_pkg java-17-openjdk-devel
        elif command -v pacman >/dev/null 2>&1; then
            linux_install_pkg jdk17-openjdk
        else
            fail "Install JDK 17 manually and set JAVA_HOME."
        fi
    else
        fail "Unsupported OS: $OS_NAME"
    fi

    jdk="$(find_jdk17)" || fail "JDK 17 installation succeeded, but JAVA_HOME could not be located."
    export JAVA_HOME="$jdk"
    export PATH="$JAVA_HOME/bin:$PATH"
    log "JDK 17 ready: $JAVA_HOME"
}

find_android_sdk() {
    local from_props=""
    if [ -f "$ROOT_DIR/local.properties" ]; then
        from_props="$(sed -n 's/^sdk\.dir=//p' "$ROOT_DIR/local.properties" | head -n 1 || true)"
    fi

    for dir in \
        "${ANDROID_SDK_ROOT:-}" \
        "${ANDROID_HOME:-}" \
        "$from_props" \
        "/opt/homebrew/share/android-commandlinetools" \
        "/usr/local/share/android-commandlinetools" \
        "$HOME/Library/Android/sdk" \
        "$HOME/Android/Sdk"; do
        if [ -n "$dir" ] && [ -d "$dir" ]; then
            if [ -x "$dir/cmdline-tools/latest/bin/sdkmanager" ] || \
               [ -x "$dir/cmdline-tools/bin/sdkmanager" ] || \
               [ -x "$dir/tools/bin/sdkmanager" ]; then
                echo "$dir"
                return 0
            fi
        fi
    done

    if command -v sdkmanager >/dev/null 2>&1; then
        local bin_dir
        bin_dir="$(cd "$(dirname "$(command -v sdkmanager)")" && pwd)"
        if [ -d "$bin_dir/../.." ]; then
            # Homebrew puts symlink at /opt/homebrew/bin/sdkmanager -> share/android-commandlinetools/...
            local real_mgr
            real_mgr="$(readlink -f "$(command -v sdkmanager)" 2>/dev/null || command -v sdkmanager)"
            echo "$real_mgr" | sed -E 's#/cmdline-tools(/latest)?/bin/sdkmanager$##'
            return 0
        fi
    fi
    return 1
}

resolve_sdkmanager() {
    local sdk_dir="$1"
    for candidate in \
        "$sdk_dir/cmdline-tools/latest/bin/sdkmanager" \
        "$sdk_dir/cmdline-tools/bin/sdkmanager" \
        "$sdk_dir/tools/bin/sdkmanager"; do
        if [ -x "$candidate" ]; then
            echo "$candidate"
            return 0
        fi
    done
    command -v sdkmanager 2>/dev/null || return 1
}

ensure_android_sdk() {
    local sdk_dir=""
    if sdk_dir="$(find_android_sdk)"; then
        log "Android SDK found: $sdk_dir"
    else
        log "Android SDK / command-line tools not found; installing..."
        if [ "$OS_NAME" = "Darwin" ]; then
            ensure_homebrew
            brew install --cask android-commandlinetools
            sdk_dir="$(find_android_sdk)" || fail "Installed android-commandlinetools, but could not find sdkmanager."
        elif [ "$OS_NAME" = "Linux" ]; then
            if ! command -v curl >/dev/null 2>&1 || ! command -v unzip >/dev/null 2>&1; then
                linux_install_pkg curl unzip
            fi
            sdk_dir="$HOME/Android/Sdk"
            mkdir -p "$sdk_dir/cmdline-tools"
            local tmp_zip
            tmp_zip="$(mktemp /tmp/android-cmdline-tools.XXXXXX.zip)"
            curl -fSL "$LINUX_CMDLINE_TOOLS_URL" -o "$tmp_zip"
            rm -rf "$sdk_dir/cmdline-tools/latest" "$sdk_dir/cmdline-tools/.unpack"
            mkdir -p "$sdk_dir/cmdline-tools/.unpack"
            unzip -q "$tmp_zip" -d "$sdk_dir/cmdline-tools/.unpack"
            mv "$sdk_dir/cmdline-tools/.unpack/cmdline-tools" "$sdk_dir/cmdline-tools/latest"
            rmdir "$sdk_dir/cmdline-tools/.unpack"
            rm -f "$tmp_zip"
        else
            fail "Unsupported OS: $OS_NAME"
        fi
    fi

    export ANDROID_SDK_ROOT="$sdk_dir"
    export ANDROID_HOME="$sdk_dir"

    local sdkmgr
    sdkmgr="$(resolve_sdkmanager "$sdk_dir")" || fail "sdkmanager executable not found under $sdk_dir"

    log "Accepting Android SDK licenses..."
    set +o pipefail
    yes | "$sdkmgr" --sdk_root="$sdk_dir" --licenses >/dev/null 2>&1 || true
    set -o pipefail

    local missing=()
    [ -x "$sdk_dir/platform-tools/adb" ] || missing+=("platform-tools")
    [ -d "$sdk_dir/platforms/android-34" ] || missing+=("$REQUIRED_SDK_PLATFORM")
    [ -d "$sdk_dir/build-tools/34.0.0" ] || missing+=("$REQUIRED_BUILD_TOOLS")
    [ -d "$sdk_dir/cmake/3.22.1" ] || missing+=("$REQUIRED_CMAKE")
    [ -d "$sdk_dir/ndk/27.0.12077973" ] || missing+=("$REQUIRED_NDK")

    if [ ${#missing[@]} -gt 0 ]; then
        log "Installing missing Android SDK packages: ${missing[*]}"
        "$sdkmgr" --sdk_root="$sdk_dir" "${missing[@]}"
    else
        log "All required Android SDK, Build Tools, NDK, and CMake packages are already installed."
    fi

    printf 'sdk.dir=%s\n' "$sdk_dir" > "$ROOT_DIR/local.properties"
    log "Wrote $ROOT_DIR/local.properties"
}

ensure_gradle_wrapper() {
    local wrapper_jar="$ROOT_DIR/gradle/wrapper/gradle-wrapper.jar"
    local gradlew_bin="$ROOT_DIR/gradlew"

    if [ -f "$wrapper_jar" ] && [ -f "$gradlew_bin" ]; then
        chmod +x "$gradlew_bin"
        log "Gradle wrapper found: $wrapper_jar"
        return 0
    fi

    log "Gradle wrapper missing; bootstrapping Gradle $REQUIRED_GRADLE_VERSION..."
    if ! command -v gradle >/dev/null 2>&1; then
        if [ "$OS_NAME" = "Darwin" ]; then
            ensure_homebrew
            brew install gradle
        elif [ "$OS_NAME" = "Linux" ]; then
            linux_install_pkg gradle
        fi
    fi

    (
        cd "$ROOT_DIR"
        local saved_gradlew=""
        if [ -f "$gradlew_bin" ]; then
            saved_gradlew="$(mktemp /tmp/gradlew.XXXXXX)"
            cp "$gradlew_bin" "$saved_gradlew"
        fi
        gradle wrapper --gradle-version "$REQUIRED_GRADLE_VERSION"
        if [ -n "$saved_gradlew" ]; then
            mv "$saved_gradlew" "$gradlew_bin"
        fi
    )
    chmod +x "$gradlew_bin"
    log "Gradle wrapper ready."
}

main() {
    log "Setting up AirCast build environment ($OS_NAME / $ARCH_NAME)..."
    ensure_jdk17
    ensure_android_sdk
    ensure_gradle_wrapper
    log "Setup complete. Build APK with: ./gradlew assembleDebug"
}

main "$@"
