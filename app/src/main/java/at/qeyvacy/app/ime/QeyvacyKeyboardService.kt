/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Die Qeyvacy-Tastatur: Glas-Tastatur mit Wortvorschlägen, Autokorrektur, Wisch-Tippen und
 * eingebautem Ausfüllen. Sie sendet nichts ins Internet und lernt nie aus Passwortfeldern.
 */
package at.qeyvacy.app.ime

import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.text.InputType
import android.util.Size
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputMethodManager
import android.widget.inline.InlinePresentationSpec
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import at.qeyvacy.app.core.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.BreakIterator

class QeyvacyKeyboardService : InputMethodService(), LifecycleOwner, SavedStateRegistryOwner, KbActions {

    // ---- Lebenszyklus für Compose ----
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    val state = KbState()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var suggestJob: Job? = null
    private var clearCredentialJob: Job? = null

    private var dict: WordDictionary? = null
    private var dictLang: String? = null

    // ---- Tipp-Zustand ----
    private val composing = StringBuilder()
    /** Der erste Buchstabe wurde nur wegen des Satzanfangs groß geschrieben. */
    private var composingAutoCap = false
    /** Das aktuelle Wort kommt vom Wischen. */
    private var composingSwipe = false
    private var lastSwipeAlternatives: List<String> = emptyList()
    /** Letzte Autokorrektur – Löschen direkt danach macht sie rückgängig. */
    private var lastCorrection: Triple<String, String, String>? = null
    private var prevWord: String? = null
    private var lastSpaceTime = 0L

    private var learn = true
    private var suggestionsOn = true
    private var autoCorrectOn = true
    private var multiLine = false
    private var actionId = EditorInfo.IME_ACTION_NONE
    private var enterIsNewline = true

    /** Höhe des durchsichtigen Bereichs über der Tastatur (für die Buchstaben-Blasen). */
    var overhangPx = 0

    override fun onCreate() {
        super.onCreate()
        savedState.performAttach()
        savedState.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        UserWords.load(this)
        // Browser meldet die Website oft erst, wenn die Tastatur schon offen ist
        at.qeyvacy.app.autofill.PageMemory.onChanged = {
            mainExecutor.execute {
                // Andere Website als freigegeben → Zugangsdaten sofort verwerfen
                state.credential?.let { if (!siteMatches(it)) clearCredential() }
                currentInputEditorInfo?.let { updateAccountLabel(it) }
            }
        }
        // Tresor gesperrt → auch die Leiste vergisst das gewählte Konto
        scope.launch {
            at.qeyvacy.app.core.Vault.state.collect {
                if (it != at.qeyvacy.app.core.VaultState.Unlocked) clearCredential()
            }
        }
        ClipStore.load(this)
        try {
            getSystemService(android.content.ClipboardManager::class.java)?.addPrimaryClipChangedListener(clipListener)
        } catch (_: Exception) {
        }
        refreshClips()
        state.lang = Prefs.kbLang(this)
        loadDictionary(state.lang)
    }

    override fun onCreateInputView(): View {
        window.window?.let { w ->
            w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            @Suppress("DEPRECATION")
            w.navigationBarColor = 0xFF1A1B26.toInt()
        }
        window.window?.decorView?.let { d ->
            d.setViewTreeLifecycleOwner(this)
            d.setViewTreeSavedStateRegistryOwner(this)
        }
        overhangPx = (resources.displayMetrics.density * OVERHANG_DP).toInt()
        return ComposeView(this).apply {
            setOnApplyWindowInsetsListener { v, insets ->
                val b = insets.getInsets(
                    android.view.WindowInsets.Type.navigationBars() or android.view.WindowInsets.Type.tappableElement()
                ).bottom
                if (b != lastInsetBottom) {
                    lastInsetBottom = b
                    val dp = navBarBottomPx() / resources.displayMetrics.density
                    if (dp != state.navBottom) state.navBottom = dp
                }
                v.onApplyWindowInsets(insets)
            }
            setViewTreeLifecycleOwner(this@QeyvacyKeyboardService)
            setViewTreeSavedStateRegistryOwner(this@QeyvacyKeyboardService)
            setContent { KeyboardUi(state, this@QeyvacyKeyboardService) }
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /** Der durchsichtige Streifen oben gehört nicht zur Tastatur: dort gehen Berührungen an die App. */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val view = window.window?.decorView ?: return
        val area = view.findViewById<View>(android.R.id.inputArea) ?: return
        val loc = IntArray(2)
        area.getLocationInWindow(loc)
        val t = loc[1].coerceAtLeast(0) + overhangPx
        val r = (CORNER_DP * resources.displayMetrics.density).toInt()
        // Die App endet an der Oberkante der Tastatur (nichts wird verdeckt);
        // in den runden Ecken sieht man den Hintergrund der App darunter
        outInsets.contentTopInsets = t
        outInsets.visibleTopInsets = t
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        // Berührungen in den Ecken gehen an die App
        outInsets.touchableRegion.set(0, t + r, view.width, view.height)
        outInsets.touchableRegion.op(r, t, view.width - r, t + r, android.graphics.Region.Op.UNION)
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (lifecycleRegistry.currentState < Lifecycle.State.STARTED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        captureJob?.cancel()
        keepSpoken()
        fieldNo++
        resetWord()
        prevWord = null
        state.inline = emptyList()
        state.loginField = false
        configureFor(attribute)
    }

    /** Tastatur ausgeblendet: Mikrofon aus, Gesprochenes verwerfen. */
    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        cancelVoice()
    }

    /** Sperrbildschirm: keine Zwischenablage, gelernten Wörter oder Kontonamen zeigen. */
    private fun deviceLocked(): Boolean =
        getSystemService(android.app.KeyguardManager::class.java)?.isDeviceLocked == true

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        updateMetrics()
        state.numberRow = Prefs.kbBool(this, "numrow", false)
        state.micKey = Prefs.kbBool(this, "mic", true)
        refreshClips()
        configureFor(info)
        state.session++
        state.mode = 0
        val c = state.credential
        state.showCredential = c != null && c.packageName == info.packageName && System.currentTimeMillis() < c.until
        updateShift()
        refreshSuggestions()
        updateAccountLabel(info)
        maybeAutoFill(info)
    }

