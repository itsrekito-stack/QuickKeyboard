package com.quickkeyboard.ime

import android.content.Intent
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Never edits preexisting text. The correction engine is given only a bounded suffix
 * committed by this IME during the current editor session. Unknown or inconsistent
 * editor positions disable replacement until ownership can be established again.
 */
class QuickImeService : InputMethodService(), KeyboardView.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val engineExecutor = Executors.newSingleThreadExecutor()
    private val revision = AtomicLong(0)
    private var keyboard: KeyboardView? = null
    private var fieldProtected = true
    private var noLearning = false
    private val selectionTrail = SelectionTrail()
    private var active = false
    private var visible = false
    private var text = ""
    private var state: EditorSnapshot? = null
    private var ownerConnection: InputConnection? = null
    // Predict positions from our own commits; verify actual editor state at idle,
    // not on the hot typing path. Stale/mismatched callbacks cancel ownership.
    private var ownerEnd = -1
    private var lastSelectionStart = -1
    private var lastSelectionEnd = -1
    private var pending: Runnable? = null
    private var offered: Offer? = null
    private var undo: Undo? = null

    private data class Offer(
        val generation: Long,
        val connection: InputConnection,
        val editor: EditorSnapshot,
        val original: String,
        val corrected: String,
        val requiresConfirmation: Boolean
    )

    private data class Undo(
        val connection: InputConnection,
        val editor: EditorSnapshot,
        val corrected: String,
        val original: String
    )

    override fun onCreateInputView(): View = KeyboardView(this, this).also {
        keyboard = it
        refreshKeyboard()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        clearOwnership()
        active = true
        fieldProtected = isProtected(attribute)
        noLearning = requestsPrivacy(attribute)
        lastSelectionStart = attribute?.initialSelStart ?: -1
        lastSelectionEnd = attribute?.initialSelEnd ?: -1
        super.onStartInput(attribute, restarting)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        clearOwnership()
        active = true
        visible = true
        fieldProtected = isProtected(info)
        noLearning = requestsPrivacy(info)
        lastSelectionStart = info?.initialSelStart ?: -1
        lastSelectionEnd = info?.initialSelEnd ?: -1
        super.onStartInputView(info, restarting)
        refreshKeyboard()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        visible = false
        clearOwnership()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        active = false
        fieldProtected = true
        visible = false
        clearOwnership()
        lastSelectionStart = -1
        lastSelectionEnd = -1
        super.onFinishInput()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        visible = true
    }

    override fun onWindowHidden() {
        visible = false
        clearOwnership()
        super.onWindowHidden()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        clearOwnership()
        super.onConfigurationChanged(newConfig)
    }

    override fun onDestroy() {
        active = false
        visible = false
        clearOwnership()
        engineExecutor.shutdownNow()
        keyboard = null
        super.onDestroy()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (ownerEnd >= 0 && selectionTrail.acknowledge(oldSelStart, oldSelEnd, newSelStart, newSelEnd)) {
            // A delayed acknowledgement of our own typing must not reset the predicted cursor.
            return
        }
        lastSelectionStart = newSelStart
        lastSelectionEnd = newSelEnd
        if (ownerEnd >= 0 && (newSelStart != ownerEnd || newSelEnd != ownerEnd)) clearOwnership()
    }

    private fun isProtected(info: EditorInfo?): Boolean {
        if (info == null) return true
        val type = info.inputType
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return true
        // Search fields often request no suggestions; our explicitly enabled local
        // correction remains available for search, never for passwords/URLs.
        if (type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0 &&
            info.imeOptions and EditorInfo.IME_MASK_ACTION != EditorInfo.IME_ACTION_SEARCH) return true
        return when (type and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI -> true
            else -> false
        }
    }

    private fun requestsPrivacy(info: EditorInfo?): Boolean =
        info != null && info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0

    private fun canAnalyze(): Boolean =
        active && visible && !fieldProtected &&
            Settings.correctionMode(this) != "off"

    private fun refreshKeyboard() {
        keyboard?.apply {
            reloadSettings()
            setSensitive(fieldProtected)
            val fieldClass = (currentInputEditorInfo?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
            setNumericMode(fieldClass == InputType.TYPE_CLASS_NUMBER ||
                fieldClass == InputType.TYPE_CLASS_PHONE || fieldClass == InputType.TYPE_CLASS_DATETIME)
            setPrivateMode(Settings.privateMode(this@QuickImeService))
            setEditorPrivate(noLearning)
            setEnterLabel(enterLabel())
            setCorrectionAvailable(false)
        }
    }

    private fun enterLabel(): String {
        val info = currentInputEditorInfo ?: return "↵"
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return "↵"
        info.actionLabel?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_DONE -> "Done"
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_NEXT -> "Next"
            EditorInfo.IME_ACTION_PREVIOUS -> "Prev"
            EditorInfo.IME_ACTION_SEARCH -> "Search"
            EditorInfo.IME_ACTION_SEND -> "Send"
            else -> "↵"
        }
    }

    private fun cancelWork() {
        revision.incrementAndGet()
        pending?.let(handler::removeCallbacks)
        pending = null
        offered = null
        undo = null
        keyboard?.setCorrectionAvailable(false)
    }

    private fun clearOwnership() {
        cancelWork()
        text = ""
        state = null
        ownerConnection = null
        ownerEnd = -1
        selectionTrail.clear()
    }

    private fun parseSnapshot(raw: CharSequence, offset: Int, selectionStart: Int, selectionEnd: Int): EditorSnapshot? {
        if (offset < 0 || selectionStart < 0 || selectionEnd < 0 ||
            selectionStart > raw.length || selectionEnd > raw.length ||
            offset > Int.MAX_VALUE - raw.length) return null
        val start = minOf(selectionStart, selectionEnd)
        val end = maxOf(selectionStart, selectionEnd)
        return EditorSnapshot(
            offset + selectionStart, offset + selectionEnd,
            raw.subSequence(maxOf(0, start - OwnedText.CONTEXT_LIMIT), start).toString(),
            if (end - start <= OwnedText.MAX_OWNED) raw.subSequence(start, end).toString() else null,
            raw.subSequence(end, minOf(raw.length, end + OwnedText.AFTER_LIMIT)).toString()
        )
    }

    /** One consistent editor response containing both selection and surrounding text. */
    private fun snapshot(connection: InputConnection): EditorSnapshot? {
        if (!canAnalyze() || connection !== currentInputConnection) return null
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val s = connection.getSurroundingText(OwnedText.CONTEXT_LIMIT, OwnedText.AFTER_LIMIT, 0)
                if (s != null) {
                    parseSnapshot(s.text, s.offset, s.selectionStart, s.selectionEnd)?.let { return it }
                }
            }
            val request = ExtractedTextRequest().apply {
                hintMaxChars = OwnedText.CONTEXT_LIMIT + OwnedText.AFTER_LIMIT
                hintMaxLines = 12
            }
            val extracted = connection.getExtractedText(request, 0) ?: return null
            return parseSnapshot(extracted.text ?: return null, extracted.startOffset,
                extracted.selectionStart, extracted.selectionEnd)
        } catch (_: RuntimeException) {
            return null
        }
    }

    override fun onText(text: String) {
        if (text.isEmpty()) return
        val connection = currentInputConnection ?: run { clearOwnership(); return }
        cancelWork()
        if ((lastSelectionStart < 0 || lastSelectionEnd < 0) && canAnalyze()) {
            snapshot(connection)?.let {
                lastSelectionStart = it.start
                lastSelectionEnd = it.end
            }
        }
        val knownSelection = lastSelectionStart >= 0 && lastSelectionEnd >= 0
        val collapsed = knownSelection && lastSelectionStart == lastSelectionEnd
        val insertionStart = if (knownSelection) minOf(lastSelectionStart, lastSelectionEnd) else -1
        val old = if (connection === ownerConnection && collapsed && ownerEnd == insertionStart)
            this.text else ""
        // Immediate input; no synchronous editor reads while the user is typing.
        val committed = try { connection.commitText(text, 1) } catch (_: RuntimeException) { false }
        if (!committed) {
            clearOwnership()
            lastSelectionStart = -1
            lastSelectionEnd = -1
            return
        }
        if (insertionStart >= 0 && insertionStart <= Int.MAX_VALUE - text.length) {
            selectionTrail.record(lastSelectionStart, lastSelectionEnd, insertionStart + text.length)
            lastSelectionStart = insertionStart + text.length
            lastSelectionEnd = lastSelectionStart
        } else {
            lastSelectionStart = -1
            lastSelectionEnd = -1
        }
        if (!canAnalyze() || !collapsed || lastSelectionStart < 0) {
            clearOwnership()
            return
        }
        val owned = OwnedText.append(old, "", text)
        if (owned.isEmpty()) {
            clearOwnership()
            return
        }
        this.text = owned
        state = null
        ownerConnection = connection
        ownerEnd = lastSelectionStart
        schedule(text.last().isWhitespace() || text.last() in ".,!?;:")
    }

    override fun onDelete() {
        val connection = currentInputConnection ?: run { clearOwnership(); return }
        cancelWork()
        val known = lastSelectionStart >= 0 && lastSelectionEnd >= 0
        val selected = known && lastSelectionStart != lastSelectionEnd
        val old = if (connection === ownerConnection && known && !selected &&
            ownerEnd == lastSelectionStart) text else ""
        val success = try {
            if (selected) {
                connection.commitText("", 1)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                connection.deleteSurroundingTextInCodePoints(1, 0)
            } else {
                connection.deleteSurroundingText(1, 0)
            }
        } catch (_: RuntimeException) { false }
        if (!success || selected || old.isEmpty() || !canAnalyze()) {
            val selectionStart = if (known && selected && success)
                minOf(lastSelectionStart, lastSelectionEnd) else -1
            clearOwnership()
            lastSelectionStart = selectionStart
            lastSelectionEnd = selectionStart
            return
        }
        val count = Character.charCount(old.codePointBefore(old.length))
        val remaining = old.dropLast(count)
        selectionTrail.record(lastSelectionStart, lastSelectionEnd, (ownerEnd - count).coerceAtLeast(0))
        lastSelectionStart = (ownerEnd - count).coerceAtLeast(0)
        lastSelectionEnd = lastSelectionStart
        if (remaining.isEmpty()) {
            clearOwnership()
            return
        }
        text = remaining
        state = null
        ownerEnd = lastSelectionStart
        schedule()
    }

    override fun onEnter() {
        // The IME cannot tell whether an app will send, submit or insert a newline.
        // Never allow an outstanding analysis to modify text after this action.
        clearOwnership()
        val connection = currentInputConnection ?: return
        val info = currentInputEditorInfo
        try {
            if (info != null && info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0) {
                val action = if (info.actionLabel != null && info.actionId != 0) info.actionId
                    else info.imeOptions and EditorInfo.IME_MASK_ACTION
                if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    if (connection.performEditorAction(action)) return
                }
            }
            if ((info?.inputType ?: InputType.TYPE_NULL) == InputType.TYPE_NULL) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            } else {
                connection.commitText("\n", 1)
            }
        } catch (_: RuntimeException) {
            // A disconnected editor is not safe to edit again.
        }
    }

    private fun schedule(wordBoundary: Boolean = false) {
        if (!canAnalyze() || text.none { it.isLetter() }) return
        val configured = Settings.delayMs(this).coerceIn(500L, 5000L)
        val delay = if (wordBoundary) minOf(configured, 500L) else configured
        val task = Runnable {
            pending = null
            analyze()
        }
        pending = task
        handler.postDelayed(task, delay)
    }

    override fun onCorrect() {
        if (!canAnalyze()) return
        cancelWork()
        analyze()
    }

    private fun analyze() {
        if (!canAnalyze() || !NativeEngine.available) return
        val connection = ownerConnection ?: return
        val before = snapshot(connection)
        if (before == null || before.start != ownerEnd || !OwnedText.matchesOwned(before, text)) {
            clearOwnership()
            return
        }
        val original = OwnedText.safeSuffix(before, text)
        if (original.isEmpty()) { clearOwnership(); return }
        text = original
        state = before
        val generation = revision.get()
        engineExecutor.execute {
            if (revision.get() != generation) return@execute
            val certain = try { NativeEngine.correct(original) }
                catch (_: Exception) { original }
                catch (_: LinkageError) { original }
            val requiresConfirmation = certain == original
            val corrected = if (!requiresConfirmation) certain else {
                // Lower-confidence alternatives still require confirmation.
                val candidate = try { NativeEngine.suggest(original).firstOrNull() }
                    catch (_: Exception) { null }
                    catch (_: LinkageError) { null }
                candidate?.let { OwnedText.withLastWordCandidate(original, it) } ?: original
            }
            if (corrected == original || corrected.isEmpty() ||
                corrected.length > OwnedText.MAX_OWNED + 32) return@execute
            val offer = Offer(generation, connection, before, original, corrected, requiresConfirmation)
            handler.post {
                if (!valid(offer)) return@post
                if (offer.requiresConfirmation || Settings.correctionMode(this) == "suggest") {
                    offered = offer
                    keyboard?.setCorrectionAvailable(false, corrected.trim().takeLast(48))
                } else {
                    apply(offer)
                }
            }
        }
    }

    private fun valid(offer: Offer): Boolean =
        canAnalyze() && revision.get() == offer.generation &&
            ownerConnection === offer.connection && state == offer.editor &&
            text == offer.original && ownerEnd == offer.editor.end && snapshot(offer.connection) == offer.editor

    override fun onApplySuggestion() {
        val offer = offered ?: return
        if (valid(offer)) apply(offer) else clearOwnership()
    }

    private fun apply(offer: Offer) {
        if (!valid(offer)) { clearOwnership(); return }
        cancelWork()
        val next = replaceOwned(offer.connection, offer.editor, offer.original, offer.corrected)
        if (next == null) {
            clearOwnership()
            return
        }
        selectionTrail.clear()
        selectionTrail.record(offer.editor.start, offer.editor.end, next.end)
        text = offer.corrected
        state = next
        ownerEnd = next.end
        lastSelectionStart = next.start
        lastSelectionEnd = next.end
        undo = Undo(offer.connection, next, offer.corrected, offer.original)
        keyboard?.setCorrectionAvailable(true)
    }

    override fun onUndo() {
        val previous = undo ?: return
        if (!canAnalyze() || ownerConnection !== previous.connection ||
            state != previous.editor || text != previous.corrected ||
            snapshot(previous.connection) != previous.editor) {
            clearOwnership()
            return
        }
        cancelWork()
        val next = replaceOwned(previous.connection, previous.editor, previous.corrected, previous.original)
        if (next == null) {
            clearOwnership()
            return
        }
        lastSelectionStart = next.start
        lastSelectionEnd = next.end
        // The rejected text is no longer owned and cannot be corrected again
        // when the user types a subsequent word.
        clearOwnership()
    }

    /**
     * Do not delete and then insert. Select exactly the verified owned suffix;
     * confirm the actual selection and its surrounding text; commit once.
     * Unsupported editors simply keep their original text.
     */
    private fun replaceOwned(
        connection: InputConnection, before: EditorSnapshot, old: String, replacement: String
    ): EditorSnapshot? {
        if (snapshot(connection) != before || !OwnedText.matchesOwned(before, old)) return null
        // Android 14+ provides a range-replacement API. Unlike separate deletion
        // and insertion, this targets the validated absolute range directly.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                val succeeded = connection.replaceText(before.start - old.length, before.end, replacement, 1, null)
                val next = snapshot(connection)
                if (succeeded && next != null && OwnedText.matchesReplacement(before, next, old, replacement)) {
                    return next
                }
                // Some editors don't implement replaceText. Only fall back if
                // the first attempt provably left the original editor unchanged.
                if (succeeded || next != before) {
                    if (next != null && next.start == before.start - old.length &&
                        next.end == before.end && next.selected == old) {
                        connection.setSelection(before.end, before.end)
                    }
                    return null
                }
            } catch (_: RuntimeException) {
                if (snapshot(connection) != before) return null
            }
        }
        var batch = false
        var commitSucceeded = false
        var selectionRequested = false
        try {
            batch = connection.beginBatchEdit()
            if (!batch || snapshot(connection) != before) return null
            if (!connection.setSelection(before.start - old.length, before.end)) return null
            selectionRequested = true
            val selected = snapshot(connection) ?: return null
            if (!OwnedText.matchesSelection(before, selected, old)) return null
            if (!connection.commitText(replacement, 1)) return null
            commitSucceeded = true
            val next = snapshot(connection) ?: return null
            return next.takeIf { OwnedText.matchesReplacement(before, it, old, replacement) }
        } catch (_: RuntimeException) {
            return null
        } finally {
            if (!commitSucceeded && selectionRequested) {
                // Restore only the exact selection we requested, verified anew
                // even if the earlier selection snapshot was unavailable.
                try {
                    val current = snapshot(connection)
                    if (current != null && current.start == before.start - old.length &&
                        current.end == before.end && current.selected == old) {
                        connection.setSelection(before.end, before.end)
                    }
                } catch (_: RuntimeException) { }
            }
            if (batch) {
                try { connection.endBatchEdit() } catch (_: RuntimeException) { }
            }
        }
    }

    override fun onSettings() {
        clearOwnership()
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onPrivateModeChanged(enabled: Boolean) {
        clearOwnership()
        keyboard?.setPrivateMode(enabled)
    }

    override fun onLanguageChanged(language: String) {
        // Pause analysis during deliberate layout change; retain the owned text
        // so the next character can extend a mixed-language sentence safely.
        cancelWork()
        state = null
    }
}
