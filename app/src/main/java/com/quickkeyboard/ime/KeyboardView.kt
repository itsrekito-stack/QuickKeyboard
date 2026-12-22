package com.quickkeyboard.ime

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.BitmapFactory
import android.widget.ImageView
import android.widget.ScrollView
import java.io.File
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Each row owns hit testing. Letter zones include decorative gaps; function zones
 * require a deliberate press inside their inset visual bounds at both down and up.
 * A pointer never changes its target after touch-down.
 */
class KeyboardView(context: Context, private val listener: Listener) : LinearLayout(context) {
    interface Listener {
        fun onText(text: String)
        fun onDelete()
        fun onEnter()
        fun onCorrect()
        fun onUndo()
        fun onApplySuggestion()
        fun onSettings()
        fun onPrivateModeChanged(enabled: Boolean) {}
        fun onLanguageChanged(language: String) {}
        fun onClipboardOpen()
        fun onClipboardPaste(entry: ClipboardEntry)
        fun onClipboardClear()
    }

    private enum class Kind { TEXT, SPACE, LANG, SHIFT, DELETE, ENTER, SYMBOL, EMOJI, PAGE }
    private data class Key(val value: String, val label: String = value, val weight: Float = 1f,
                           val kind: Kind = Kind.TEXT, val description: String = label)
    private data class Palette(val background: Int, val letter: Int, val action: Int,
                               val text: Int, val muted: Int, val accent: Int, val pressed: Int)
    private var palette = makePalette()
    private var lang = Settings.language(context)
    private var shift = 0 // 0 lower, 1 once, 2 locked
    private var lastShift = 0L
    private var page = 0 // 0 letters, 1 numbers, 2 symbols, 3 emoji
    private var numericMode = false
    private var sensitive = false
    private var privateMode = Settings.privateMode(context)
    private var editorPrivate = false
    private var enterLabel = "↵"
    private var canUndo = false
    private var suggestion: String? = null
    private var extras: List<String> = emptyList()
    private var toolbar: LinearLayout? = null
    private var clipboardVisible = false
    private var clipboardItems: List<ClipboardEntry> = emptyList()

    fun setClipboardItems(items: List<ClipboardEntry>) {
        clipboardItems = items
        if (clipboardVisible) rebuild()
    }

    fun hideClipboard() {
        if (clipboardVisible) {
            clipboardVisible = false
            rebuild()
        }
    }

    private fun clipboardAllowed() = !sensitive && !editorPrivate && !privateMode

    private fun showClipboard() {
        if (!clipboardAllowed()) return
        clipboardVisible = true
        extras = emptyList()
        rebuild()
        listener.onClipboardOpen()
    }
    private val dpScale get() = resources.displayMetrics.density
    private fun dp(value: Float) = (value * dpScale).roundToInt()
    private fun dp(value: Int) = dp(value.toFloat())

    init {
        orientation = VERTICAL
        isFocusable = false
        clipChildren = true
        rebuild()
    }

    fun reloadSettings() {
        palette = makePalette()
        lang = Settings.language(context)
        privateMode = Settings.privateMode(context)
        extras = emptyList()
        clipboardVisible = false
        rebuild()
    }

    fun setCorrectionAvailable(canUndo: Boolean, suggestion: String? = null) {
        val effectiveUndo = canUndo && !sensitive
        val effectiveSuggestion = if (sensitive) null else suggestion
        if (this.canUndo == effectiveUndo && this.suggestion == effectiveSuggestion) return
        this.canUndo = effectiveUndo
        this.suggestion = effectiveSuggestion
        if (extras.isEmpty()) buildToolbar()
    }

    fun setSensitive(sensitive: Boolean) {
        if (this.sensitive == sensitive) return
        this.sensitive = sensitive
        if (sensitive) {
            hideClipboard()
            canUndo = false
            suggestion = null
            extras = emptyList()
        }
        buildToolbar()
    }

    fun setPrivateMode(enabled: Boolean) {
        if (privateMode == enabled) return
        privateMode = enabled
        if (enabled) hideClipboard()
        if (extras.isEmpty()) buildToolbar()
    }

