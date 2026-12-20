# Prior art and architecture notes

Research checked 2026-12-20. These projects are references for architectural ideas only; QuickKeyboard does not import their source, dictionaries, models or visual assets.

| Project | Relevant architecture | License boundary |
|---|---|---|
| [FlorisBoard](https://github.com/florisboard/florisboard) | Kotlin-based keyboard, with a separate [NLP project](https://github.com/florisboard/nlp) described as a cross-platform dictionary/suggestion core and standalone desktop tools for preparing and testing word data. The separation is valuable for deterministic engine tests without Android. | [Apache-2.0](https://github.com/florisboard/florisboard/blob/main/LICENSE); any future reuse requires license/notice preservation and independent checks of data/assets. |
| [HeliBoard](https://github.com/HeliBorg/HeliBoard) | AOSP/OpenBoard lineage. Local custom dictionaries, multilingual typing, separately customizable letter and function-key layouts, personal/history dictionaries, and configurable appearance. Its optional glide engine is not bundled because no suitable open-source implementation is available. See its [FAQ](https://github.com/HeliBorg/HeliBoard/wiki/FAQ). | Main repository is GPL-3.0 with additional Apache-2.0 and CC-BY-SA-4.0 material. Do not copy GPL implementation into this MIT project or assume separately distributed dictionaries have the same license. |
| [FUTO Keyboard](https://github.com/futo-org/android-keyboard) | Modified AOSP LatinIME, with optional [transformer language-model scoring](https://docs.keyboard.futo.tech/settings/textprediction), a baseline decoder and adjustable correction threshold. Its [FAQ](https://docs.keyboard.futo.tech/troubleshooting/faq) documents transformer latency on some devices and conditions for personal dictionary learning. | [FUTO Source First License 1.1-kb](https://github.com/futo-org/android-keyboard/blob/master/LICENSE.md) is source-available with non-commercial modification and distribution limits, not an unrestricted open-source license. The separate [NOTICE](https://github.com/futo-org/android-keyboard/blob/master/NOTICE) identifies the original Apache-licensed AOSP code. Do not copy FUTO-specific code, model weights, training assets or dictionaries. |

## Design decisions for QuickKeyboard

- Keep keyboard rendering, editor integration and preferences in Kotlin. Keep a deterministic, platform-independent Rust text engine behind JNI. The engine is testable on desktop; the Android service owns permission and editing decisions.
- Start with a small original word list / typo mapping and conservative candidate scores. Reject ambiguous replacements; preserve intentional colloquialisms, case and punctuation. Keep future frequency, n-gram and personalization support separate from candidate generation and confidence thresholds. A compact model is a future option, not required to run the keyboard.
- Treat character hit detection separately from function-key activation. Avoid allowing letter correction to redirect a touch to a language, enter, backspace or symbol-mode key. Require deliberate activation for language switching.
- Don't persist raw touch traces or typing history by default. Future adaptation should store bounded local statistics, decay them, permit reset, and never train from a sensitive editor.
- Retain the MIT license for QuickKeyboard's original code. Any external dependency and future external data must undergo its own license review; upstream license labels do not automatically cover dictionaries or model assets.

## Android's editing boundary

Primary references:

- [InputMethodService lifecycle and selection callbacks](https://developer.android.com/reference/android/inputmethodservice/InputMethodService)
- [InputConnection text, selection and batch-edit contract](https://developer.android.com/reference/android/view/inputmethod/InputConnection)
- [EditorInfo action and privacy flags](https://developer.android.com/reference/android/view/inputmethod/EditorInfo)
- [InputType class and variation flags](https://developer.android.com/reference/android/text/InputType)

Android supplies the active editor through InputConnection, not a universal message-sending API. A particular editor may expose IME_ACTION_SEND, but application-owned buttons or custom chat controls can send independently. The keyboard must not assume a send event is observable. A vanished, restarted, hidden or switched input session invalidates all pending correction work.

The editor may return null, incomplete text, or reject an operation. Treat those outcomes as reasons to skip correction. Use a short snapshot of the text before the cursor, a session/revision token, and a collapsed selection; verify these before every delayed or manual replacement and undo. Never use an asynchronous callback to blindly target whatever editor is current. Cancel at explicit editor actions, cursor movement, and input lifecycle changes. Use batch edits for coherent selection updates; batch edits do not make a sequence of delete/commit operations universally atomic. The platform measures many editing lengths in UTF-16 code units; handle surrogate pairs for deletion.

Trust sensitivity flags conservatively: password variations (including visible, web and numeric passwords), no-personalized-learning, numeric/PIN-like and unknown input classes should disable language analysis and recording. Explicit private mode should do the same, and generated suggestions should not expose a previous editor's contents. A host app can misreport flags, so no IME can guarantee identification of every sensitive field.

No source or asset from the reference keyboards is required for 0.1.0.
