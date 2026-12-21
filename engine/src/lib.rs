//! Local text correction and weighted typo suggestions for QuickKeyboard.
//! No logging, I/O, network, persistent learning, or outside models.

mod lexicon;
use lexicon::{BIGRAMS, PROTECTED, SAFE_TYPOS, WORDS};

const MAX_INPUT_BYTES: usize = 8192;
const MAX_WORD_CHARS: usize = 32;

#[derive(Clone, Copy, PartialEq, Eq)]
enum Script {
    Cyrillic,
    Latin,
}

fn script(c: char) -> Option<Script> {
    if ('а'..='я').contains(&c) || c == 'ё' {
        Some(Script::Cyrillic)
    } else if c.is_ascii_lowercase() || "ąćęłńóśźż".contains(c) {
        Some(Script::Latin)
    } else {
        None
    }
}

fn word_script(word: &str) -> Option<Script> {
    let mut chars = word.chars();
    let first = script(chars.next()?)?;
    if chars.all(|c| script(c) == Some(first)) {
        Some(first)
    } else {
        None
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum Style {
    Lower,
    Title,
}

fn casing(word: &str) -> Option<Style> {
    if word.chars().all(|c| c.is_lowercase()) {
        Some(Style::Lower)
    } else if word.chars().all(|c| c.is_uppercase()) {
        // Acronyms/all-uppercase identifiers are left untouched.
        None
    } else {
        let mut chars = word.chars();
        if chars.next()?.is_uppercase() && chars.all(|c| c.is_lowercase()) {
            Some(Style::Title)
        } else {
            None
        }
    }
}

fn styled(word: &str, style: Style) -> String {
    match style {
        Style::Lower => word.to_owned(),
        Style::Title => {
            let mut chars = word.chars();
            match chars.next() {
                Some(first) => first.to_uppercase().collect::<String>() + chars.as_str(),
                None => String::new(),
            }
        }
    }
}

fn outer_punctuation(c: char) -> bool {
    matches!(
        c,
        '.' | ','
            | '!'
            | '?'
            | ':'
            | ';'
            | '('
            | ')'
            | '['
            | ']'
            | '{'
            | '}'
            | '"'
            | '\''
            | '«'
            | '»'
            | '“'
            | '”'
            | '‘'
            | '’'
            | '„'
            | '…'
    )
}

/// Accept only a single purely alphabetic token surrounded by ordinary
/// punctuation. URLs, paths, email addresses, numbers, handles, and mixed-script
/// or mixed-case identifiers cannot pass this gate.
fn token_parts(segment: &str) -> Option<(&str, &str, &str)> {
    let body_start = segment.find(|c| !outer_punctuation(c))?;
    let trimmed = segment[body_start..].trim_end_matches(outer_punctuation);
    if trimmed.is_empty() || trimmed.chars().count() > MAX_WORD_CHARS {
        return None;
    }
    let body_end = body_start + trimmed.len();
    let low = trimmed.to_lowercase();
    word_script(&low)?;
    Some((&segment[..body_start], trimmed, &segment[body_end..]))
}

fn protected(word: &str) -> bool {
    PROTECTED.contains(&word)
}

fn known(word: &str) -> bool {
    protected(word) || WORDS.iter().any(|(candidate, _)| *candidate == word)
}

fn safe_replacement(word: &str) -> Option<&'static str> {
    if known(word) {
        return None;
    }
    SAFE_TYPOS
        .iter()
        .find_map(|(typo, fix)| (*typo == word).then_some(*fix))
}

/// Correct reviewed typos and high-confidence, single-edit dictionary matches.
/// Ambiguous matches remain suggestions; low-confidence unknown words are preserved.
/// The IME is responsible for delay, input snapshots, undo, sensitive fields,
/// and verifying that it still owns the text before any replacement.
pub fn correct(text: &str) -> String {
    if text.len() > MAX_INPUT_BYTES {
        return text.to_owned();
    }
    let mut result = String::with_capacity(text.len());
    for with_space in text.split_inclusive(char::is_whitespace) {
        let segment = with_space.trim_end_matches(char::is_whitespace);
        let suffix = &with_space[segment.len()..];
        let fix = token_parts(segment).and_then(|(before, word, after)| {
            let style = casing(word)?;
            let lower = word.to_lowercase();
            // The common all-uppercase case is intentionally not touched.
            let fixed = safe_replacement(&lower).or_else(|| confident_replacement(&lower))?;
            Some((before, styled(fixed, style), after))
        });
        if let Some((before, fixed, after)) = fix {
            result.push_str(before);
            result.push_str(&fixed);
            result.push_str(after);
        } else {
            result.push_str(segment);
        }
        result.push_str(suffix);
    }
    result
}

fn coordinate(c: char) -> Option<(i16, i16)> {
    // Coordinates in tenths of a key width, approximate conventional QWERTY
    // and ЙЦУКЕН staggering. Polish diacritics map to their base character.
    let c = base_char(c);
    let roman = ["qwertyuiop", "asdfghjkl", "zxcvbnm"];
    let russian = ["йцукенгшщзхъ", "фывапролджэ", "ячсмитьбюё"];
    let rows = if script(c)? == Script::Cyrillic {
        russian
    } else {
        roman
    };
    for (row, keys) in rows.iter().enumerate() {
        if let Some(col) = keys.chars().position(|key| key == c) {
            let offsets = [0i16, 3, 8];
            return Some((col as i16 * 10 + offsets[row], row as i16 * 10));
        }
    }
    None
}

fn base_char(c: char) -> char {
    match c {
        'ą' => 'a',
        'ć' => 'c',
        'ę' => 'e',
        'ł' => 'l',
        'ń' => 'n',
        'ó' => 'o',
        'ś' => 's',
        'ź' | 'ż' => 'z',
        _ => c,
    }
}

fn replacement_cost(a: char, b: char) -> u16 {
    if a == b {
        0
    } else if base_char(a) == base_char(b) {
        45
    } else if script(a) == script(b) {
        if let (Some((ax, ay)), Some((bx, by))) = (coordinate(a), coordinate(b)) {
            let dx = ax - bx;
            let dy = ay - by;
            if dx * dx + dy * dy <= 155 {
                return 55;
            }
        }
        100
    } else {
        100
    }
}

/// Weighted optimal-string-alignment distance, a restricted Damerau–Levenshtein
/// variant. Neighbor substitutions and adjacent transpositions are cheaper.
fn distance(a: &str, b: &str) -> u16 {
    let a: Vec<char> = a.chars().collect();
    let b: Vec<char> = b.chars().collect();
    let mut two_back = vec![0u16; b.len() + 1];
    let mut previous: Vec<u16> = (0..=b.len()).map(|i| (i as u16) * 100).collect();
    let mut row = vec![0u16; b.len() + 1];
    for i in 1..=a.len() {
        row[0] = (i as u16) * 100;
        for j in 1..=b.len() {
            let insertion = row[j - 1] + 100;
            let deletion = previous[j] + 100;
            let substitution = previous[j - 1] + replacement_cost(a[i - 1], b[j - 1]);
            let mut best = insertion.min(deletion).min(substitution);
            if i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1] {
                best = best.min(two_back[j - 2] + 60);
            }
            row[j] = best;
        }
        std::mem::swap(&mut two_back, &mut previous);
        std::mem::swap(&mut previous, &mut row);
    }
    previous[b.len()]
}

