# Changelog

## 0.1.5 preview
- Enable explicitly selected local autocorrection in ordinary chat fields even when editors request no Android suggestions. Preserve password, URI and email protections.
- Add a verified surrounding-text fallback for editors that do not provide absolute snapshots. Preload the native lexicon and expand high-confidence multi-edit correction.
- Clipboard panel: session-only text and image/screenshot history, thumbnail previews, clear control, local-only storage and Android rich-content paste. Image paste requires support from the receiving app. Clipboard disabled in protected/private fields.

## 0.1.2 — autocorrection preview

- Auto-correct unique high-confidence single-edit matches after the idle delay, plus reviewed typos.
- Expanded the initial Russian vocabulary; ambiguous words remain suggestions.
- No-learning and private mode permit offline correction; protected fields still disable analysis.
- Preserve ownership across delayed selection acknowledgments, and safely fall back when range replacement is unsupported.
- Default idle delay is now 1.5 seconds; existing preference is preserved.

## 0.1.1 — startup hotfix preview

- Simplified settings window startup; guarded preference and input-method status reads.
- Added basic recovery setup screen and launch/IME smoke test on an Android emulator.
- Built ARM64 and x86_64 native Rust libraries for testing the same distributed APK.
- Preview publication requires successful build and code checks; runtime infrastructure unavailability is disclosed in the release notes. Actual application smoke-test failures block publication.
- Temporary CI signature may require uninstalling an earlier preview.

## 0.1.0 — test preview

- Original Android IME, Russian/English/Polish keyboard and protected language control.
- On-device Rust correction engine with conservative initial dictionary.
- Delayed correction, suggestions and undo with input lifecycle checks.
- Minimal settings and sensitive-field privacy protections.
- Automated native/Android build, tests and conditional release signing.

This is an experimental first iteration; see device-testing checklist before relying on correction in daily use.

## 0.1.3 preview
- Large frequency-ranked RU, PL, EN dictionaries with independent language scores.
- One shared Polish/English layout, Russian layout retained.
- Less crowded lower row, centered Latin row, consistent Russian key widths.
- Expanded protected gaming and colloquial vocabulary; reviewed typo fixes.

## 0.1.4 preview
- Swap symbol and language keys.
- Faster correction after word boundaries; 1-second default idle delay.
- Candidate search for multiple adjacent-key mistakes across common multilingual words.
- Contextual Russian short-word corrections and real-world typo regressions.

