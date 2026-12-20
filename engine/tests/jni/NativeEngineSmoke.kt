package com.quickkeyboard.ime

/** Host-JVM smoke test; checks the actual JNI exports and Unicode round trips. */
fun main() {
    check(NativeEngine.available) { "Unable to load quickkeyboard_engine" }
    check(NativeEngine.correct("язвк менчется скачатт новуб знаб клавишы") ==
        "язык меняется скачать новую знаю клавиши")
    check(NativeEngine.correct("Язвк, teh! Dizękuję. 🔥") == "Язык, the! Dziękuję. 🔥")
    check(NativeEngine.correct("🤷‍♂️\u0000 test\nязвк") == "🤷‍♂️\u0000 test\nязык")
    val malformed = "\ud800 язвк"
    check(NativeEngine.correct(malformed) == malformed) { "Malformed UTF-16 changed" }
    check(NativeEngine.suggest(malformed).isEmpty())
    check(NativeEngine.correct("у мя ща скок ваще че мб хз прога") == "у мя ща скок ваще че мб хз прога")
    check(NativeEngine.suggest("хочу скачатт") == listOf("скачать"))
    check("кнопка" in NativeEngine.suggest("кноппка"))
    check(NativeEngine.suggest("https://teh.com").isEmpty())
    check(NativeEngine.correct("") == "")
    println("NativeEngine host JNI smoke test passed")
}