    override fun onFinishInput() {
        super.onFinishInput()
        cancelVoice()
        resetWord()
        state.inline = emptyList()
        UserWords.save()
    }

    override fun onDestroy() {
        at.qeyvacy.app.autofill.PageMemory.onChanged = null
        recorder?.stop()
        at.qeyvacy.app.voice.SpeechEngine.release()
        try {
            getSystemService(android.content.ClipboardManager::class.java)?.removePrimaryClipChangedListener(clipListener)
        } catch (_: Exception) {
        }
        UserWords.save()
        clearCredential()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        scope.cancel()
        super.onDestroy()
    }

    /** Tastenhöhe passend zum Bildschirm, mal der eingestellten Stufe (5 Stufen). */
    private fun updateMetrics() {
        val dm = resources.displayMetrics
        state.keyH = KbSizing.keyHeight(this)
        state.gap = KbSizing.gap(this)
        state.fontScale = resources.configuration.fontScale.coerceIn(0.5f, 3f)
        state.navBottom = navBarBottomPx() / dm.density
    }

    /**
     * Bei Gestensteuerung zeichnet Android unten in der Tastatur eine eigene Leiste
     * (Pfeil zum Schließen, Weltkugel). Dafür unten Platz lassen, damit nichts überlappt.
     */
    @Suppress("DiscouragedApi")
    private fun navBarBottomPx(): Int {
        val insets = try {
            window.window?.decorView?.rootWindowInsets
                ?.getInsets(android.view.WindowInsets.Type.navigationBars())?.bottom ?: 0
        } catch (_: Exception) {
            0
        }
        if (!isGestureNavigation()) return maxOf(insets, lastInsetBottom)
        val id = resources.getIdentifier("navigation_bar_frame_height", "dimen", "android")
        val frame = if (id != 0) resources.getDimensionPixelSize(id) else (48 * resources.displayMetrics.density).toInt()
        return maxOf(insets, lastInsetBottom, frame)
    }

    /** Gestensteuerung an? (über die System-Einstellung der Navigationsart, wie es Android selbst liest) */
    @Suppress("DiscouragedApi")
    private fun isGestureNavigation(): Boolean {
        try {
            val id = resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
            if (id != 0 && resources.getInteger(id) == 2) return true
        } catch (_: Exception) {
        }
        return try {
            android.provider.Settings.Secure.getInt(contentResolver, "navigation_mode", 0) == 2
        } catch (_: Exception) {
            false
        }
    }

    /** Zuletzt gemeldeter Platz unten (Android meldet ihn manchmal erst nach dem Öffnen). */
    private var lastInsetBottom = 0

