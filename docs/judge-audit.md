# Independent MVP review

This checklist is a release gate, not evidence that the hardware-specific behavior has been verified. See the final verdict for observed checks and unresolved gaps.

## Blocking safety checks

- **Correction ownership:** only transform text committed by this IME in the current editor session, with exact suffix/selection checks immediately before mutation. Unknown cursor/connection state must disable automatic mutation. Never correct a previously sent message or unrelated pre-existing text.
- **Cancellation:** pending correction is invalidated on new keystrokes, delete, enter/editor actions, cursor or selection movement, external text mutation, input restart/finish, focus switch and IME hiding. No stale background result is applied.
- **Undo:** only applies to the exact corrected text while the same editor/cursor/session is still active; expires on another edit. Verify reversal after a new line and repeated corrections.
- **Sensitive context:** password (text, visible, web, number), PIN/keypad-like fields, editor no-personalized-learning flag and explicit private mode disable reading context, correction, and learning. No text logs, backups, network permission, or accidental persistence of input.
- **Touch:** language activation cannot be reached by releasing a finger over its key after pressing space or another key. No overlapping functional hit regions; cancellation/up stops repeat. Test edge letters and both ends of space in both orientations.
- **Language:** test each requested typo and protected slang, Cyrillic/Latin mixed sentences, Polish diacritics, URLs, emails, numbers and case. A dictionary miss alone is not sufficient justification for automatic mutation.
- **Distribution:** no committed signing credentials. Verify APK manifest, ARM64 native library, signing certificate and version before distribution; clearly distinguish ephemeral/debug certificate from stable release certificate. CI must fail on build/test failures and publish only verified builds.

## Physical device gate (not equivalent to host unit tests)

| Scenario | Expected |
|---|---|
| Fast input with a pause under three seconds | No correction while typing |
| Pause after a known typo | Correct only high-confidence eligible suffix; undo restores it |
| Move cursor during pending correction | No mutation at old or new cursor |
| Switch app or field during pending correction | No stale mutation |
| Delete and retype during pending correction | New text preserved; stale result abandoned |
| Enter action / send / newline | No post-action stale correction |
| Password, PIN, editor private/no-learning mode | Raw typing only; no correction or persistence |
| Mixed languages and protected slang | Intended spelling remains |
| Near-space touches, edge keys, swipe/release over language | No unintended language switch |
| Rotate device with input focused | Keyboard remains usable; no stale edits |
| Disable correction or switch to suggestions-only | No automatic replacement |

## Observed review and host verification

- Reviewed the Kotlin editor session, revision, absolute cursor, exact suffix, sensitive-field and undo guards. The service deliberately skips uncertain ownership rather than guessing; app-provided editor metadata is not universal send detection.
- Reviewed keyboard hit testing: ordinary letter hit zones include decorative gaps; language uses an inset, original-target hit box and default hold/release. Row-level multitouch was added during review. Actual thumb accuracy and event order remain a hardware test.
- Reviewed the Rust JNI engine: auto replacement is limited to a small reviewed typo table; geometry-weighted/edit-distance/bigram candidates are suggestions, not automatic replacements. Input limits, fail-safe JNI behavior, no network/I/O, and an original starter lexicon were inspected.
- Independently ran the Rust host unit suite (8 passed), Kotlin ownership JVM suite (6 passed in the final check), and a Kotlin-to-native host JNI smoke test (5 checks passed). This demonstrates host-side behavior, not an installed Android runtime.
- Compiled all Android Kotlin sources against SDK 35 during review; only deprecated system-bar API warnings. Inspected ARM64 native ELF64 binary: both expected JNI exports present; all four load segments have 16 KiB alignment.
- Inspected the initial preview APK: v2/v3 signature verified, 16 KiB ZIP alignment check passed, package/version/ARM64 ABI and absence of requested network permissions confirmed. These binary checks must be repeated after any rebuild.
- The current preview remains suitable only for physical-device testing. Persistent personalized learning/touch adaptation and broad vocabulary coverage are deferred; editor-specific behavior, fast thumbs, swipe isolation and Android 17 rendering still require hands-on tests.

## Final preview verdict

**Accepted for controlled device testing, not general production use.** The source-level blockers found during review were addressed: both sides of an owned word boundary are considered; Android API 34+ uses verified absolute-range replacement, and older APIs restore a verified owned selection on unsuccessful edits where possible. Undo invalidates ownership to avoid immediately correcting a rejected typo. The language key requires its original strict touch target through release; multiple touches in a row are tracked independently. Weighted dictionary suggestions require explicit confirmation. No synchronous editor text reads remain in the keystroke hot path.

Final Kotlin source compile and updated host tests completed successfully (6 ownership JUnit tests, 3 touch-geometry JUnit tests, 5 JNI smoke checks; Rust suite 8/8). No Android runtime, emulator, or Samsung device was available for acceptance testing. Android InputConnection has no universal atomic compare-and-swap against external edits or universal host-app submit notification; unusual editors are expected to skip correction and must be tested. The preview signing certificate is not a permanent update identity.

Final preview artifact checks additionally passed: APK ZIP integrity, signature verification (v2 and v3), 16 KiB ZIP alignment, uncompressed ARM64 JNI library, embedded license notices, manifest `allowBackup=false`, IME service `BIND_INPUT_METHOD` protection, and no requested permissions. Package `com.quickkeyboard.ime`, version `0.1.0` (1), min API 26, target API 35. The initial audited APK was subsequently repackaged with the compatible D8 8.9.35 compiler to eliminate Kotlin metadata warnings; the source remained unchanged. The final artifact passed the same package, signature, ZIP, license and ARM64 alignment checks. Final SHA-256: `2fc0979aba00ea66ec7fd317c7bf814928ecd36434f78a53e67c04570ae77ee5`.
