/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 */
package at.qeyvacy.app.ime

/** Was die Tasten auslösen. Die echte Tastatur tippt, die Vorschau in den Einstellungen tut nichts. */
interface KbActions {
    fun type(s: String)
    fun space()
    fun backspace()
    fun action()
    fun pick(word: BarWord)
    fun swiped(candidates: List<String>)
    fun decodeSwipe(trace: List<SwipeDecoder.P>, centers: Map<Char, SwipeDecoder.P>, keyWidth: Float): List<String>
    fun switchLanguage()
    fun showSystemPicker()
    fun toggleShift(doubleTap: Boolean)
    fun openAccountPicker()
    fun insertUsername()
    fun insertPassword()
    fun insertOtp()
    fun clearCredential()
    fun startTrackpad()
    fun moveCursor(dx: Int, dy: Int)
    fun refreshClips()
    fun pasteClip(c: Clip)
    fun togglePin(c: Clip)
    fun deleteClip(c: Clip)
    fun moveClip(c: Clip, delta: Int)
    /** Emoji einsetzen und unter „Zuletzt benutzt“ merken */
    fun emoji(e: String) = type(e)
    /** Mikrofon: Spracheingabe starten bzw. beenden */
    fun mic() {}
}

/** Vorschau: Tasten reagieren optisch, schreiben aber nichts. */
class PreviewActions(private val state: KbState) : KbActions {
    override fun type(s: String) { if (state.shift == 1) state.shift = 0 }
    override fun space() {}
    override fun backspace() {}
    override fun action() {}
    override fun pick(word: BarWord) {}
    override fun swiped(candidates: List<String>) {}
    override fun decodeSwipe(trace: List<SwipeDecoder.P>, centers: Map<Char, SwipeDecoder.P>, keyWidth: Float) = emptyList<String>()
    override fun switchLanguage() { state.lang = if (state.lang == "de") "en" else "de" }
    override fun showSystemPicker() {}
    override fun toggleShift(doubleTap: Boolean) {
        state.shift = when {
            state.shift == 2 -> 0
            state.shift == 1 && doubleTap -> 2
            state.shift == 1 -> 0
            else -> 1
        }
    }
    override fun openAccountPicker() {}
    override fun insertUsername() {}
    override fun insertPassword() {}
    override fun insertOtp() {}
    override fun clearCredential() {}
    override fun startTrackpad() {}
    override fun moveCursor(dx: Int, dy: Int) {}
    override fun refreshClips() {}
    override fun pasteClip(c: Clip) {}
    override fun togglePin(c: Clip) {}
    override fun deleteClip(c: Clip) {}
    override fun moveClip(c: Clip, delta: Int) {}
}
