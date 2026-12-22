//! Local text correction and weighted typo suggestions for QuickKeyboard.
//! No logging, I/O, network, persistent learning, or outside models.

mod lexicon;
use lexicon::{BIGRAMS, PROTECTED, SAFE_TYPOS, WORDS};
use std::{collections::BTreeMap, sync::OnceLock};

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

// Each word stores independent frequency ranks for Russian, Polish and English.
type Lexeme = [u16; 3];
fn dictionary() -> &'static BTreeMap<&'static str, Lexeme> {
    static DICT: OnceLock<BTreeMap<&'static str, Lexeme>> = OnceLock::new();
    DICT.get_or_init(|| {
        let mut words = BTreeMap::<&str, Lexeme>::new();
        for (lang, data) in [
            include_str!("../data/ru.tsv"),
            include_str!("../data/pl.tsv"),
            include_str!("../data/en.tsv"),
        ]
        .iter()
        .enumerate()
        {
            for (rank, line) in data.lines().enumerate() {
                if let Some((word, _)) = line.split_once('\t') {
                    // Relative rank rather than raw corpus size works across languages.
                    let weight = match rank {
                        0..=999 => 32,
                        1000..=4999 => 26,
                        5000..=14999 => 20,
                        15000..=29999 => 14,
                        _ => 8,
                    };
                    words.entry(word).or_default()[lang] = weight;
                }
            }
        }
        for &(word, weight) in WORDS {
            let entry = words.entry(word).or_default();
            if word_script(word) == Some(Script::Cyrillic) {
                entry[0] = entry[0].max(weight);
            } else if entry[1] == 0 && entry[2] == 0 {
                entry[1] = weight;
                entry[2] = weight;
            }
        }
        for &word in PROTECTED {
            match word_script(word) {
                Some(Script::Cyrillic) => {
                    let entry = words.entry(word).or_default();
                    entry[0] = entry[0].max(30);
                }
                Some(Script::Latin) => {
                    let entry = words.entry(word).or_default();
                    if entry[1] == 0 && entry[2] == 0 {
                        entry[1] = 30;
                        entry[2] = 30;
                    }
                }
                None => {}
            }
        }
        words
    })
}

fn known(word: &str) -> bool {
    protected(word) || dictionary().contains_key(word)
}

fn safe_replacement(word: &str) -> Option<&'static str> {
    // Reviewed typos take precedence over noisy subtitle-corpus entries.
    if protected(word) {
        return None;
    }
    SAFE_TYPOS
        .iter()
        .find_map(|(typo, fix)| (*typo == word).then_some(*fix))
}

fn likely_language(previous: &str) -> Option<usize> {
    let weights = dictionary().get(previous)?;
    match weights {
        [0, pl, 0] if *pl > 0 => Some(1),
        [0, 0, en] if *en > 0 => Some(2),
        [0, pl, en] if *pl >= *en + 12 => Some(1),
        [0, pl, en] if *en >= *pl + 12 => Some(2),
        _ => None,
    }
}

// Correct genuine words only in a narrow, unambiguous syntactic context.
fn context_replacement(word: &str, next: &str, following: &str) -> Option<&'static str> {
    const INFINITIVES: &[&str] = &[
        "поменять", "переставить", "заменить", "сделать", "исправить",
        "добавить", "убрать", "скачать", "проверить", "настроить", "поставить",
        "перенести", "увеличить", "уменьшить", "переделать", "купить",
    ];
    if word == "над"
        && (INFINITIVES.contains(&next)
            || (["местами", "сначала", "тоже", "ещё", "еще"].contains(&next)
                && INFINITIVES.contains(&following)))
    {
        Some("надо")
    } else {
        None
    }
}

fn next_word(segment: Option<&str>) -> String {
    segment
        .and_then(|s| token_parts(s.trim_end_matches(char::is_whitespace)))
        .map(|(_, w, _)| w.to_lowercase())
        .unwrap_or_default()
}