    fun setEditorPrivate(enabled: Boolean) {
        if (editorPrivate == enabled) return
        editorPrivate = enabled
        if (enabled) hideClipboard()
        if (extras.isEmpty()) buildToolbar()
    }

    fun setNumericMode(enabled: Boolean) {
        if (numericMode == enabled) return
        numericMode = enabled
        if (!enabled) { page = 0; shift = 0 }
        extras = emptyList()
        rebuild()
    }

    fun setEnterLabel(label: String) {
        val safe = label.takeIf { it.isNotBlank() } ?: "↵"
        if (enterLabel != safe) {
            enterLabel = safe
            rebuild()
        }
    }

    fun setLanguage(language: String) {
        if (language !in listOf("ru", "pl") || language == lang) return
        lang = language
        shift = 0
        extras = emptyList()
        Settings.prefs(context).edit().putString(Settings.KEY_LANGUAGE, lang).apply()
        rebuild()
    }

    fun getLanguage(): String = lang

    private fun makePalette(): Palette {
        val dark = when (Settings.theme(context)) {
            "dark" -> true
            "light" -> false
            else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        return if (dark) Palette(0xff141820.toInt(), 0xff29313c.toInt(), 0xff202733.toInt(),
            0xfff1f5fb.toInt(), 0xffb3becd.toInt(), 0xff9ec9ff.toInt(), 0xff3d6187.toInt())
        else Palette(0xffe6ebf2.toInt(), Color.WHITE, 0xffd5deeb.toInt(),
            0xff202936.toInt(), 0xff505e72.toInt(), 0xff285d9c.toInt(), 0xffa6c8ef.toInt())
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun keyBackground(action: Boolean, accented: Boolean = false): StateListDrawable =
        StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), rounded(palette.pressed, Settings.radius(context)))
            val normal = rounded(if (action) palette.action else palette.letter, Settings.radius(context))
            if (accented) normal.setStroke(dp(1).coerceAtLeast(1), palette.accent)
            addState(intArrayOf(), normal)
        }

    private fun vib() {
        if (Settings.haptics(context)) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun rebuild() {
        // Detaching old rows also cancels every pending repeat and long press.
        removeAllViews()
        setBackgroundColor(palette.background)
        setPadding(dp(2), dp(2), dp(2), dp(3))
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        toolbar = bar
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, dp(36)))
        buildToolbar()
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val h = if (landscape) Settings.keyHeight(context).coerceAtMost(42) else Settings.keyHeight(context)
        if (clipboardVisible && clipboardAllowed()) {
            renderClipboard(h * rows().size)
        } else {
            for (keys in rows()) addView(KeyRow(keys), LayoutParams(LayoutParams.MATCH_PARENT, dp(h)))
        }
    }

    private fun barItem(label: String, description: String, enabled: Boolean, weight: Float,
                        accent: Boolean = false, callback: () -> Unit) {
        val bar = toolbar ?: return
        val view = TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = if (weight > 1f) 14f else 16f
            setTextColor(if (enabled) (if (accent) palette.accent else palette.text) else palette.muted)
            alpha = if (enabled) 1f else .45f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            contentDescription = description
            isClickable = enabled
            isFocusable = enabled
            isEnabled = enabled
            background = keyBackground(action = true, accented = accent && enabled)
            if (enabled) setOnClickListener { vib(); callback() }
        }
        val lp = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
        lp.setMargins(dp(2), dp(1), dp(2), dp(3))
        bar.addView(view, lp)
    }

    private fun buildToolbar() {
        toolbar?.removeAllViews() ?: return
        if (clipboardVisible) {
            barItem("←", "Back to keyboard", true, 1f) { hideClipboard() }
            barItem("Clipboard", "Clipboard history", false, 3f) {}
            barItem("Clear", "Clear clipboard history", true, 1.5f) { listener.onClipboardClear() }
            return
        }
        if (extras.isNotEmpty()) {
            val options = extras
            options.forEach { option ->
                barItem(option, "Insert $option", true, 1f) {
                    extras = emptyList()
                    listener.onText(option)
                    if (shift == 1) { shift = 0; rebuild() } else buildToolbar()
                }
            }
            barItem("×", "Close extra characters", true, .8f) {
                extras = emptyList()
                buildToolbar()
            }
            return
        }
        barItem("⚙", "QuickKeyboard settings", true, .8f) { listener.onSettings() }
        barItem("▣", "Open clipboard", clipboardAllowed(), .9f) { showClipboard() }
        val canCorrect = !sensitive && Settings.correctionMode(context) != "off"
        barItem("✓", "Correct text", canCorrect, .8f) { listener.onCorrect() }
        barItem(suggestion ?: if (sensitive) "Protected" else if (canCorrect) "RU · PL · EN" else "Autocorrect off",
            suggestion?.let { "Apply suggestion: $it" } ?: "Correction status",
            canCorrect && suggestion != null, 3f, suggestion != null) {
            listener.onApplySuggestion()
        }
        barItem("↶", "Undo last correction", canUndo && !sensitive, .8f, canUndo) { listener.onUndo() }
        barItem(if (privateMode || editorPrivate || sensitive) "●" else "○",
            if (editorPrivate) "Editor requests private mode" else if (privateMode || sensitive) "Private mode on" else "Enable private mode",
            !sensitive && !editorPrivate, .8f, privateMode || editorPrivate) {
            privateMode = !privateMode
            Settings.prefs(context).edit().putBoolean(Settings.KEY_PRIVATE, privateMode).apply()
            listener.onPrivateModeChanged(privateMode)
            buildToolbar()
        }
    }

    private fun renderClipboard(heightDp: Int) {
        val scroll = ScrollView(context).apply { isFillViewport = true }
        val list = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        if (clipboardItems.isEmpty()) {
            list.addView(TextView(context).apply {
                text = "Copy text or a screenshot, then open Clipboard.\nImages paste in apps that support image input."
                setTextColor(palette.muted)
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(16), dp(8), dp(16))
            })
        }
        for (entry in clipboardItems) {
            val item = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = keyBackground(action = true)
                isClickable = true
                isFocusable = true
                setOnClickListener { vib(); listener.onClipboardPaste(entry) }
            }
            if (entry is ClipboardEntry.Image) {
                val image = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    val path = File(ClipboardImageProvider.directory(context), entry.id).path
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    runCatching { BitmapFactory.decodeFile(path, bounds) }
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 240) sample *= 2
                    val options = BitmapFactory.Options().apply { inSampleSize = sample }
                    runCatching { setImageBitmap(BitmapFactory.decodeFile(path, options)) }
                }
                item.addView(image, LayoutParams(dp(72), dp(54)))
            }
            item.addView(TextView(context).apply {
                text = when (entry) {
                    is ClipboardEntry.Text -> entry.value
                    is ClipboardEntry.Image -> "Screenshot / image"
                }
                setTextColor(palette.text)
                textSize = 14f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(6), 0, 0, 0)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            list.addView(item, LayoutParams(LayoutParams.MATCH_PARENT, dp(64)).apply {
                bottomMargin = dp(4)
            })
        }
        scroll.addView(list)
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(heightDp)))
    }

    private fun letters(s: String): List<Key> = s.map { c ->
        val value = if (shift != 0) c.toString().uppercase(Locale.ROOT) else c.toString()
        Key(value)
    }

    private fun function(value: String, label: String, weight: Float, kind: Kind, desc: String = label) =
        Key(value, label, weight, kind, desc)

    private fun rows(): List<List<Key>> {
        val delete = function("", "⌫", if (lang == "ru" && page == 0) 1f else 1.5f, Kind.DELETE, "Backspace")
        if (numericMode) return listOf(
            letters("123") + delete.copy(weight = 1f),
            letters("456."),
            letters("789-"),
            letters("+0#") + function("", enterLabel, 1f, Kind.ENTER, "Enter")
        )
        val shiftKey = function("", if (shift == 2) "⇪" else "⇧", if (lang == "ru") 1f else 1.5f, Kind.SHIFT,
            if (shift == 2) "Caps lock enabled" else "Shift")
        val languageLabel = if (lang == "ru") "RU" else "PL/EN"
        val bottom = listOf(
            function("", if (page == 0) "?123" else "ABC", 1.15f, Kind.SYMBOL, "Switch letters and symbols"),
            function("", languageLabel, 1.15f, Kind.LANG,
                "Switch language, current $languageLabel" +
                    if (Settings.languageLongPress(context)) ", hold" else ""),
            Key(",", weight = .75f),
            function(" ", if (lang == "ru") "Русский" else "Polski / English", 4.85f, Kind.SPACE, "Space"),
            Key(".", weight = .75f),
            function("", enterLabel, 1.35f, Kind.ENTER, "Enter")
        )
        return when (page) {
            1 -> listOf(
                letters("1234567890"),
                letters("@#$%&-+()") + function("", "☺", 1f, Kind.EMOJI, "Emoji"),
                listOf(function("", "=\\<", 1.25f, Kind.PAGE, "More symbols")) + letters("*\"':;!?/") + delete,
                bottom
            )
            2 -> listOf(
                letters("~`|•√π÷×¶∆"),
                letters("£€¥©®™{}[]"),
                listOf(function("", "123", 1.25f, Kind.PAGE, "Numbers")) + letters("_\\<>^=§…") + delete,
                bottom
            )
            3 -> listOf(
                listOf("😀","😂","🤣","🙂","🙃","😉","😍","🥰","😎","🤨").map { Key(it) },
                listOf("😭","😅","😳","😴","😡","🤔","🙄","❤️","🔥","💀").map { Key(it) },
                listOf("👍","👎","👏","🙏","💯","✨","🎉","💪","🫡").map { Key(it) } + delete,
                bottom
            )
            else -> {
                val (first, second, third) = if (lang == "ru")
                    Triple("йцукенгшщзх", "фывапролджэ", "ячсмитьбю")
                else Triple("qwertyuiop", "asdfghjkl", "zxcvbnm")
                listOf(letters(first), letters(second), listOf(shiftKey) + letters(third) + delete, bottom)
            }
        }
    }

    private fun switchLanguage() {
        val langs = listOf("ru", "pl")
        setLanguage(langs[(langs.indexOf(lang) + 1) % langs.size])
        listener.onLanguageChanged(lang)
    }

    private fun activate(key: Key) {
        vib()
        if (extras.isNotEmpty()) { extras = emptyList(); buildToolbar() }
        when (key.kind) {
            Kind.TEXT, Kind.SPACE -> {
                listener.onText(key.value)
                if (shift == 1 && key.kind == Kind.TEXT && page == 0) { shift = 0; rebuild() }
            }
            Kind.DELETE -> listener.onDelete()
            Kind.ENTER -> listener.onEnter()
            Kind.LANG -> {
                if (!Settings.languageLongPress(context)) switchLanguage()
            }
            Kind.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                shift = if (shift == 1 && now - lastShift < 350) 2 else if (shift == 0) 1 else 0
                lastShift = now
                rebuild()
            }
            Kind.SYMBOL -> { page = if (page == 0) 1 else 0; rebuild() }
            Kind.PAGE -> { page = if (page == 1) 2 else 1; rebuild() }
            Kind.EMOJI -> { page = if (page == 3) 0 else 3; rebuild() }
        }
    }

    private fun alternate(key: Key): List<String> {
        if (key.kind != Kind.TEXT) return emptyList()
        val map = when (lang) {
            "ru" -> mapOf("е" to "ё", "ь" to "ъ", "и" to "й")
            "pl" -> mapOf("a" to "ą", "c" to "ć", "e" to "ę", "l" to "ł", "n" to "ń",
                "o" to "ó", "s" to "ś", "z" to "źż")
            else -> mapOf("a" to "àáâä", "e" to "èéêë", "i" to "ìíîï", "o" to "òóôö",
                "u" to "ùúûü", "n" to "ñ", "c" to "ç")
        }
        val raw = when (key.value) {
            "." -> "…!?;"
            "," -> ":;—–"
            "-" -> "–—_"
            "'" -> "‘’"
            "\"" -> "“”"
            else -> map[key.value.lowercase(Locale.ROOT)]
        } ?: return emptyList()
        return raw.map { c -> if (shift != 0 && page == 0) c.toString().uppercase(Locale.ROOT) else c.toString() }
    }

    private class Press(val target: Int, var x: Float, var y: Float) {
        var consumed = false
        var cancelled = false
        var languageArmed = false
        var hold: Runnable? = null
        var repeat: Runnable? = null
    }

    private inner class KeyRow(private val keys: List<Key>) : ViewGroup(context) {
        private val weights = keys.map { it.weight }.toFloatArray()
        private val centeredLatin = page == 0 && !numericMode && lang != "ru" && keys.size == 9 && keys.all { it.kind == Kind.TEXT }
        private var edges = IntArray(keys.size + 1)
        private val presses = mutableMapOf<Int, Press>()
        private val handler = Handler(Looper.getMainLooper())

        init {
            clipChildren = false
            keys.forEach { key ->
                val keyView = TextView(context).apply {
                    text = key.label
                    textSize = if (key.kind == Kind.SPACE) 12f else if (key.label.length > 2) 12f else if (key.kind == Kind.TEXT) 22f else 17f
                    // UTF-16 surrogate pair (emoji) has length 2; retain its full display size.
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setTextColor(if (key.kind == Kind.SHIFT && shift != 0) palette.accent else palette.text)
                    contentDescription = key.description + alternate(key).takeIf { it.isNotEmpty() }?.let { ", hold for " + it.joinToString(" ") }.orEmpty()
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    isClickable = true
                    isFocusable = true
                    background = keyBackground(key.kind != Kind.TEXT && key.kind != Kind.SPACE,
                        key.kind == Kind.SHIFT && shift != 0)
                    setOnClickListener {
                        if (key.kind == Kind.LANG && Settings.languageLongPress(context)) {
                            // Accessibility users activate through the explicit long-click action.
                            return@setOnClickListener
                        }
                        activate(key)
                    }
                    if (key.kind == Kind.LANG || alternate(key).isNotEmpty()) {
                        isLongClickable = true
                        setOnLongClickListener {
                            if (key.kind == Kind.LANG) { vib(); switchLanguage(); true }
                            else { extras = alternate(key); buildToolbar(); true }
                        }
                    }
                }
                addView(keyView)
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            setMeasuredDimension(w, h)
            val gap = dp(Settings.keyGap(context))
            edges = if (centeredLatin) {
                val inset = (w / 20f).roundToInt()
                TouchGeometry.edges(w - 2 * inset, weights).map { it + inset }.toIntArray()
            } else TouchGeometry.edges(w, weights)
            keys.forEachIndexed { index, _ ->
                getChildAt(index).measure(
                    MeasureSpec.makeMeasureSpec((edges[index+1] - edges[index] - 2*gap).coerceAtLeast(1), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec((h-2*gap).coerceAtLeast(1), MeasureSpec.EXACTLY)
                )
            }
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val g = dp(Settings.keyGap(context))
            for (i in keys.indices) {
                val view = getChildAt(i)
                view.layout(edges[i] + g, g, edges[i] + g + view.measuredWidth, g + view.measuredHeight)
            }
        }

        private fun strict(index: Int): Boolean = keys[index].kind !in listOf(Kind.TEXT, Kind.SPACE)

        private fun isInside(index: Int, x: Float, y: Float, onRelease: Boolean = false): Boolean {
            if (index !in keys.indices) return false
            val zone = when (keys[index].kind) {
                Kind.TEXT -> TouchGeometry.Zone.LETTER
                Kind.SPACE -> TouchGeometry.Zone.SPACE
                Kind.LANG -> TouchGeometry.Zone.LANGUAGE
                else -> TouchGeometry.Zone.ACTION
            }
            return TouchGeometry.contains(zone, edges[index], edges[index + 1], height, x, y,
                dp(Settings.keyGap(context)), dp(3), dp(2), if (onRelease) dp(5) else 0)
        }

        private fun hit(x: Float, y: Float): Int =
            keys.indices.firstOrNull { isInside(it, x, y) } ?: -1

        private fun validCurrent(press: Press): Boolean =
            isInside(press.target, press.x, press.y)

        private fun clearTimers(press: Press) {
            press.hold?.let { handler.removeCallbacks(it) }
            press.repeat?.let { handler.removeCallbacks(it) }
        }

        private fun handleHold(id: Int) {
            val press = presses[id] ?: return
            if (press.target < 0 || press.cancelled || !validCurrent(press)) return
            val key = keys[press.target]
            when (key.kind) {
                Kind.LANG -> if (Settings.languageLongPress(context) && presses.size == 1) {
                    // Hold only arms the action. The pointer must then RELEASE within the
                    // same strict original box, never swipe from or into a different key.
                    press.languageArmed = true
                    vib()
                }
                Kind.DELETE -> {
                    press.consumed = true
                    listener.onDelete()
                    press.repeat = object : Runnable {
                        override fun run() {
                            if (presses[id] === press && !press.cancelled && validCurrent(press)) {
                                listener.onDelete()
                                handler.postDelayed(this, 55)
                            }
                        }
                    }
                    press.repeat?.let { handler.postDelayed(it, 70) }
                }
                Kind.TEXT -> {
                    val options = alternate(key)
                    if (options.isNotEmpty()) {
                        press.consumed = true
                        vib()
                        if (options.size == 1) {
                            listener.onText(options[0])
                            if (shift == 1 && page == 0) { shift = 0; rebuild() }
                        } else {
                            extras = options
                            buildToolbar()
                        }
                    }
                }
                else -> Unit
            }
        }

        private fun cancelPress(press: Press) {
            press.cancelled = true
            press.languageArmed = false
            clearTimers(press)
            if (press.target >= 0) getChildAt(press.target).isPressed = false
        }

        private fun finish(id: Int, cancelled: Boolean) {
            val press = presses.remove(id) ?: return
            clearTimers(press)
            if (press.target >= 0 &&
                presses.values.none { !it.cancelled && it.target == press.target }) {
                getChildAt(press.target).isPressed = false
            }
            if (!cancelled && !press.consumed && !press.cancelled && press.target >= 0 &&
                isInside(press.target, press.x, press.y, onRelease = true)) {
                if (press.languageArmed) switchLanguage()
                else getChildAt(press.target).performClick()
            }
        }

        private fun start(id: Int, x: Float, y: Float) {
            // A second finger can type normally, but never activate the language control
            // while another touch is active on this same row.
            presses.values.filter { it.target >= 0 && keys[it.target].kind == Kind.LANG }.forEach { cancelPress(it) }
            val press = Press(hit(x, y), x, y)
            if (presses.isNotEmpty() && press.target >= 0 && keys[press.target].kind == Kind.LANG)
                press.cancelled = true
            presses[id] = press
            if (press.target >= 0 && !press.cancelled) {
                getChildAt(press.target).isPressed = true
                press.hold = Runnable { handleHold(id) }
                press.hold?.let { handler.postDelayed(it, if (keys[press.target].kind == Kind.DELETE) 350L else 500L) }
            }
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN)
                        presses.keys.toList().forEach { finish(it, true) }
                    val i = event.actionIndex
                    start(event.getPointerId(i), event.getX(i), event.getY(i))
                }
                MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                    val press = presses[event.getPointerId(i)] ?: continue
                    press.x = event.getX(i)
                    press.y = event.getY(i)
                    if (!press.cancelled && press.target >= 0 &&
                        !isInside(press.target, press.x, press.y, onRelease = !strict(press.target))) {
                        cancelPress(press)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                    val i = event.actionIndex
                    val id = event.getPointerId(i)
                    presses[id]?.let { it.x = event.getX(i); it.y = event.getY(i) }
                    finish(id, false)
                }
                MotionEvent.ACTION_CANCEL -> presses.keys.toList().forEach { finish(it, true) }
            }
            return true
        }

        override fun onDetachedFromWindow() {
            presses.keys.toList().forEach { finish(it, true) }
            super.onDetachedFromWindow()
        }
    }
}

