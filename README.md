# QuickKeyboard

An original, offline Android keyboard with an independent Rust text engine and Kotlin IME.

**0.1.2 is a test preview.** It is intended for real-device feedback, not production typing of important text. Android 8.0+ (ARM64, x86_64); Android 17 physical-device validation is pending.

## Install

Download a signed APK from the release (when available) or the CI test artifact. Install it, open QuickKeyboard, enable the input method and select it. Android will show its standard keyboard privacy warning. QuickKeyboard does not request network access, and uses no servers.

CI debug artifacts are signed with a temporary debug key: replacing a differently signed APK requires uninstalling first. Stable releases require successful Android API 35 emulator smoke testing. Experimental previews may be published with an explicit untested-runtime warning if the CI runner cannot start the emulator; Samsung Android 17 still requires device verification. Stable release signing requires the four GitHub Actions secrets documented below.

## Testing the preview

- Russian, English and Polish layouts; by default hold and release the language key to switch. Polish diacritics and extra symbols are available by holding the relevant key.
- Correction waits 1.5 seconds by default (0.5–5 configurable). Reviewed typos and unique high-confidence single-edit dictionary matches are auto-corrected; ambiguous candidates need a tap. Use ✓ to analyze immediately and ↶ to undo.
- The toolbar has an explicit local private mode. Password, URL, email, numeric and unknown/non-text editors disable analysis. No-learning and private mode still permit offline correction; no input is persisted. Ordinary no-suggestions fields are respected, except explicitly identified search actions.
- Persistent adaptation, learning from prior messages, user-dictionary import/export, clipboard history and automatic updates are **not implemented** yet. No raw text is persisted.
- Real-device compatibility and response times remain unverified. Unknown/unsupported editor semantics can cause corrections to be skipped.

## Build

Requirements: Java 17, Gradle 8.11.1, SDK Platform 35, Android NDK r27c (27.2.12479018), Rust stable and Android ARM64 target.

```sh
rustup target add aarch64-linux-android
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang"
export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
cargo test --locked --manifest-path engine/Cargo.toml
cargo build --locked --release --target aarch64-linux-android --manifest-path engine/Cargo.toml
mkdir -p app/src/main/jniLibs/arm64-v8a
cp engine/target/aarch64-linux-android/release/libquickkeyboard_engine.so app/src/main/jniLibs/arm64-v8a/
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`.

## Release signing

Set `QK_KEYSTORE_B64`, `QK_STORE_PASSWORD`, `QK_KEY_ALIAS`, and `QK_KEY_PASSWORD` as protected GitHub repository Actions secrets. Never commit a keystore or password. Pushing a version tag triggers a release build; publishing refuses to proceed when secrets are missing. Keep an independent secure backup of the signing key.

## Scope and design

- Own Android IME with independent UI and three language layouts.
- Delayed, conservative correction; local-only engine; input lifecycle guards.
- The initial dictionary is intentionally limited, not a full language model.
- User-level learning, touch adaptation and stronger multilingual contextual inference will be improved in subsequent versions, guided by real touch data and explicit consent. No external keyboard code or proprietary assets are used.

See [research](docs/research.md), [device test plan](docs/testing.md), [audit](docs/judge-audit.md), and [changelog](CHANGELOG.md). MIT license.

### Expanded multilingual dictionary (0.1.3)
QuickKeyboard uses offline Russian, Polish and English frequency lists from
[FrequencyWords 2018](https://github.com/hermitdave/FrequencyWords), licensed
CC BY-SA 4.0 (see engine/data/README.md). English and Polish share one QWERTY
layout; both dictionaries are consulted automatically with local word context.
