# QuickKeyboard 0.1.0 — physical-device acceptance checklist

Target: Samsung Galaxy A16 (ARM64), Android 17. This table describes tests to perform; it is **not** evidence that the cases passed. Use dummy data, especially for sensitive fields.

## Installation and basic input

| Case | Procedure | Expected |
|---|---|---|
| First start | Install APK, open QuickKeyboard, enable the input method and select it. | Android shows the system enable warning; keyboard appears in a text field without a crash. |
| Cold/warm start | Open keyboard after a reboot, then repeat 20 times across different apps. | Inputs are accepted with no noticeable hangs, crashes or stale suggestions. |
| RU, EN, PL | Type short text in each layout; enter 'ё' and Polish diacritics using supported key gestures. | Correct characters are committed. Language changes are intentional only. |
| Fast typing | Type a 100-character paragraph quickly and compare with intended key sequence. | No duplicate or dropped presses caused by correction scheduling. |
| Backspace | Delete text, mixed-language words, and a supplementary-plane emoji. | A backspace does not leave a broken surrogate. |
| Function keys | Repeatedly press letter keys nearest space/language, edge keys and space near both its boundaries. | No accidental language/mode change; space and edge letters are reachable. |
| Deliberate switch | Activate the dedicated language control as configured; try moving across space. | Deliberate switch succeeds; moving on space alone does not switch. |
| Symbols/rotation | Switch to digits/symbols, rotate portrait to landscape and return. | No overlap, hidden critical keys, wrong output or unexpected changes of mode. |
| Settings | Change delay, height, theme and any implemented preferences, then restart keyboard. | Supported settings persist and are usable without overlap. |

## Correction and lifecycle

| Case | Procedure | Expected |
|---|---|---|
| Delayed correction | Default 3 s; type 'язвк менчется ' then continue typing for 2 s. Stop and wait. | Text remains unchanged while actively typing; eligible mistakes change only after idle time. |
| Explicit corrections | Independently test 'скачатт', 'новуб', 'знаб', 'клавишы'. | Corrections match agreed examples in supported cases. |
| Conversational language | Type 'у мя ща скок ваще че мб хз прога'. | Preserve all deliberate expressions; do not normalize style. |
| Manual correction | Type a supported mistake and tap the correction control. | Correction applies to eligible current text only. |
| Undo | Immediately tap undo after a correction. | Exactly the previous text is restored, not a previous field. |
| Suggestion-only | Enable suggestion-only mode; type a supported mistake and wait. | No automatic replacement. Manual application remains deliberate. |
| Cancel on typing | Type a mistake; resume typing at the end of the pause interval. Repeat 20 times. | New edits survive; stale inference never overwrites newer text. |
| Cursor move | Type a typo, move cursor before/during the delay, wait; repeat with a range selected. | No automatic replacement or stale undo at the new location. |
| App/field switch | Start a typo in one field, switch immediately to another field and another app. | No correction in either editor from the old session; no old suggestion appears. |
| Hide/reopen | Start a typo, dismiss keyboard before deadline, reopen. | No stale correction or undo leaks into new session. |
| Submit | Test an IME send/done action and a host-app send button before deadline. | No post-submit replacement; keyboard must not claim universal send-event detection. |
| Mixed script | Type RU and EN words in one sentence, then PL. | Layout does not change itself; valid mixed text is not forcibly transliterated. |
| Unknown text | Type a name, random token, URL, handle, number, emoji. | Unsupported/uncertain spellings remain intact. |
| Host editor | Test standard EditText, browser forms, messaging editor and search field. | If editor access is unavailable or inconsistent, skip correction rather than risk text loss. |

## Privacy

| Case | Procedure | Expected |
|---|---|---|
| Password/PIN | Type dummy typo-like values in text password, visible/web password, numeric password and PIN fields. | No analysis, suggestions, correction or personalization. |
| No learning | Use a known private/no-personalized-learning editor and test dummy words. | No context analysis, persistent learning or delayed edits. |
| Private mode | Enable explicit private mode, test typing, switch editors. | No analysis/learning; no previous editor's suggestion. |
| Offline | Disable network and test all supported functions. | Input and correction remain local and usable. |
| APK inspection | Inspect manifest permissions, signing certificate, and native ABI. | No Internet permission; ARM64 library present; signature verifies. |
| Update | Install a subsequent test release over the first without uninstall. | Must use identical signing identity and application ID; debug builds signed differently may not update. |

Record Android version/build, app version, result and reproduction steps for failures. Do not enable Android's IME debug logging when entering real credentials.