/// A conservative single-edit gate. Match only a unique high-confidence
/// candidate; do not auto-complete prefixes or substitute ambiguous vocabulary.
fn confident_replacement(word: &str) -> Option<&'static str> {
    let len = word.chars().count();
    let token_script = word_script(word)?;
    if len < 4 || known(word) || WORDS.iter().any(|(w, _)| w.starts_with(word)) {
        return None;
    }
    let mut best: Option<(u16, &'static str)> = None;
    let mut runner_up = u16::MAX;
    for &(candidate, _) in WORDS {
        if word_script(candidate) != Some(token_script)
            || len.abs_diff(candidate.chars().count()) > 1
        {
            continue;
        }
        let cost = distance(word, candidate);
        // Include competing less-frequent words when checking ambiguity.
        if cost > 125 {
            continue;
        }
        if best.is_some_and(|(_, w)| w == candidate) {
            continue;
        }
        if best.is_none_or(|(score, _)| cost < score) {
            if let Some((score, _)) = best {
                runner_up = runner_up.min(score);
            }
            best = Some((cost, candidate));
        } else {
            runner_up = runner_up.min(cost);
        }
    }
    let (cost, candidate) = best?;
    if runner_up < cost + 25 {
        return None;
    }
    // Neighbor substitutions/transpositions, diacritics, or a single insertion
    // or deletion on longer words. Arbitrary same-length substitutions are
    // suggestion-only because they may be valid unlisted vocabulary.
    if cost <= 60 || (cost == 100 && len >= 5 && len != candidate.chars().count()) {
        Some(candidate)
    } else {
        None
    }
}