/// Correct reviewed typos and high-confidence dictionary matches.
/// Ambiguous matches remain suggestions; low-confidence unknown words are preserved.
/// The IME is responsible for delay, input snapshots, undo, sensitive fields,
/// and verifying that it still owns the text before any replacement.
pub fn correct(text: &str) -> String {
    if text.len() > MAX_INPUT_BYTES {
        return text.to_owned();
    }
    let mut result = String::with_capacity(text.len());
    let mut previous = String::new();
    let segments: Vec<_> = text.split_inclusive(char::is_whitespace).collect();
    for (index, &with_space) in segments.iter().enumerate() {
        let segment = with_space.trim_end_matches(char::is_whitespace);
        let suffix = &with_space[segment.len()..];
        let fix = token_parts(segment).and_then(|(before, word, after)| {
            let style = casing(word)?;
            let lower = word.to_lowercase();
            // The common all-uppercase case is intentionally not touched.
            let fixed = safe_replacement(&lower)
                .or_else(|| {
                    if lower != "над" || !after.is_empty() {
                        return None;
                    }
                    let next = next_word(segments.get(index + 1).copied());
                    let following = next_word(segments.get(index + 2).copied());
                    context_replacement(&lower, &next, &following)
                })
                .or_else(|| confident_replacement(&lower, &previous))?;
            Some((before, styled(fixed, style), after))
        });
        if let Some((before, fixed, after)) = fix {
            result.push_str(before);
            previous = fixed.to_lowercase();
            result.push_str(&fixed);
            result.push_str(after);
        } else {
            if let Some((_, word, _)) = token_parts(segment) {
                previous = word.to_lowercase();
            }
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
    let russian = ["йцукенгшщзх", "фывапролджэ", "ячсмитьбю"];
    let rows = if script(c)? == Script::Cyrillic {
        russian
    } else {
        roman
    };
    for (row, keys) in rows.iter().enumerate() {
        if let Some(col) = keys.chars().position(|key| key == c) {
            let offsets = if script(c) == Some(Script::Cyrillic) { [0i16, 0, 10] } else { [0i16, 5, 15] };
            return Some((col as i16 * 10 + offsets[row], row as i16 * 10));
        }
    }
    None
}

fn base_char(c: char) -> char {
    match c {
        'ё' => 'е',
        'ъ' => 'ь',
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

// Frequent word buckets make the multi-edit fallback independent of the full
// dictionary size. Construct once, then restrict each search by script/length.
type FrequentWord = (&'static str, Vec<char>);
type FrequentBuckets = Vec<Vec<FrequentWord>>;
fn frequent_buckets() -> &'static FrequentBuckets {
    static BUCKETS: OnceLock<FrequentBuckets> = OnceLock::new();
    BUCKETS.get_or_init(|| {
        let mut buckets = vec![Vec::new(); 2 * (MAX_WORD_CHARS + 1)];
        for (&word, weights) in dictionary() {
            if weights.iter().copied().max().unwrap_or(0) < 20 {
                continue;
            }
            let chars: Vec<char> = word.chars().collect();
            if chars.len() > MAX_WORD_CHARS {
                continue;
            }
            let offset = match word_script(word) {
                Some(Script::Cyrillic) => 0,
                Some(Script::Latin) => MAX_WORD_CHARS + 1,
                None => continue,
            };
            buckets[offset + chars.len()].push((word, chars));
        }
        buckets
    })
}

// At most two edits cannot replace or remove more than two characters.
// Check multiset overlap before running the more expensive weighted distance.
fn possible_two_edits(a: &[char], b: &[char]) -> bool {
    let mut used = [false; MAX_WORD_CHARS];
    let mut common = 0;
    for c in a {
        if let Some(i) = b.iter().enumerate().position(|(i, v)| !used[i] && c == v) {
            used[i] = true;
            common += 1;
        }
    }
    a.len().max(b.len()) - common <= 2
}

// Enumerate single-edit neighbors directly in the full dictionary; use
// frequency/length buckets for multi-edit candidates when single edits are weak.
fn ranked_candidates(word: &str, previous: &str) -> Vec<(i32, u16, &'static str)> {
    let Some(token_script) = word_script(word) else {
        return vec![];
    };
    let alphabet = if token_script == Script::Cyrillic {
        "абвгдеёжзийклмнопрстуфхцчшщъыьэюя"
    } else {
        "abcdefghijklmnopqrstuvwxyząćęłńóśźż"
    };
    let chars: Vec<char> = word.chars().collect();
    let len = chars.len();
    let mut matches = BTreeMap::<&str, u16>::new();
    let mut lookup = |variant: &[char], cost: u16| {
        let key: String = variant.iter().collect();
        if key != word {
            if let Some((&candidate, _)) = dictionary().get_key_value(key.as_str()) {
                matches.entry(candidate).and_modify(|v| *v = (*v).min(cost)).or_insert(cost);
            }
        }
    };
    for (i, &original) in chars.iter().enumerate() {
        let mut variant = chars.clone();
        variant.remove(i);
        lookup(&variant, 100);
        for c in alphabet.chars() {
            if c != original {
                variant = chars.clone();
                variant[i] = c;
                lookup(&variant, replacement_cost(original, c));
            }
        }
        if i + 1 < len {
            variant = chars.clone();
            variant.swap(i, i + 1);
            lookup(&variant, 60);
        }
    }
    for i in 0..=len {
        for c in alphabet.chars() {
            let mut variant = chars.clone();
            variant.insert(i, c);
            lookup(&variant, 100);
        }
    }
    // Keep multi-edit searches bounded to common words with similar length
    // and character overlap. Skip them when a convincing direct neighbor exists.
    if (5..=MAX_WORD_CHARS).contains(&len)
        && !matches.iter().any(|(candidate, cost)| {
            *cost <= 60 && dictionary().get(candidate)
                .is_some_and(|weights| weights.iter().any(|&w| w >= 26))
        })
    {
        let offset = if token_script == Script::Cyrillic { 0 } else { MAX_WORD_CHARS + 1 };
        for size in len.saturating_sub(2)..=(len + 2).min(MAX_WORD_CHARS) {
            for (candidate, candidate_chars) in &frequent_buckets()[offset + size] {
                if *candidate == word || matches.contains_key(candidate)
                    || !possible_two_edits(&chars, candidate_chars)
                {
                    continue;
                }
                let cost = distance(word, candidate);
                if cost <= 180 {
                    matches.insert(candidate, cost);
                }
            }
        }
    }
    let preferred = likely_language(previous);
    let mut ranked: Vec<_> = matches
        .into_iter()
        .filter_map(|(candidate, cost)| {
            if cost > if len < 5 { 100 } else { 180 } {
                return None;
            }
            let weights = dictionary().get(candidate)?;
            let frequency = *weights.iter().max()?;
            let context = preferred.map_or(0, |lang| {
                if weights[lang] > 0 { 14 } else { -14 }
            });
            let bigram = if BIGRAMS.contains(&(previous, candidate)) { 30 } else { 0 };
            Some((i32::from(cost) - i32::from(frequency) - context - bigram, cost, candidate))
        })
        .collect();
    ranked.sort_unstable_by(|a, b| a.0.cmp(&b.0).then_with(|| a.2.cmp(b.2)));
    ranked
}

fn confident_replacement(word: &str, previous: &str) -> Option<&'static str> {
    let len = word.chars().count();
    if len < 3 || known(word) {
        return None;
    }
    // Do not autocorrect an unfinished valid prefix.
    if dictionary().range::<str, _>((std::ops::Bound::Included(word), std::ops::Bound::Unbounded)).next().is_some_and(|(w, _)| w.starts_with(word)) {
        return None;
    }
    let ranked = ranked_candidates(word, previous);
    let &(score, cost, candidate) = ranked.first()?;
    let frequency = dictionary().get(candidate)?.iter().copied().max()?;
    let margin = if len == 3 || cost > 120 { 16 } else { 12 };
    if ranked.get(1).is_some_and(|next| next.0 < score + margin) {
        return None;
    }
    // A short word is more ambiguous. For longer unknown words, two nearby
    // substitutions/transpositions can be safe when a common candidate wins.
    if (cost <= 60 && (len >= 4 || frequency >= 26))
        || (cost == 100 && len >= 5 && (frequency >= 26 || len != candidate.chars().count()))
        || (cost <= 120 && len >= 6 && frequency >= 26)
        || (cost <= 155 && len >= 8 && frequency >= 26)
    {
        Some(candidate)
    } else {
        None
    }
}

fn candidates(word: &str, previous: &str) -> Vec<String> {
    let Some(style) = casing(word) else {
        return vec![];
    };
    let lower = word.to_lowercase();
    if let Some(fix) = safe_replacement(&lower) {
        return vec![styled(fix, style)];
    }
    if known(&lower) || !(3..=MAX_WORD_CHARS).contains(&lower.chars().count()) {
        return vec![];
    }
    ranked_candidates(&lower, previous)
        .into_iter()
        .take(3)
        .map(|(_, _, candidate)| styled(candidate, style))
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
    fn large_multilingual_lexicon() {
        assert!(dictionary().len() >= 100_000);
        assert!(dictionary().contains_key("farming"));
        assert_eq!(correct("poe2 farminf"), "poe2 farming");
        assert_eq!(correct("I am farming dzęikuję"), "I am farming dziękuję");
        assert_eq!(correct("бля чел фармить билд"), "бля чел фармить билд");
        assert_eq!(correct("приве клавиатур не знаю test"), "приве клавиатур не знаю test");
    }

    #[test]
    fn actual_typing_feedback_and_context() {
        assert_eq!(
            correct("симаолв и язык над местами поменять. как видишь т9 тож не оч пока чтт работает"),
            "символы и язык надо местами поменять. как видишь т9 тож не оч пока что работает"
        );
        assert_eq!(correct("над домом над мостом"), "над домом над мостом");
        assert_eq!(correct("над сначала исправить"), "надо сначала исправить");
        assert_eq!(correct("над поменять"), "надо поменять");
        assert_eq!(correct("разрншаю"), "разрешаю");
    }

    #[test]
    fn current_feedback_typos() {
        assert_eq!(
            correct("добавь буыер обмпна со скриншотами. сам аидишь, нихуя не работает"),
            "добавь буфер обмена со скриншотами. сам видишь, нихуя не работает"
        );
        assert_eq!(correct("квикдок квикклаву quickdock quickkeyboard"), "квикдок квикклаву quickdock quickkeyboard");
        assert_eq!(correct("wydaje mi się, że language działa"), "wydaje mi się, że language działa");
    }

    #[test]
    fn multi_edit_search_uses_full_frequency_data() {
        assert!(possible_two_edits(&['a', 'b', 'c'], &['a', 'd', 'e']));
        assert!(!possible_two_edits(&['a', 'b', 'c'], &['x', 'y', 'z']));
        // Two errors, not an explicit typo pair: search beyond starter WORDS.
        let candidates = ranked_candidates("симвооыы", "");
        assert!(candidates.iter().any(|x| x.2 == "символы"));
    }

    #[test]
    fn oversized_input_is_left_intact() {
        let text = "teh ".repeat(3000);
        assert_eq!(correct(&text), text);
        assert!(suggest(&text).is_empty());
    }
}

