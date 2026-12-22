package com.quickkeyboard.ime

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.Toast
import android.util.Log
import android.widget.TextView

class SettingsActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private var bg = 0xffeef2f7.toInt()
    private var fg = 0xff202936.toInt()
    private var muted = 0xff52647a.toInt()
    private var surface = Color.WHITE
    private var accent = 0xff285d9c.toInt()
    private fun dp(value: Int): Int = (resources.displayMetrics.density * value + .5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            buildScreen()
        } catch (e: RuntimeException) {
            // Recover to a basic setup screen. Never log editor text.
            Log.e("QuickKeyboard", "Settings startup failed: " + e.javaClass.simpleName)
            buildRecoveryScreen(e.javaClass.simpleName)
        }
    }

    private fun buildScreen() {
        val theme = Settings.theme(this)
        val dark = theme == "dark" || (theme == "system" &&
            resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
        if (dark) {
            bg = 0xff141820.toInt()
            fg = 0xfff1f5fb.toInt()
            muted = 0xffb3becd.toInt()
            surface = 0xff222a35.toInt()
            accent = 0xff9ec9ff.toInt()
        }
        // Use the platform window configuration rather than modifying Samsung's
        // status/navigation bar controller at Activity startup.
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(bg)
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(32))
        }
        scroll.addView(root)
        setContentView(scroll)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Target SDK 35 makes edge-to-edge mandatory. Apply bars, cutout and IME
            // insets to the scrolling viewport so settings and the test field stay visible.
            scroll.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val keyboard = insets.getInsets(WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
                insets
            }
            scroll.requestApplyInsets()
        }

        root.addView(label("QuickKeyboard", 28, fg, true))
        root.addView(label("Local keyboard  •  v0.1.2", 14, muted))
        heading("Keyboard setup")
        status = label("", 14, muted)
        root.addView(status)
        action("Enable QuickKeyboard") {
            openInputSettings()
        }
        action("Choose input method") {
            chooseInputMethod()
        }

        heading("Test your typing")
        root.addView(EditText(this).apply {
            hint = "Type here to test QuickKeyboard"
            setTextColor(fg)
            setHintTextColor(muted)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(surface)
            minLines = 2
            maxLines = 4
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            // Testing here must not create persistent drafts or restore field content.
            isSaveEnabled = false
            isFocusable = true
            contentDescription = "QuickKeyboard test field"
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        heading("Correction")
        choice("Correction mode", arrayOf("After a pause", "Suggestions only", "Off"),
            arrayOf("auto", "suggest", "off"), Settings.KEY_MODE, Settings.correctionMode(this))
        range("Idle delay", Settings.KEY_DELAY, 500, 5000, 500, Settings.delayMs(this).toInt()) {
            String.format(java.util.Locale.US, "%.1f s", it / 1000.0)
        }

        heading("Typing")
        toggle("Hold language key to switch", Settings.KEY_LANG_HOLD, Settings.languageLongPress(this))
        root.addView(label("Language switching is isolated from Space. Swipe switching is always off.", 13, muted))
        toggle("Key vibration (system haptics)", Settings.KEY_HAPTICS, Settings.haptics(this))
        choice("Initial layout", arrayOf("Russian", "Polish + English"),
            arrayOf("ru", "pl"), Settings.KEY_LANGUAGE, Settings.language(this))
        root.addView(label("Hold Polish letters for accents, such as ą, ł and ź. Hold Е for Ё.", 13, muted))

        heading("Appearance")
        choice("Theme", arrayOf("System", "Dark", "Light"),
            arrayOf("system", "dark", "light"), Settings.KEY_THEME, Settings.theme(this), true)
        range("Key height", Settings.KEY_HEIGHT, 38, 68, 2, Settings.keyHeight(this)) { "$it dp" }
        range("Key spacing", Settings.KEY_GAP, 1, 5, 1, Settings.keyGap(this)) { "$it dp" }
        range("Key roundness", Settings.KEY_RADIUS, 3, 18, 1, Settings.radius(this)) { "$it dp" }

        heading("Privacy")
        toggle("Private mode", Settings.KEY_PRIVATE, Settings.privateMode(this))
        root.addView(label("Text is processed on-device. Private mode does not disable offline correction. Passwords and other protected fields are never analyzed. Entered text is not persisted.", 14, muted))
        action("Restore default preferences") {
            Settings.prefs(this).edit().clear().apply()
            recreate()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::status.isInitialized) return
        val enabled = runCatching {
            getSystemService(InputMethodManager::class.java)?.enabledInputMethodList
                ?.any { it.packageName == packageName } ?: false
        }.getOrDefault(false)
        val selected = runCatching {
            android.provider.Settings.Secure.getString(contentResolver,
                android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/") == true
        }.getOrDefault(false)
        status.text = when {
            selected -> "QuickKeyboard is selected."
            enabled -> "Enabled — choose QuickKeyboard as your input method."
            else -> "Not enabled yet. Open Android input settings to begin."
        }
        status.setTextColor(if (selected) accent else muted)
    }

    private fun openInputSettings() {
        try {
            startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS))
        } catch (_: RuntimeException) {
            Toast.makeText(this, "Open Settings → General management → Keyboard list and default.", Toast.LENGTH_LONG).show()
        }
    }

    private fun chooseInputMethod() {
        try {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        } catch (_: RuntimeException) {
            Toast.makeText(this, "Choose QuickKeyboard in Android keyboard settings.", Toast.LENGTH_LONG).show()
        }
    }

    private fun buildRecoveryScreen(reason: String) {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
            setBackgroundColor(bg)
        }
        setContentView(root)
        root.addView(label("QuickKeyboard", 26, fg, true))
        root.addView(label("Basic setup mode (" + reason + ")", 15, muted))
        status = label("", 14, muted)
        root.addView(status)
        action("Enable QuickKeyboard") { openInputSettings() }
        action("Choose input method") { chooseInputMethod() }
        root.addView(EditText(this).apply {
            hint = "Type here to test QuickKeyboard"
            contentDescription = "QuickKeyboard test field"
            isSaveEnabled = false
        })
        action("Reset preferences and retry") {
            Settings.prefs(this).edit().clear().apply()
            recreate()
        }
    }

    private fun label(text: String, sp: Int, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = sp.toFloat()
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(4))
        }

    private fun heading(text: String) {
        root.addView(label(text, 18, accent, true).apply { setPadding(0, dp(24), 0, dp(6)) })
    }

    private fun action(text: String, click: () -> Unit) {
        val b = Button(this).apply {
            this.text = text
            setAllCaps(false)
            textSize = 15f
            setTextColor(accent)
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = dp(12).toFloat()
            }
            setOnClickListener { click() }
        }
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
        lp.topMargin = dp(6)
        root.addView(b, lp)
    }

    private fun toggle(text: String, key: String, value: Boolean) {
        root.addView(Switch(this).apply {
            this.text = text
            setTextColor(fg)
            textSize = 15f
            minHeight = dp(48)
            isChecked = value
            setOnCheckedChangeListener { _, checked -> Settings.prefs(this@SettingsActivity).edit().putBoolean(key, checked).apply() }
        })
    }

    private fun choice(text: String, names: Array<String>, values: Array<String>, key: String, value: String,
                       recreateAfterChange: Boolean = false) {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            minimumHeight = dp(48)
        }
        row.addView(label(text, 15, fg), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Spinner(this).apply {
            adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_item, names).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(values.indexOf(value).coerceAtLeast(0))
            contentDescription = text
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) {}
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val next = values.getOrNull(position) ?: return
                    val prefs = Settings.prefs(this@SettingsActivity)
                    if (prefs.getString(key, value) == next) return
                    prefs.edit().putString(key, next).apply()
                    if (recreateAfterChange) recreate()
                }
            }
        }, LinearLayout.LayoutParams(dp(160), dp(48)))
        root.addView(row)
    }

    private fun range(text: String, key: String, lower: Int, upper: Int, step: Int, value: Int, format: (Int) -> String) {
        val caption = label("$text  ·  ${format(value)}", 15, fg)
        root.addView(caption)
        root.addView(SeekBar(this).apply {
            contentDescription = text
            this.max = (upper - lower) / step
            progress = ((value - lower) / step).coerceIn(0, this.max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val v = lower + progress * step
                    caption.text = "$text  ·  ${format(v)}"
                    if (fromUser) Settings.prefs(this@SettingsActivity).edit().putInt(key, v).apply()
                }
            })
        })
    }
}