fn candidates(word: &str, previous: &str) -> Vec<String> {
    let (style, lower) = match casing(word) {
        Some(style) => (style, word.to_lowercase()),
        None => return vec![],
    };
    let Some(token_script) = word_script(&lower) else {
        return vec![];
    };
    if known(&lower) {
        return vec![];
    }
    if let Some(fix) = safe_replacement(&lower) {
        return vec![styled(fix, style)];
    }

    let len = lower.chars().count();
    if !(3..=MAX_WORD_CHARS).contains(&len) {
        return vec![];
    }

    let max_cost = if len < 5 { 100 } else { 160 };
    let mut ranked = Vec::<(i32, &str)>::new();
    for &(candidate, frequency) in WORDS {
        if word_script(candidate) != Some(token_script)
            || len.abs_diff(candidate.chars().count()) > 1
        {
            continue;
        }
        let cost = distance(&lower, candidate);
        if cost == 0 || cost > max_cost {
            continue;
        }
        let bigram = BIGRAMS.contains(&(previous, candidate));
        let score = i32::from(cost) - i32::from(frequency) - if bigram { 30 } else { 0 };
        ranked.push((score, candidate));
    }
    ranked.sort_unstable_by(|a, b| a.0.cmp(&b.0).then_with(|| a.1.cmp(b.1)));
    ranked.dedup_by_key(|item| item.1);
    ranked
        .into_iter()
        .take(3)
        .map(|(_, candidate)| styled(candidate, style))
        .collect()
}

/// Return up to three suggestions for the last ordinary word in the given
/// text; ambiguous suggestions require an explicit confirmation.
pub fn suggest(text: &str) -> Vec<String> {
    if text.len() > MAX_INPUT_BYTES {
        return vec![];
    }
    let mut segments = text.split_whitespace().rev();
    let Some((_, word, _)) = segments.next().and_then(token_parts) else {
        return vec![];
    };
    let previous = segments
        .next()
        .and_then(token_parts)
        .map(|(_, word, _)| word.to_lowercase())
        .unwrap_or_default();
    candidates(word, &previous)
}

mod ffi {
    use super::{correct, suggest};
    use jni::{
        objects::{JObject, JString},
        sys::jstring,
        JNIEnv,
    };
    use std::{
        panic::{catch_unwind, AssertUnwindSafe},
        ptr,
    };