    private fun configureFor(info: EditorInfo) {
        val type = info.inputType
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        state.kind = when (cls) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_DATETIME -> FieldKind.NUMBER
            InputType.TYPE_CLASS_PHONE -> FieldKind.PHONE
            InputType.TYPE_CLASS_TEXT -> when (variation) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> FieldKind.PASSWORD
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> FieldKind.EMAIL
                InputType.TYPE_TEXT_VARIATION_URI -> FieldKind.URI
                else -> FieldKind.TEXT
            }
            else -> FieldKind.TEXT
        }
        // Felder, die wie Passwortfelder beschriftet sind, aber nicht so gemeldet werden
        if (state.kind == FieldKind.TEXT) {
            val hint = info.hintText?.toString()?.lowercase().orEmpty()
            if (PASSWORD_HINT.containsMatchIn(hint)) state.kind = FieldKind.PASSWORD
        }
        val noSuggest = (type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        val privateField = (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        val textLike = state.kind == FieldKind.TEXT
        suggestionsOn = textLike && Prefs.kbBool(this, "suggest") && !(noSuggest && variation == InputType.TYPE_TEXT_VARIATION_FILTER)
        autoCorrectOn = textLike && !noSuggest && Prefs.kbBool(this, "autocorrect")
        val locked = deviceLocked()
        if (locked) suggestionsOn = false
        learn = textLike && !privateField && !noSuggest && !locked && Prefs.kbBool(this, "learn")
        state.swipeEnabled = textLike && Prefs.kbBool(this, "swipe")
        multiLine = (type and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        actionId = info.imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        enterIsNewline = noEnterAction || actionId == EditorInfo.IME_ACTION_NONE || actionId == EditorInfo.IME_ACTION_UNSPECIFIED
        if (multiLine && actionId == EditorInfo.IME_ACTION_UNSPECIFIED) enterIsNewline = true
        val custom = info.actionLabel?.toString()
        state.actionLabel = when {
            enterIsNewline -> "Eingabe"
            !custom.isNullOrBlank() -> custom
            actionId == EditorInfo.IME_ACTION_GO -> "Los"
            actionId == EditorInfo.IME_ACTION_SEARCH -> "Suchen"
            actionId == EditorInfo.IME_ACTION_SEND -> "Senden"
            actionId == EditorInfo.IME_ACTION_NEXT -> "Weiter"
            actionId == EditorInfo.IME_ACTION_PREVIOUS -> "Zurück"
            actionId == EditorInfo.IME_ACTION_DONE -> "Fertig"
            else -> "Eingabe"
        }
        state.actionBlue = !enterIsNewline
    }

    // ------------------------------------------------------------------
    // Wörterbuch
    // ------------------------------------------------------------------

    private fun loadDictionary(lang: String) {
        if (dictLang == lang && dict != null) return
        dictLang = lang
        dict = null
        scope.launch {
            val d = withContext(Dispatchers.IO) { WordDictionary.load(this@QeyvacyKeyboardService, lang) }
            if (dictLang == lang) {
                dict = d
                refreshSuggestions()
            }
        }
    }

    override fun switchLanguage() {
        val langs = state.languages
        val i = langs.indexOf(state.lang)
        val next = langs[(i + 1).mod(langs.size)]
        commitComposing(autocorrect = false, trailing = "")
        state.lang = next
        Prefs.setKbLang(this, next)
        loadDictionary(next)
    }

    override fun showSystemPicker() {
        try {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------------
    // Tippen
    // ------------------------------------------------------------------

    private fun isWordChar(s: String): Boolean =
        s.isNotEmpty() && s.all { it.isLetter() || it == '\'' || it == '’' } ||
            (s == "-" && composing.isNotEmpty())

    override fun emoji(e: String) {
        type(e)
        // In privaten Feldern (z. B. Inkognito) nichts merken
        val private = ((currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        if (!private && !deviceLocked()) EmojiData.addRecent(this, e)
    }

    /** Ein Zeichen (oder Emoji) von der Tastatur. */
    override fun type(s: String) {
        keepSpoken()
        val ic = currentInputConnection ?: return
        hideFreshClip()
        lastCorrection = null
        if (composingSwipe) {
            // Nach einem gewischten Wort: Buchstabe startet ein neues Wort mit Leerzeichen
            val w = composing.toString()
            resetWord()
            if (isWordChar(s)) ic.commitText("$w ", 1) else ic.commitText(w, 1)
            rememberWord(w)
        }
        if (suggestionsOn && isWordChar(s)) {
            if (composing.isEmpty()) composingAutoCap = state.shift == 1 && s.firstOrNull()?.isUpperCase() == true && autoCapsWanted()
            composing.append(s)
            ic.setComposingText(composing, 1)
        } else if (composing.isNotEmpty()) {
            val isEndPunct = s.length == 1 && s[0] in ".,!?;:)]}\"»“”"
            commitComposing(autocorrect = isEndPunct, trailing = s)
        } else {
            // Leerzeichen vor Satzzeichen entfernen, das vom Wischen kam
            if (s.length == 1 && s[0] in ".,!?;:" ) {
                val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
                if (before.endsWith(" ") && before.length == 2 && before[0].isLetterOrDigit() && System.currentTimeMillis() - lastSpaceTime < 60_000 && autoSpaced) {
                    ic.deleteSurroundingText(1, 0)
                }
            }
            ic.commitText(s, 1)
        }
        autoSpaced = false
        if (state.shift == 1) state.shift = 0
        updateShift()
        refreshSuggestions()
    }

    private var autoSpaced = false

    override fun space() {
        keepSpoken()
        val ic = currentInputConnection ?: return
        hideFreshClip()
        if (composing.isNotEmpty()) {
            commitComposing(autocorrect = !composingSwipe, trailing = " ")
        } else {
            lastCorrection = null
            val now = System.currentTimeMillis()
            val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            if (state.kind == FieldKind.TEXT && now - lastSpaceTime < 1200 && before.length == 2 &&
                before[1] == ' ' && before[0].isLetterOrDigit()
            ) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
            } else {
                ic.commitText(" ", 1)
            }
        }
        lastSpaceTime = System.currentTimeMillis()
        autoSpaced = false
        updateShift()
        refreshSuggestions()
    }

    override fun backspace() {
        keepSpoken()
        val ic = currentInputConnection ?: return
        val corr = lastCorrection
        lastCorrection = null
        if (corr != null) {
            val (original, corrected, trailing) = corr
            val before = ic.getTextBeforeCursor(corrected.length + trailing.length, 0)?.toString()
            if (before == corrected + trailing) {
                ic.deleteSurroundingText(corrected.length + trailing.length, 0)
                composing.setLength(0)
                composing.append(original)
                composingSwipe = false
                ic.setComposingText(composing, 1)
                // Wort bewusst behalten → nicht mehr wegkorrigieren
                if (learn) UserWords.learn(original, prevWord, strong = true)
                updateShift()
                refreshSuggestions(noAuto = true)
                return
            }
        }
        if (composing.isNotEmpty()) {
            if (composingSwipe) {
                composing.setLength(0)
                composingSwipe = false
                ic.commitText("", 1)
            } else {
                val it = BreakIterator.getCharacterInstance()
                val str = composing.toString()
                it.setText(str)
                val p = it.preceding(str.length).let { x -> if (x == BreakIterator.DONE || x < 0) str.length - 1 else x }
                composing.setLength(p.coerceAtLeast(0))
                if (composing.isEmpty()) ic.commitText("", 1) else ic.setComposingText(composing, 1)
            }
        } else {
            val sel = ic.getSelectedText(0)
            if (!sel.isNullOrEmpty()) ic.commitText("", 1)
            else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            if (suggestionsOn) restartComposingBeforeCursor()
        }
        autoSpaced = false
        updateShift()
        refreshSuggestions()
    }

    /** Nach dem Löschen: Wort vor dem Cursor wieder bearbeitbar machen (für Vorschläge). */
    private fun restartComposingBeforeCursor() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(40, 0)?.toString() ?: return
        val after = ic.getTextAfterCursor(1, 0)?.toString().orEmpty()
        if (after.isNotEmpty() && after[0].isLetter()) return
        var i = before.length
        while (i > 0 && (before[i - 1].isLetter() || before[i - 1] == '\'')) i--
        val word = before.substring(i)
        if (word.isEmpty() || i == 0 && before.length >= 40) return
        val extracted = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) ?: return
        val cursor = extracted.startOffset + extracted.selectionStart
        ic.setComposingRegion(cursor - word.length, cursor)
        composing.setLength(0)
        composing.append(word)
        composingAutoCap = false
        composingSwipe = false
    }

    override fun action() {
        keepSpoken()
        val ic = currentInputConnection ?: return
        commitComposing(autocorrect = false, trailing = "")
        lastCorrection = null
        if (enterIsNewline) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else {
            ic.performEditorAction(actionId)
        }
        updateShift()
        refreshSuggestions()
    }

    /** Leertaste gehalten: aktuelles Wort abschließen, dann Cursor bewegen. */
    override fun startTrackpad() {
        keepSpoken()
        commitComposing(autocorrect = false, trailing = "")
        lastCorrection = null
        state.words = emptyList()
    }

    override fun moveCursor(dx: Int, dy: Int) {
        keepSpoken()
        val code = when {
            dx > 0 -> KeyEvent.KEYCODE_DPAD_RIGHT
            dx < 0 -> KeyEvent.KEYCODE_DPAD_LEFT
            dy > 0 -> KeyEvent.KEYCODE_DPAD_DOWN
            else -> KeyEvent.KEYCODE_DPAD_UP
        }
        sendDownUpKeyEvents(code)
    }

    /** Vorschlag aus der Leiste gewählt. */
    override fun pick(word: BarWord) {
        keepSpoken()
        val ic = currentInputConnection ?: return
        lastCorrection = null
        if (composing.isNotEmpty()) {
            val typed = composing.toString()
            resetWord()
            ic.commitText(word.text + " ", 1)
            if (word.literal && learn) UserWords.learn(word.text, prevWord, strong = true)
            else rememberWord(word.text, typed)
        } else {
            val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
            val sep = if (before.isNotEmpty() && !before[0].isWhitespace()) " " else ""
            ic.commitText(sep + word.text + " ", 1)
            rememberWord(word.text)
        }
        lastSpaceTime = 0L
        updateShift()
        refreshSuggestions()
    }

    /** Wisch-Spur auswerten (im Hintergrund aufrufen). */
    override fun decodeSwipe(trace: List<SwipeDecoder.P>, centers: Map<Char, SwipeDecoder.P>, keyWidth: Float): List<String> {
        val c = HashMap(centers)
        centers['s']?.let { c['ß'] = it }
        return SwipeDecoder.decode(trace, c, keyWidth, dict, UserWords.knownWords())
    }

    /** Gewischtes Wort einsetzen. */
    override fun swiped(candidates: List<String>) {
        keepSpoken()
        val ic = currentInputConnection ?: return
        hideFreshClip()
        if (candidates.isEmpty()) return
        lastCorrection = null
        if (composing.isNotEmpty()) {
            val w = composing.toString()
            resetWord()
            ic.commitText(w, 1)
            rememberWord(w)
        }
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        if (before.isNotEmpty() && !before[0].isWhitespace() && before[0] !in "([{\"„'") {
            ic.commitText(" ", 1)
        }
        val caps = state.shift
        fun styled(w: String): String = when {
            caps == 2 -> w.uppercase()
            caps == 1 -> w.replaceFirstChar { it.uppercase() }
            else -> w
        }
        val best = styled(candidates.first())
        composing.setLength(0)
        composing.append(best)
        composingSwipe = true
        composingAutoCap = caps == 1 && autoCapsWanted()
        lastSwipeAlternatives = candidates.drop(1).map { styled(it) }
        ic.setComposingText(composing, 1)
        autoSpaced = true
        if (state.shift == 1) state.shift = 0
        state.words = lastSwipeAlternatives.take(3).map { BarWord(it) }
    }

    /** Aktuelles Wort abschließen (mit Autokorrektur, falls passend). */
    private fun commitComposing(autocorrect: Boolean, trailing: String) {
        val ic = currentInputConnection ?: return
        if (composing.isEmpty()) {
            if (trailing.isNotEmpty()) ic.commitText(trailing, 1)
            return
        }
        val typed = composing.toString()
        val swipe = composingSwipe
        val correction = if (autocorrect && autoCorrectOn && !swipe) correctionFor(typed) else null
        resetWord()
        if (correction != null && correction != typed) {
            ic.commitText(correction + trailing, 1)
            lastCorrection = Triple(typed, correction, trailing)
            rememberWord(correction, typed)
        } else {
            ic.commitText(typed + trailing, 1)
            rememberWord(typed)
        }
    }

    private fun rememberWord(word: String, typed: String? = null) {
        val w = normalizeForLearning(word, typed)
        if (learn) UserWords.learn(w, prevWord, inDict = (dict?.knownFrequency(w) ?: -1) >= 0)
        prevWord = w
    }

    /** Groß nur wegen Satzanfang → klein lernen, wenn das Wort sonst klein geschrieben wird. */
    private fun normalizeForLearning(word: String, @Suppress("UNUSED_PARAMETER") typed: String?): String {
        if (word.isEmpty() || !word[0].isUpperCase()) return word
        val canon = dict?.canonical(word)
        return if (canon != null && canon[0].isLowerCase() && word.drop(1) == canon.drop(1)) canon else word
    }

    private fun correctionFor(typed: String): String? {
        val d = dict ?: return null
        if (typed.length < 2 || typed.any { it.isDigit() }) return null
        if (UserWords.isKnown(typed)) return null
        val typedFreq = d.knownFrequency(typed)
        val best = d.suggest(typed, 10).filter { !it.completion && it.distance > 0f }
            .maxByOrNull { personalScore(it) } ?: return null
        val bestFreq = d.frequency(best.word)
        if (typedFreq >= 0) {
            // Bekanntes, aber seltenes Wort: nur bei Nachbartaste und viel häufigerem Wort korrigieren
            // (z. B. „och“ → „ich“, „fa“ → „da“)
            if (best.distance > 0.6f || bestFreq < typedFreq + 50 || bestFreq < 140) return null
            return applyCase(best.word, typed)
        }
        val limit = when {
            typed.length == 2 -> 0.6f
            typed.length <= 4 -> 1.0f
            else -> 1.6f
        }
        if (best.distance > limit) return null
        if (bestFreq < (if (typed.length == 2) 140 else 30)) return null
        return applyCase(best.word, typed)
    }

    private fun applyCase(word: String, typed: String): String = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase()
        typed[0].isUpperCase() -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }

    private fun resetWord() {
        composing.setLength(0)
        composingAutoCap = false
        composingSwipe = false
        lastSwipeAlternatives = emptyList()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        captureTypedSoon()
        if (spokenShown.isNotEmpty()) {
            val atEnd = newSelStart == newSelEnd && (
                (candidatesStart >= 0 && newSelStart == candidatesEnd) ||
                    currentInputConnection?.getTextBeforeCursor(spokenShown.length, 0)?.toString() == spokenShown
                )
            if (!atEnd) keepSpoken()
        }
        if (composing.isNotEmpty()) {
            val consistent = if (candidatesStart >= 0) {
                newSelStart == newSelEnd && newSelStart == candidatesEnd
            } else {
                // Manche Apps melden den Bearbeitungsbereich nicht – dann am Text prüfen
                newSelStart == newSelEnd &&
                    currentInputConnection?.getTextBeforeCursor(composing.length, 0)?.toString() == composing.toString()
            }
            if (!consistent) {
                // Cursor wurde woanders hingesetzt
                currentInputConnection?.finishComposingText()
                resetWord()
                lastCorrection = null
                refreshSuggestions()
            }
        }
        updateShift()
    }

    // ------------------------------------------------------------------
    // Umschalttaste
    // ------------------------------------------------------------------

    override fun toggleShift(doubleTap: Boolean) {
        state.shift = when {
            state.shift == 2 -> 0
            state.shift == 1 && doubleTap -> 2
            state.shift == 1 -> 0
            else -> 1
        }
    }

    private fun autoCapsWanted(): Boolean {
        if (state.kind != FieldKind.TEXT) return false
        val ic = currentInputConnection ?: return false
        val info = currentInputEditorInfo ?: return false
        return try {
            ic.getCursorCapsMode(info.inputType) != 0
        } catch (_: Exception) {
            false
        }
    }

    private fun updateShift() {
        if (state.shift == 2) return
        if (composing.isNotEmpty()) {
            if (state.shift == 1 && !composingSwipe) state.shift = 0
            return
        }
        state.shift = if (autoCapsWanted()) 1 else 0
    }

    // ------------------------------------------------------------------
    // Vorschläge
    // ------------------------------------------------------------------

    private fun refreshSuggestions(noAuto: Boolean = false) {
        suggestJob?.cancel()
        if (!suggestionsOn) {
            state.words = emptyList()
            return
        }
        if (composingSwipe) {
            state.words = lastSwipeAlternatives.take(3).map { BarWord(it) }
            return
        }
        val typed = composing.toString()
        val prev = prevWord
        val d = dict
        suggestJob = scope.launch {
            val list = withContext(Dispatchers.Default) {
                if (typed.isEmpty()) {
                    if (prev == null) emptyList()
                    else UserWords.nextWords(prev).map { BarWord(it) }
                } else buildWords(typed, d, noAuto)
            }
            state.words = list
        }
    }

    /**
     * Punkte eines Vorschlags, angepasst an dich: Wörter, die du oft schreibst, und Wörter,
     * die du nach dem vorigen Wort oft verwendest, kommen nach vorne.
     */
    private fun personalScore(c: Candidate): Float {
        var score = c.score + minOf(UserWords.count(c.word), 25) * 7f
        val prev = prevWord
        if (prev != null) {
            val next = UserWords.nextCount(prev, c.word)
            if (next > 0) score += 40f + minOf(next, 10) * 8f
        }
        return score
    }

    private fun buildWords(typed: String, d: WordDictionary?, noAuto: Boolean): List<BarWord> {
        val cands = ArrayList<Candidate>()
        d?.suggest(typed, 8)?.let { cands.addAll(it) }
        cands.addAll(UserWords.suggest(typed))
        val seen = HashSet<String>()
        val ordered = cands.sortedByDescending { personalScore(it) }
            .map { applyCase(it.word, typed) }
            .filter { seen.add(it.lowercase()) }
        val known = (d?.knownFrequency(typed) ?: -1) >= 0 || UserWords.isKnown(typed)
        val auto = if (!noAuto && autoCorrectOn) correctionFor(typed) else null
        val out = ArrayList<BarWord>()
        if (!known) out.add(BarWord(typed, literal = true))
        if (auto != null) out.add(BarWord(auto, auto = true))
        for (w in ordered) {
            if (out.size >= 3) break
            if (out.any { it.text.equals(w, ignoreCase = false) }) continue
            if (w == typed && known) {
                out.add(0, BarWord(w)); continue
            }
            out.add(BarWord(w))
        }
        return out.take(3)
    }

    // ------------------------------------------------------------------
    // Zwischenablage
    // ------------------------------------------------------------------

    private val clipListener = android.content.ClipboardManager.OnPrimaryClipChangedListener {
        if (syncSystemClip(fromListener = true)) {
            state.clipsRecent = ClipStore.recent()
            showFreshClip()
        }
    }

    /**
     * Übernimmt den aktuellen Inhalt der System-Zwischenablage in die Qeyvacy-Zwischenablage.
     * Wird auch beim Öffnen der Tastatur aufgerufen: so kommt auch an, was in einem anderen Profil
     * (Arbeitsprofil, privater Bereich) kopiert wurde – dort sieht der Listener die Änderung nicht.
     * Gibt true zurück, wenn etwas Neues dazugekommen ist.
     */
    private fun syncSystemClip(fromListener: Boolean = false): Boolean {
        try {
            val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return false
            if (!fromListener && !cm.hasPrimaryClip()) return false
            val clip = cm.primaryClip ?: return false
            val desc = clip.description
            // Vertrauliches (z. B. kopierte Passwörter) nie übernehmen
            if (desc?.extras?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE) == true) return false
            if (desc?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return false
            if (clip.itemCount == 0) return false
            val text = clip.getItemAt(0).coerceToText(this)?.toString()?.trim() ?: return false
            if (text.isEmpty() || text == lastSystemClip) return false
            lastSystemClip = text
            if (ClipStore.recent().firstOrNull()?.text == text) return false
            ClipStore.add(text)
            // Beim Öffnen nur dann mittig anbieten, wenn es gerade erst kopiert wurde
            if (!fromListener) {
                val age = System.currentTimeMillis() - (desc?.timestamp ?: 0L)
                if (age in 0 until FRESH_CLIP_MS) {
                    state.clipsRecent = ClipStore.recent()
                    showFreshClip()
                }
            }
            return true
        } catch (_: Exception) {
            return false
        }
    }

    private var lastSystemClip: String? = null

    // ------------------------------------------------------------------
    // Spracheingabe (lokal, Parakeet v3)

    private var recorder: at.qeyvacy.app.voice.VoiceRecorder? = null
    private var voiceJob: Job? = null
    private var voiceReleaseJob: Job? = null
    private var voiceMsgJob: Job? = null

    override fun mic() {
        when (state.voice) {
            2 -> {
                recorder?.stop()
                return
            }
            1, 3 -> return
        }
        if (state.kind == FieldKind.PASSWORD) return
        val ready = at.qeyvacy.app.voice.VoiceModel.isInstalled(this) &&
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!ready) {
            try {
                startActivity(
                    android.content.Intent(this, at.qeyvacy.app.voice.VoiceSetupActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
            }
            return
        }
        commitComposing(autocorrect = false, trailing = "")
        hideFreshClip()
        val lang = at.qeyvacy.app.voice.VoiceModel.language(this)
        state.voiceLangName = if (lang == "auto") "" else if (lang == at.qeyvacy.app.voice.VoiceModel.TINY_DE) "TinyASR" else at.qeyvacy.app.voice.VoiceModel.LANGUAGES[lang].orEmpty()
        val voicePackage = currentInputEditorInfo?.packageName
        voiceReleaseJob?.cancel()
        voiceMsgJob?.cancel()
        state.voiceMsg = null
        spokenShown = ""
        // TinyASR hört schon während des Sprechens mit: der Text erscheint gleich im Feld
        val live = if (lang == at.qeyvacy.app.voice.VoiceModel.TINY_DE) {
            at.qeyvacy.app.voice.TinyEngine.start(this) { t ->
                mainExecutor.execute { showSpoken(t, voicePackage) }
            }
        } else null
        val rec = at.qeyvacy.app.voice.VoiceRecorder(onSamples = live?.let { l -> { pcm -> l.feed(pcm) } }) { lvl ->
            mainExecutor.execute { state.voiceLevel = lvl }
        }
        recorder = rec
        state.voice = 2
        voiceCancelled = false
        voiceJob = scope.launch {
            // Modell lädt parallel zur Aufnahme – man kann sofort sprechen
            val loading = async(Dispatchers.Default) {
                if (live != null) {
                    at.qeyvacy.app.voice.SpeechEngine.releaseLarge()
                    true
                } else at.qeyvacy.app.voice.SpeechEngine.load(this@QeyvacyKeyboardService)
            }
            val samples = withContext(Dispatchers.IO) { rec.record() }
            recorder = null
            state.voiceLevel = 0f
            if ((samples == null && spokenShown.isEmpty()) || voiceCancelled) {
                samples?.fill(0f)
                live?.cancel()
                state.voice = 0
                loading.await()
                scheduleVoiceRelease()
                return@launch
            }
            state.voice = 3
            val text = try {
                if (live != null) withContext(Dispatchers.IO) { live.finish() }
                else if (loading.await()) withContext(Dispatchers.Default) { samples?.let { at.qeyvacy.app.voice.SpeechEngine.transcribe(it) } }
                else null
            } catch (_: Throwable) {
                null
            } finally {
                samples?.fill(0f)
            }
            state.voice = 0
            when {
                // Inzwischen anderes Feld, andere App oder Passwortfeld: Text verwerfen
                voiceCancelled || currentInputEditorInfo?.packageName != voicePackage || state.kind == FieldKind.PASSWORD -> Unit
                // Schon im Feld: endgültige Fassung an dieselbe Stelle setzen
                spokenShown.isNotEmpty() -> finishSpoken(text)
                text == null -> voiceMessage("Sprachmodell konnte nicht geladen werden")
                text.isBlank() -> voiceMessage("Nichts verstanden – nochmal versuchen")
                else -> insertSpoken(text)
            }
            scheduleVoiceRelease()
        }
    }

    private var voiceCancelled = false

    /** Was gerade live im Feld steht (samt Leerzeichen davor); leer = nichts. */
    private var spokenShown = ""
    private var spokenPrefix = ""

    /** Zwischenstand ins Feld schreiben. Er bleibt „in Bearbeitung“ und wird laufend ersetzt. */
    private fun showSpoken(text: String, pkg: String?) {
        if (state.voice == 0 || voiceCancelled || text.isBlank()) return
        if (currentInputEditorInfo?.packageName != pkg || state.kind == FieldKind.PASSWORD) return
        val ic = currentInputConnection ?: return
        recorder?.heard()
        if (spokenShown.isEmpty()) {
            commitComposing(autocorrect = false, trailing = "")
            lastCorrection = null
            val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
            spokenPrefix = if (before.isNotEmpty() && !before[0].isWhitespace()) " " else ""
        }
        spokenShown = spokenPrefix + text
        ic.setComposingText(spokenShown, 1)
    }

    /** Aufnahme fertig: Zwischenstand durch den endgültigen Text ersetzen. */
    private fun finishSpoken(text: String?) {
        val ic = currentInputConnection
        val final = if (text.isNullOrBlank()) spokenShown else spokenPrefix + text
        spokenShown = ""
        if (ic == null) return
        val after = ic.getTextAfterCursor(1, 0)?.toString().orEmpty()
        ic.commitText(if (after.isEmpty() || !after[0].isWhitespace()) "$final " else final, 1)
        prevWord = null
        updateShift()
        refreshSuggestions()
    }

    /** Man tippt weiter oder setzt den Cursor um: Text so stehen lassen, wie er da steht, Aufnahme beenden. */
    private fun keepSpoken() {
        if (spokenShown.isEmpty()) return
        cancelVoice()
        currentInputConnection?.finishComposingText()
        prevWord = null
    }

    private fun cancelVoice() {
        spokenShown = ""
        voiceCancelled = true
        recorder?.stop()
    }

    private fun insertSpoken(text: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(1, 0)?.toString().orEmpty()
        val sb = StringBuilder()
        if (before.isNotEmpty() && !before[0].isWhitespace()) sb.append(' ')
        sb.append(text)
        if (after.isEmpty() || !after[0].isWhitespace()) sb.append(' ')
        ic.commitText(sb.toString(), 1)
        prevWord = null
        updateShift()
        refreshSuggestions()
    }

    private fun voiceMessage(msg: String) {
        voiceMsgJob?.cancel()
        state.voiceMsg = msg
        voiceMsgJob = scope.launch {
            delay(2500)
            state.voiceMsg = null
        }
    }

    /** Das Modell braucht viel Arbeitsspeicher: nach 3 Min. ohne Sprechen wieder freigeben. */
    private fun scheduleVoiceRelease() {
        voiceReleaseJob?.cancel()
        voiceReleaseJob = scope.launch {
            delay(180_000)
            if (state.voice == 0) withContext(Dispatchers.Default) { at.qeyvacy.app.voice.SpeechEngine.release() }
        }
    }

    private var freshClipJob: kotlinx.coroutines.Job? = null

    /** Gerade Kopiertes 60 Sek. lang in der Mitte der Leiste anbieten (wie am iPhone). */
    private fun showFreshClip() {
        if (deviceLocked()) return
        val c = ClipStore.recent().firstOrNull() ?: return
        state.freshClip = c
        freshClipJob?.cancel()
        freshClipJob = scope.launch {
            delay(FRESH_CLIP_MS)
            state.freshClip = null
        }
    }

    private fun hideFreshClip() {
        if (state.freshClip == null) return
        freshClipJob?.cancel()
        state.freshClip = null
    }

    override fun refreshClips() {
        if (deviceLocked()) {
            hideFreshClip()
            state.clipsRecent = emptyList()
            state.clipsPinned = emptyList()
            return
        }
        syncSystemClip()
        state.clipsRecent = ClipStore.recent()
        state.clipsPinned = ClipStore.pinned()
    }

    override fun pasteClip(c: Clip) {
        keepSpoken()
        hideFreshClip()
        commitComposing(autocorrect = false, trailing = "")
        lastCorrection = null
        currentInputConnection?.commitText(c.text, 1)
        updateShift()
        refreshSuggestions()
    }

    override fun togglePin(c: Clip) {
        if (state.clipsPinned.any { it.text == c.text }) ClipStore.unpin(c) else ClipStore.pin(c)
        refreshClips()
    }

    override fun moveClip(c: Clip, delta: Int) {
        ClipStore.move(c, delta)
        refreshClips()
    }

    override fun deleteClip(c: Clip) {
        ClipStore.delete(c)
        refreshClips()
    }

    // ------------------------------------------------------------------
    // Passwort-Leiste
    // ------------------------------------------------------------------

    /** Kontoauswahl öffnen (Fingerabdruck in einem kleinen Glas-Fenster). */
    override fun openAccountPicker() {
        keepSpoken()
        val pkg = currentInputEditorInfo?.packageName ?: return
        if (pkg == packageName || deviceLocked()) return
        commitComposing(autocorrect = false, trailing = "")
        captureTyped()
        KeyboardBridge.service = this
        val intent = Intent(this, KeyboardPickActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            putExtra(KeyboardPickActivity.EXTRA_PACKAGE, pkg)
            // Website gilt als bestätigt, wenn das Autofill genau dieses Feld gemeldet hat oder gerade eben
            putExtra(
                KeyboardPickActivity.EXTRA_CONFIRMED,
                state.loginField || (pkg != null && at.qeyvacy.app.autofill.PageMemory.justReported(pkg))
            )
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private var fieldNo = 0
    private var captureJob: Job? = null

    /** E-Mail bzw. Benutzername aus dem aktuellen Feld als Vorschlag für „Neues Konto“ merken (nur im Arbeitsspeicher). */
    private fun captureTyped() {
        captureJob?.cancel()
        val info = currentInputEditorInfo ?: return
        val pkg = info.packageName ?: return
        if (pkg == packageName || multiLine) return
        if (state.kind != FieldKind.TEXT && state.kind != FieldKind.EMAIL && state.kind != FieldKind.PHONE) return
        if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_SEND) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(120, 0)?.toString() ?: return
        val after = ic.getTextAfterCursor(120, 0)?.toString().orEmpty()
        val hint = listOf(info.hintText, info.label, info.fieldName).joinToString(" ") { it?.toString().orEmpty() }
        at.qeyvacy.app.autofill.PageMemory.onTyped(pkg, fieldNo, before + after, hint)
    }

    private fun captureTypedSoon() {
        captureJob?.cancel()
        captureJob = scope.launch {
            delay(120)
            captureTyped()
        }
    }

    /** Automatisches Einfügen nach der Kontowahl: 1 = Name, dann weiter zum Passwort; 2 = wartet aufs Passwortfeld */
    private var autoFill = 0
    private var autoFillUntil = 0L

    fun setCredential(c: PickedCredential) {
        clearCredential()
        state.credential = c
        state.showCredential = true
        autoFill = 1
        autoFillUntil = System.currentTimeMillis() + 20_000L
        clearCredentialJob = scope.launch {
            delay(CREDENTIAL_TTL_MS)
            clearCredential()
        }
    }

    /** „N26 – Passwort“ bzw. „N26 – name@mail.at“ statt nur „Konto wählen“. */
    private fun updateAccountLabel(info: EditorInfo) {
        val pkg = info.packageName
        if (pkg.isNullOrBlank() || pkg == packageName || deviceLocked()) {
            state.accountLabel = "Konto wählen"
            return
        }
        if (at.qeyvacy.app.core.Origins.isBrowser(this, pkg)) {
            val page = at.qeyvacy.app.autofill.PageMemory.pageFor(pkg)
            val site = page?.domain
            state.accountLabel = when {
                site == null -> "Konto wählen"
                at.qeyvacy.app.core.Vault.isUnlocked && at.qeyvacy.app.core.Matching.candidates(
                    at.qeyvacy.app.core.Requester.build(this, pkg, site, page.scheme)
                ).isEmpty() -> "$site – Neues Konto"
                else -> "$site – Passwort"
            }
            return
        }
        val name = try {
            val ai = packageManager.getApplicationInfo(pkg, android.content.pm.PackageManager.ApplicationInfoFlags.of(0))
            packageManager.getApplicationLabel(ai).toString()
        } catch (_: Exception) {
            null
        }
        var label = if (name != null) "$name – Passwort" else "Konto wählen"
        if (at.qeyvacy.app.core.Vault.isUnlocked) {
            try {
                val found = at.qeyvacy.app.core.Matching.candidates(at.qeyvacy.app.core.Requester.build(this, pkg, null, null))
                if (found.size == 1) {
                    val e = found[0]
                    label = e.title + " – " + e.username.ifBlank { "Passwort" }
                } else if (found.size > 1 && name != null) {
                    label = "$name – ${found.size} Konten"
                }
            } catch (_: Exception) {
            }
        }
        state.accountLabel = label
    }

    /**
     * Nach der Kontowahl füllt die Tastatur selbst aus: im Namensfeld den Namen, dann weiter
     * zum Passwortfeld und dort das Passwort – ohne Zwischenablage.
     */
    /** Gehört das aktuelle Feld noch zur App und Website, für die der Fingerabdruck gegeben wurde? */
    private fun siteMatches(c: PickedCredential): Boolean {
        val domain = c.domain ?: return true
        val page = at.qeyvacy.app.autofill.PageMemory.pageFor(c.packageName) ?: return false
        return page.domain != null && at.qeyvacy.app.core.Origins.sameHost(page.domain, domain)
    }

    /** Vor jedem Einsetzen von Hand: läuft ab, andere App oder andere Website → verwerfen statt einsetzen. */
    private fun usableCredential(): PickedCredential? {
        val c = state.credential ?: return null
        if (System.currentTimeMillis() > c.until || !siteMatches(c)) {
            clearCredential()
            return null
        }
        return c.takeIf { currentInputEditorInfo?.packageName == it.packageName }
    }

    private fun maybeAutoFill(info: EditorInfo) {
        val c = state.credential ?: return
        if (autoFill == 0 || System.currentTimeMillis() > autoFillUntil || info.packageName != c.packageName) return
        val field = fieldNo
        scope.launch {
            delay(150)
            // Neue Seite: der Browser meldet sie beim ersten Feld. Kurz darauf warten, außer dieses Feld ist schon bestätigt.
            if (c.domain != null) {
                var waited = 0
                while (!state.loginField && waited < 450) {
                    delay(50)
                    waited += 50
                }
            }
            // Inzwischen anderes Feld, andere App, andere Website oder verworfen → nichts einsetzen
            if (field != fieldNo || state.credential !== c || autoFill == 0) return@launch
            if (currentInputEditorInfo?.packageName != c.packageName || !siteMatches(c)) return@launch
            val ic = currentInputConnection ?: return@launch
            val empty = ic.getTextBeforeCursor(1, 0).isNullOrEmpty() && ic.getTextAfterCursor(1, 0).isNullOrEmpty()
            if (state.kind == FieldKind.PASSWORD) {
                if (empty) ic.commitText(String(c.password), 1)
                autoFill = 0
                state.showCredential = false
            } else if (autoFill == 1) {
                if (empty && c.username.isNotEmpty()) ic.commitText(c.username, 1)
                autoFill = 2
                ic.performEditorAction(EditorInfo.IME_ACTION_NEXT)
            } else if (!empty && autoFill in 2..3) {
                // E-Mail und Benutzername sind schon ausgefüllt → weiter bis zum Passwort
                autoFill++
                ic.performEditorAction(EditorInfo.IME_ACTION_NEXT)
            }
        }
    }

    override fun clearCredential() {
        autoFill = 0
        clearCredentialJob?.cancel()
        state.credential?.password?.fill('\u0000')
        state.credential = null
        state.showCredential = false
    }

    override fun insertUsername() {
        keepSpoken()
        val c = usableCredential() ?: return
        commitComposing(false, "")
        currentInputConnection?.commitText(c.username, 1)
    }

    override fun insertPassword() {
        keepSpoken()
        val c = usableCredential() ?: return
        commitComposing(false, "")
        currentInputConnection?.commitText(String(c.password), 1)
    }

    override fun insertOtp() {
        keepSpoken()
        val c = usableCredential() ?: return
        val otp = at.qeyvacy.app.core.Vault.otpElement(c.entryId) ?: return
        commitComposing(false, "")
        currentInputConnection?.commitText(String(otp.token), 1)
    }

    // ------------------------------------------------------------------
    // Vorschläge vom Autofill (in der Leiste statt im grauen Kästchen)
    // ------------------------------------------------------------------

    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        return try {
            val chip = inlineChipSize()
            val style = InlineStyle.build(this, chip.width, chip.height)
            val spec = InlinePresentationSpec.Builder(chip, chip).setStyle(style).build()
            InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(3).build()
        } catch (_: Exception) {
            null
        }
    }

    /** Feste Größe der Konto-Vorschläge: mittig in der Leiste, mit Platz für die Knöpfe links und rechts. */
    private fun inlineChipSize(): Size {
        val d = resources.displayMetrics.density
        val w = (resources.displayMetrics.widthPixels - 2 * 56 * d).coerceAtMost(280 * d)
        return Size(w.toInt(), (38 * d).toInt())
    }

    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        val suggestions = response.inlineSuggestions
        if (suggestions.isEmpty()) {
            state.inline = emptyList()
            return true
        }
        // Vorschläge von Qeyvacys eigenem Autofill nicht als Systemchip zeigen: dessen Bestätigungsfenster
        // liegt in der Aufgabe der fremden App, und Banking-Apps wie N26 beenden sich dann bei gesperrtem
        // Tresor. Stattdessen der eigene Konto-Knopf („N26 – Passwort“), der ein eigenes Fenster öffnet.
        // Gilt auch im Browser: dort stürzte die Seite beim Tippen auf den Systemvorschlag ab.
        if (ownAutofillActive()) {
            state.inline = emptyList()
            state.loginField = true
            currentInputEditorInfo?.let { updateAccountLabel(it) }
            return true
        }
        val chip = inlineChipSize()
        val views = arrayOfNulls<View>(suggestions.size)
        var pending = suggestions.size
        suggestions.forEachIndexed { i, s ->
            try {
                s.inflate(this, chip, mainExecutor) { v ->
                    views[i] = v
                    pending--
                    if (pending == 0) state.inline = views.filterNotNull()
                }
            } catch (_: Exception) {
                pending--
                if (pending == 0) state.inline = views.filterNotNull()
            }
        }
        return true
    }

    private fun ownAutofillActive(): Boolean = try {
        // true, wenn Qeyvacy selbst der aktive Autofill-Dienst ist
        getSystemService(android.view.autofill.AutofillManager::class.java)?.hasEnabledAutofillServices() == true
    } catch (_: Exception) {
        false
    }

    companion object {
        const val OVERHANG_DP = 28
        const val CORNER_DP = 22
        private val PASSWORD_HINT = Regex("\\b(passwort|password|kennwort|pin|passcode|geheimzahl)\\b")
        private const val CREDENTIAL_TTL_MS = 120_000L
        private const val FRESH_CLIP_MS = 60_000L
    }
}

/** Verbindung zwischen Kontoauswahl und Tastatur (nur im Speicher). */
object KeyboardBridge {
    @Volatile
    var service: QeyvacyKeyboardService? = null
}
