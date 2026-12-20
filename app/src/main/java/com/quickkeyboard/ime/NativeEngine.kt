package com.quickkeyboard.ime

/**
 * In-process bridge to the Rust text engine. No text is persisted or sent
 * anywhere. If loading or calling JNI fails, preserve the original input.
 */
object NativeEngine {
    val available: Boolean = try {
        System.loadLibrary("quickkeyboard_engine")
        true
    } catch (_: LinkageError) {
        false
    } catch (_: SecurityException) {
        false
    }

    private external fun nativeCorrect(text: String): String?
    private external fun nativeSuggest(text: String): String?

    fun correct(text: String): String {
        if (!available) return text
        return try {
            nativeCorrect(text) ?: text
        } catch (_: LinkageError) {
            text
        } catch (_: RuntimeException) {
            text
        }
    }

    fun suggest(text: String): List<String> {
        if (!available) return emptyList()
        return try {
            nativeSuggest(text).orEmpty().lineSequence().filter { it.isNotBlank() }.take(3).toList()
        } catch (_: LinkageError) {
            emptyList()
        } catch (_: RuntimeException) {
            emptyList()
        }
    }
}