    fn invoke(
        mut env: JNIEnv<'_>,
        input: JString<'_>,
        action: impl FnOnce(&str) -> String,
    ) -> jstring {
        // Never allow Rust panics across the JNI boundary, nor dereference a
        // null Java string. A null result makes Kotlin preserve original text.
        catch_unwind(AssertUnwindSafe(|| {
            if input.is_null() {
                return ptr::null_mut();
            }
            let Ok(java_text) = env.get_string(&input) else {
                return ptr::null_mut();
            };
            // Strict decoding avoids accidentally rewriting a lone UTF-16
            // surrogate as replacement-character text. Kotlin keeps original.
            let Ok(text) = cesu8::from_java_cesu8(java_text.to_bytes()) else {
                return ptr::null_mut();
            };
            env.new_string(action(&text))
                .map(JString::into_raw)
                .unwrap_or(ptr::null_mut())
        }))
        .unwrap_or(ptr::null_mut())
    }

    #[no_mangle]
    pub extern "system" fn Java_com_quickkeyboard_ime_NativeEngine_nativeCorrect(
        env: JNIEnv,
        _receiver: JObject,
        input: JString,
    ) -> jstring {
        invoke(env, input, correct)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_quickkeyboard_ime_NativeEngine_nativeSuggest(
        env: JNIEnv,
        _receiver: JObject,
        input: JString,
    ) -> jstring {
        invoke(env, input, |text| suggest(text).join("\n"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn exact_user_examples() {
        assert_eq!(
            correct("язвк менчется скачатт новуб знаб клавишы"),
            "язык меняется скачать новую знаю клавиши"
        );
    }

    #[test]
    fn slang_and_nonstandard_words_survive() {
        let text = "у мя ща скок ваще че мб хз прога клава щас норм nwm lol spoko";
        assert_eq!(correct(text), text);
        for word in text.split_whitespace().skip(2) {
            assert!(suggest(word).is_empty());
        }
    }

    #[test]
    fn mixed_languages_punctuation_whitespace_and_title_case() {
        assert_eq!(
            correct("Язвк,  teh!\tDizękuję.\n«Клавишы» 🔥 я"),
            "Язык,  the!\tDziękuję.\n«Клавиши» 🔥 я"
        );
        assert_eq!(
            correct("Hello, язык się меняется."),
            "Hello, язык się меняется."
        );
    }

    #[test]
    fn sensitive_looking_tokens_and_identifiers_are_untouched() {
        let text = "https://teh.com teh@example.com @teh #teh /teh teh/teh teh123 ZNAB ТЕH ЯЗВК ZnaB QuickKeyboard foo_bar test-язвк e-teh";
        assert_eq!(correct(text), text);
        for word in text.split_whitespace() {
            assert!(suggest(word).is_empty(), "{word}");
        }
    }

    #[test]
    fn high_confidence_fuzzy_typos_and_unknowns() {
        assert_eq!(correct("кноппка langugae xyzzy"), "кнопка language xyzzy");
        assert_eq!(
            correct("приве клавиатур не знаю test"),
            "приве клавиатур не знаю test"
        );
        assert_eq!(correct("привнт теллефон"), "привет телефон");
        assert_eq!(correct("настрофки проверрка"), "настройки проверка");
        assert!(suggest("кноппка").contains(&"кнопка".to_owned()));
        assert!(suggest("langugae").contains(&"language".to_owned()));
    }

    #[test]
    fn geometry_weights_and_transpositions() {
        assert!(distance("k", "l") < distance("k", "a"));
        assert!(distance("poweidz", "powiedz") <= 60);
        assert!(distance("z", "ż") < distance("z", "a"));
        assert_eq!(distance("язык", "язык"), 0);
    }

    #[test]
    fn suggestions_use_context_and_preserve_style() {
        assert_eq!(suggest("хочу Скачатт!"), vec!["Скачать"]);
        assert_eq!(suggest("po porstu"), vec!["prostu"]);
        assert_eq!(suggest(""), Vec::<String>::new());
    }

    #[test]
    fn oversized_input_is_left_intact() {
        let text = "teh ".repeat(3000);
        assert_eq!(correct(&text), text);
        assert!(suggest(&text).is_empty());
    }
}
