/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Oberfläche der Qeyvacy-Tastatur (Glas-Look wie die Tresor-Tastatur):
 * Tasten 45 dp hoch, 5 dp Abstand, 11 dp zwischen den Reihen, Buchstaben-Blase beim Drücken,
 * lange drücken für Sonderzeichen, Wisch-Tippen über die Buchstaben.
 */
package at.qeyvacy.app.ime

import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import android.content.Context
import android.media.AudioManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

/** Maße der Tastatur – passen sich dem Handy und der eingestellten Größe an. */
internal object KbMetrics {
    @Volatile var keyH = 45f
    @Volatile var fontScale = 1f
    @Volatile var gap = 1f
}

private val KEY_H: Dp get() = KbMetrics.keyH.dp
private val NUM_H: Dp get() = (KbMetrics.keyH * 1.16f).dp
private val KEY_GAP: Dp get() = (5f * KbMetrics.gap).dp
private val CORNER = QeyvacyKeyboardService.CORNER_DP.dp
private val ROW_GAP: Dp get() = (KbMetrics.keyH * 0.245f * KbMetrics.gap).dp
private val BAR_H: Dp get() = (KbMetrics.keyH * 0.98f).dp
private val KEY_RADIUS = 9.dp
private val SEND_BLUE = Color(0xFF0A84FF)
private val ACCENT = Color(0xFF4C9DFF)
private val BUBBLE = Color(0xFF6E7183)
private val INK = Color(0xFF1C1C24)
/** Schriftgröße passend zur Tastenhöhe – unabhängig von der System-Schriftgröße, damit nichts abgeschnitten wird. */
private fun ts(v: Float) = (v * KbMetrics.keyH / 45f / KbMetrics.fontScale).sp
private val KEY_TEXT: TextStyle get() = TextStyle(fontSize = ts(23f), color = Color.White)
private val FN_TEXT: TextStyle get() = TextStyle(fontSize = ts(16f), fontWeight = FontWeight.Medium, color = Color.White)
/** Google Sans (OFL) für die Wortvorschläge */
private val GoogleSans = androidx.compose.ui.text.font.FontFamily(
    androidx.compose.ui.text.font.Font(at.qeyvacy.app.R.font.google_sans_regular, FontWeight.Normal),
    androidx.compose.ui.text.font.Font(at.qeyvacy.app.R.font.google_sans_medium, FontWeight.Medium),
)
private val BAR_TEXT: TextStyle get() = TextStyle(fontSize = ts(17f), color = Color.White, fontFamily = GoogleSans)

/** Lange drücken: Sonderzeichen wie am iPhone (mit dem Finger seitlich auswählen). */
private val ALTS: Map<Char, List<String>> = mapOf(
    'a' to listOf("ä", "à", "á", "â", "æ", "ã", "å"),
    'o' to listOf("ö", "ò", "ó", "ô", "õ", "ø", "œ"),
    'u' to listOf("ü", "ù", "ú", "û"),
    'e' to listOf("é", "è", "ê", "ë", "€"),
    's' to listOf("ß", "š", "ś", "ş"),
    'c' to listOf("č", "ć", "ç"),
    'z' to listOf("ž", "ź", "ż"),
    'n' to listOf("ñ", "ń"),
    'i' to listOf("í", "ì", "î", "ï", "ı"),
    'y' to listOf("ý", "ÿ"),
    'd' to listOf("đ"),
    'g' to listOf("ğ"),
    'l' to listOf("ł"),
    '-' to listOf("–", "—", "•"),
    '?' to listOf("¿"),
    '!' to listOf("¡"),
    '"' to listOf("„", "“", "”", "«", "»"),
    '\'' to listOf("‚", "‘", "’"),
    '€' to listOf("$", "£", "¥", "₺", "₽"),
    '.' to listOf("…"),
)

private fun languageName(lang: String) = when (lang) {
    "de" -> "Deutsch"
    "en" -> "English"
    else -> lang
}

private object KbIcons {
    private fun stroke(name: String, d: String, width: Float = 2f) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(d),
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()

    private fun filled(name: String, d: String) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(d),
            fill = SolidColor(Color.White),
        ).build()

    // Das X sitzt genau in der Mitte des Pfeil-Körpers (Körper 7…21 → Mitte 14)
    val backspace = stroke("backspace", "M7 5h12a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2H7l-5 -7z M11.6 9.6l4.8 4.8 M16.4 9.6l-4.8 4.8", 1.8f)
    val shift = stroke("shift", "M12 4l8 8h-4v7H8v-7H4z")
    val shiftOn = filled("shiftOn", "M12 3.2l8.8 8.8h-4.3v7.5h-9v-7.5H3.2z")
    val emoji = stroke("emoji", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0 -18z M8.5 14a4 4 0 0 0 7 0 M9 9.5h.01 M15 9.5h.01")
    val globe = stroke("globe", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0 -18z M3 12h18 M12 3c2.5 2.6 3.8 5.6 3.8 9s-1.3 6.4 -3.8 9 M12 3c-2.5 2.6 -3.8 5.6 -3.8 9s1.3 6.4 3.8 9", 1.8f)
    val key = stroke("key", "M8 8a4 4 0 1 0 0 8a4 4 0 1 0 0 -8z M12 12h9 M18 12v3 M21 12v2")
    val close = stroke("close", "M7 7l10 10 M17 7l-10 10")
    val user = stroke("user", "M12 4a4 4 0 1 0 0 8a4 4 0 1 0 0 -8z M5 20c1.2 -3.4 3.8 -5 7 -5s5.8 1.6 7 5")
    val lock = stroke("lock", "M7 11h10a3 3 0 0 1 3 3v4a3 3 0 0 1 -3 3H7a3 3 0 0 1 -3 -3v-4a3 3 0 0 1 3 -3z M8 11V7a4 4 0 0 1 8 0v4")
    val clipboard = stroke("clipboard", "M9 4h6a1 1 0 0 1 1 1v1H8V5a1 1 0 0 1 1 -1z M8 5H7a2 2 0 0 0 -2 2v12a2 2 0 0 0 2 2h10a2 2 0 0 0 2 -2V7a2 2 0 0 0 -2 -2h-1 M9 12h6 M9 16h4", 1.8f)
    val pin = stroke("pin", "M9 4h6l-1 5l3 3v1H7v-1l3 -3z M12 13v7", 1.8f)
    val pinned = filled("pinned", "M9 3.5h6l-1 5.2l3 3V13H7v-1.3l3 -3z M11.2 13h1.6v7.2h-1.6z")
    val trash = stroke("trash", "M5 7h14 M10 7V5h4v2 M7 7l1 12h8l1 -12", 1.8f)
    val mic = stroke("mic", "M12 3a3 3 0 0 1 3 3v6a3 3 0 0 1 -6 0V6a3 3 0 0 1 3 -3z M5.5 11a6.5 6.5 0 0 0 13 0 M12 17.5V21", 1.9f)
    val leaf = stroke("leaf", "M5 19C4 10 10 4 20 4c0 10 -6 16 -15 15z M5 19l8 -8", 1.8f)
    val cup = stroke("cup", "M5 9h11v5.5a4.5 4.5 0 0 1 -4.5 4.5h-2A4.5 4.5 0 0 1 5 14.5z M16 10.5h1.5a2.5 2.5 0 0 1 0 5H16 M8.5 4v2 M12.5 4v2", 1.8f)
    val car = stroke("car", "M4 16.5v-4.5l1.9 -5a1.5 1.5 0 0 1 1.4 -1h9.4a1.5 1.5 0 0 1 1.4 1l1.9 5v4.5z M4 12h16 M6.5 16.5v2.5 M17.5 16.5v2.5 M7.5 14.2h.01 M16.5 14.2h.01", 1.8f)
    val ball = stroke("ball", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0 -18z M12 3v18 M3 12h18 M5.6 5.6c3.5 3.5 3.5 9.3 0 12.8 M18.4 5.6c-3.5 3.5 -3.5 9.3 0 12.8", 1.6f)
    val bulb = stroke("bulb", "M9.5 17h5 M10.5 20.5h3 M9.5 17c0 -2.4 -3.5 -3.4 -3.5 -7.5a6 6 0 0 1 12 0c0 4.1 -3.5 5.1 -3.5 7.5", 1.8f)
    val heart = stroke("heart", "M12 20C6 15.5 3 12.3 3 8.9A4.7 4.7 0 0 1 12 7a4.7 4.7 0 0 1 9 1.9C21 12.3 18 15.5 12 20z", 1.8f)
    val flag = stroke("flag", "M6 21V4.5 M6 5c4 -2.5 8 2.5 12 0v8.5c-4 2.5 -8 -2.5 -12 0", 1.8f)
    val timer = stroke("timer", "M12 6a7 7 0 1 0 0 14a7 7 0 1 0 0 -14z M12 9v4l2 2 M10 3h4")
}

/** Gemeinsamer Glas-Look für alle Tasten: weicher Schatten unten, leichter Verlauf, hauchfeiner Rand. */
private fun Modifier.keyFace(kind: Int, pressed: Boolean): Modifier = drawBehind {
    // Jede Taste füllt ihre ganze Zelle (kein toter Zwischenraum) – sichtbar ist sie um den halben Abstand kleiner
    val gx = KEY_GAP.toPx() / 2f
    val gy = ROW_GAP.toPx() / 2f
    val size = androidx.compose.ui.geometry.Size(this.size.width - 2 * gx, this.size.height - 2 * gy)
    translate(gx, gy) {
    val r = CornerRadius(KEY_RADIUS.toPx())
    if (kind != 3) drawRoundRect(Color.Black.copy(alpha = 0.40f), topLeft = Offset(0f, 1.2.dp.toPx()), size = size, cornerRadius = r)
    val brush = when {
        kind == 2 -> Brush.verticalGradient(listOf(SEND_BLUE.copy(alpha = if (pressed) 0.75f else 1f), SEND_BLUE.copy(alpha = if (pressed) 0.65f else 0.92f)))
        kind == 4 -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.96f), Color.White.copy(alpha = 0.90f)))
        kind == 1 && !pressed -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.15f), Color.White.copy(alpha = 0.11f)))
        kind == 3 && !pressed -> Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
        pressed -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.46f), Color.White.copy(alpha = 0.40f)))
        else -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.31f), Color.White.copy(alpha = 0.25f)))
    }
    drawRoundRect(brush, size = size, cornerRadius = r)
    if (kind != 3) drawRoundRect(Color.White.copy(alpha = 0.06f), size = size, cornerRadius = r, style = Stroke(0.6.dp.toPx()))
    }
}

/** Tipp-Rückmeldung: kurzes Klicken (Vibration) und – wenn im System an – Tastenton. */
private fun keyFeedback(view: View, sound: Int = AudioManager.FX_KEYPRESS_STANDARD) {
    try {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    } catch (_: Exception) {
    }
    try {
        (view.context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.playSoundEffect(sound)
    } catch (_: Exception) {
    }
}

/** Lage der Buchstabentasten (Mitte, in Pixeln relativ zum Fenster) für das Wischen. */
private class KeyGeo {
    val centers = HashMap<Char, SwipeDecoder.P>()
    var keyWidth = 0f
}

@Composable
fun KeyboardUi(s: KbState, svc: KbActions) {
    KbMetrics.keyH = s.keyH
    KbMetrics.fontScale = s.fontScale
    KbMetrics.gap = s.gap
    // Bei neuer Größe alles neu aufbauen, damit jede Taste die neuen Maße übernimmt
    key(s.keyH, s.fontScale, s.navBottom, s.gap) { KeyboardBody(s, svc) }
}

@Composable
private fun KeyboardBody(s: KbState, svc: KbActions) {
    Column(Modifier.fillMaxWidth()) {
        // Durchsichtiger Streifen für die Buchstaben-Blasen der obersten Reihe
        Spacer(Modifier.fillMaxWidth().height(QeyvacyKeyboardService.OVERHANG_DP.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(Color(0xFF2A2C3C), Color(0xFF1A1B26))),
                    RoundedCornerShape(topStart = CORNER, topEnd = CORNER)
                )
                .drawBehind {
                    // weicher Glanz oben links, mit derselben Rundung (in den Ecken sieht man die App darunter)
                    drawRoundRect(
                        Brush.radialGradient(
                            listOf(Color.White.copy(alpha = 0.07f), Color.Transparent),
                            center = Offset(size.width * 0.2f, 0f), radius = size.width * 0.7f
                        ),
                        size = size,
                        cornerRadius = CornerRadius(CORNER.toPx())
                    )
                }
                .padding(start = 0.dp, end = 0.dp, top = 6.dp, bottom = 4.dp + s.navBottom.dp),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP / 2)
        ) {
            TopBar(s, svc)
            if (s.kind == FieldKind.NUMBER || s.kind == FieldKind.PHONE) NumberPad(s, svc) else LetterPad(s, svc)
        }
    }
}

// ───────────────────────── Leiste oben ─────────────────────────

@Composable
private fun TopBar(s: KbState, svc: KbActions) {
    val cred = s.credential
    // 0 = Konto gewählt, 1 = Konto-Vorschlag vom Autofill, 2 = Wortvorschläge, 3 = leer
    val barMode = when {
        s.mode == 4 -> 4
        s.mode == 3 && s.voice == 0 && !(s.showCredential && cred != null) -> 7
        s.voice != 0 || s.voiceMsg != null -> 6
        s.showCredential && cred != null -> 0
        s.freshClip != null -> 5
        s.inline.isNotEmpty() -> 1
        s.loginField && s.words.isEmpty() -> 3
        s.words.isNotEmpty() -> 2
        else -> 3
    }
    Row(
        Modifier.fillMaxWidth().height(BAR_H).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Links: Zwischenablage – rechts: Schlüssel. Gleich breit, dadurch steht die Mitte genau in der Mitte.
        BarIcon(KbIcons.clipboard, "Zwischenablage", active = s.mode == 4, start = false) {
            s.mode = if (s.mode == 4) 0 else 4
        }
        Crossfade(targetState = barMode, modifier = Modifier.weight(1f).fillMaxHeight(), label = "leiste") { m ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when (m) {
                    4 -> ClipTabs(s)
                    7 -> EmojiTabs(s)
                    6 -> VoiceBar(s) { svc.mic() }
                    5 -> s.freshClip?.let { c ->
                        // Gerade kopiert → ein Tippen fügt es ein (bleibt trotzdem in der Zwischenablage)
                        val preview = c.text.take(300).replace(Regex("\\s+"), " ").trim()
                        Box(Modifier.widthIn(max = 260.dp)) {
                            BarChip(KbIcons.clipboard, preview) { svc.pasteClip(c) }
                        }
                    }
                    0 -> {
                        val c = s.credential
                        if (c != null) Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (c.username.isNotEmpty()) BarChip(KbIcons.user, c.username) { svc.insertUsername() }
                            BarChip(KbIcons.lock, "Passwort") { svc.insertPassword() }
                            if (c.hasOtp) BarChip(KbIcons.timer, "2FA-Code") { svc.insertOtp() }
                        }
                    }
                    1 -> Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        s.inline.forEach { v ->
                            AndroidView(factory = { v.also { (it.parent as? android.view.ViewGroup)?.removeView(it) } })
                        }
                    }
                    2 -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        val list = s.words
                        // Mittlere Position = wichtigster Vorschlag (wie am iPhone)
                        val cells = when (list.size) {
                            0 -> listOf(null, null, null)
                            1 -> listOf(null, list[0], null)
                            2 -> listOf(list[0], list[1], null)
                            else -> listOf(list[0], list[1], list[2])
                        }
                        cells.forEachIndexed { i, w ->
                            if (i > 0) Box(Modifier.width(1.dp).height(22.dp).background(Color.White.copy(alpha = 0.12f)))
                            WordCell(w, Modifier.weight(1f)) { if (w != null) svc.pick(w) }
                        }
                    }
                    else -> if (s.kind == FieldKind.PASSWORD || s.kind == FieldKind.EMAIL || s.loginField) {
                        BarChip(KbIcons.key, s.accountLabel) { svc.openAccountPicker() }
                    }
                }
            }
        }
        if (barMode == 0) BarIcon(KbIcons.close, "Konto schließen") { svc.clearCredential() }
        else BarIcon(KbIcons.key, "Konto wählen") { svc.openAccountPicker() }
    }
}

@Composable
private fun WordCell(w: BarWord?, modifier: Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    var pressed by remember { mutableStateOf(false) }
    val tap by rememberUpdatedState(onClick)
    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 2.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (pressed && w != null) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .pointerInput(w) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    if (w == null) return@awaitEachGesture
                    pressed = true
                    val up = waitForUpOrCancellation()
                    pressed = false
                    if (up != null) {
                        keyFeedback(view)
                        tap()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (w != null) {
            Text(
                if (w.literal) "„${w.text}“" else w.text,
                style = BAR_TEXT.copy(fontWeight = if (w.auto) FontWeight.Medium else FontWeight.Normal),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun BarChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    PressArea(
        Modifier
            .height(36.dp)
            .clip(shape)
            .background(ACCENT.copy(alpha = 0.20f), shape),
        onClick
    ) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = ACCENT, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = TextStyle(fontSize = ts(15f), fontWeight = FontWeight.Medium, color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BarIcon(icon: ImageVector, label: String, active: Boolean = false, start: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    PressArea(
        Modifier
            .padding(start = if (start) 6.dp else 0.dp, end = if (start) 0.dp else 6.dp)
            .size(40.dp)
            .clip(shape)
            .background(if (active) ACCENT.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.08f), shape),
        onClick
    ) {
        Icon(icon, label, tint = if (active) Color.White else ACCENT, modifier = Modifier.size(21.dp))
    }
}

/** Fläche, die beim Drücken leicht aufhellt und beim Loslassen auslöst. */
@Composable
private fun PressArea(modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val view = LocalView.current
    var pressed by remember { mutableStateOf(false) }
    val tap by rememberUpdatedState(onClick)
    Box(
        modifier
            .drawWithContent {
                drawContent()
                if (pressed) drawRect(Color.White.copy(alpha = 0.12f))
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    val up = waitForUpOrCancellation()
                    pressed = false
                    if (up != null) {
                        keyFeedback(view)
                        tap()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) { content() }
}

// ───────────────────────── Buchstaben ─────────────────────────

@Composable
private fun LetterPad(s: KbState, svc: KbActions) {
    var lastShiftTap by remember { mutableStateOf(0L) }
    val rows = Keys.rows(s.lang)
    val upper = s.shift > 0
    val geo = remember(s.lang) { KeyGeo() }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val trail = remember { mutableStateOf<List<Offset>>(emptyList()) }
    var padOrigin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(s.session) { s.mode = 0 }

    fun type(str: String) = svc.type(str)
    val maxCols = rows.maxOf { it.length }

    // Wechsel Buchstaben / Ziffern / Emoji / Zwischenablage sofort, wie am iPhone
    Column(Modifier.fillMaxWidth()) {
    when (s.mode) {
        0 -> {
            if (s.numberRow) KeyRow { "1234567890".forEach { c -> CharKey(c, false, Modifier.weight(1f), s, null, ::type) } }
            // Buchstabenbereich mit Wisch-Erkennung
            Column(
                Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { padOrigin = it.positionInRoot() }
                    .drawWithContent {
                        drawContent()
                        val pts = trail.value
                        if (pts.size > 1) {
                            val path = Path()
                            path.moveTo(pts[0].x, pts[0].y)
                            for (i in 1 until pts.size) path.lineTo(pts[i].x, pts[i].y)
                            drawPath(path, ACCENT.copy(alpha = 0.75f), style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                    .pointerInput(s.swipeEnabled) {
                        if (!s.swipeEnabled) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val kw = geo.keyWidth
                            if (kw <= 0f) return@awaitEachGesture
                            // Nur wenn auf einer Buchstabentaste begonnen wird
                            val startRoot = SwipeDecoder.P(down.position.x + padOrigin.x, down.position.y + padOrigin.y)
                            val onLetter = geo.centers.values.any { hypot(it.x - startRoot.x, it.y - startRoot.y) < kw * 0.75f }
                            if (!onLetter) return@awaitEachGesture
                            val points = ArrayList<Offset>()
                            points.add(down.position)
                            var swiping = false
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!swiping && !s.altOpen) {
                                    val d = hypot(ch.position.x - down.position.x, ch.position.y - down.position.y)
                                    if (d > kw * 0.85f) swiping = true
                                }
                                if (swiping) {
                                    points.add(ch.position)
                                    trail.value = points.toList()
                                    ch.consume()
                                }
                                if (!ch.pressed) break
                            }
                            if (swiping && points.size > 3) {
                                val trace = points.map { SwipeDecoder.P(it.x + padOrigin.x, it.y + padOrigin.y) }
                                val centers = HashMap(geo.centers)
                                scope.launch {
                                    val result = withContext(Dispatchers.Default) { svc.decodeSwipe(trace, centers, kw) }
                                    svc.swiped(result)
                                    try {
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    } catch (_: Exception) {
                                    }
                                    delay(120)
                                    trail.value = emptyList()
                                }
                            } else trail.value = emptyList()
                        }
                    }
            ) {
                for (r in 0..1) {
                    val row = rows[r]
                    KeyRow {
                        val pad = (maxCols - row.length) / 2f
                        // Rand neben kürzeren Reihen tippt den äußeren Buchstaben (kein toter Bereich)
                        if (pad > 0f) EdgeTap(Modifier.weight(pad)) { type(if (upper) row.first().uppercase() else row.first().toString()) }
                        row.forEach { c -> CharKey(c, upper, Modifier.weight(1f), s, geo, ::type) }
                        if (pad > 0f) EdgeTap(Modifier.weight(pad)) { type(if (upper) row.last().uppercase() else row.last().toString()) }
                    }
                }
                KeyRow {
                    val row = rows[2]
                    val side = ((maxCols - row.length) / 2f).coerceAtLeast(1.2f)
                    PressKey(
                        Modifier.weight(side), kind = if (upper) 4 else 1,
                        onTap = {
                            val now = System.currentTimeMillis()
                            svc.toggleShift(now - lastShiftTap < 350)
                            lastShiftTap = now
                        }
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(if (upper) KbIcons.shiftOn else KbIcons.shift, "Großbuchstaben", tint = if (upper) INK else Color.White, modifier = Modifier.size(21.dp))
                            if (s.shift == 2) Box(Modifier.padding(top = 1.dp).size(width = 12.dp, height = 2.dp).background(INK))
                        }
                    }
                    row.forEach { c -> CharKey(c, upper, Modifier.weight(1f), s, geo, ::type) }
                    DeleteKey(Modifier.weight(side)) { svc.backspace() }
                }
            }
        }
        1, 2 -> {
            val r1 = if (s.mode == 1) "1234567890" else "[]{}#%^*+="
            val r2 = if (s.mode == 1) "-/:;()€&@\"" else "_\\|~<>$£¥•"
            KeyRow { r1.forEach { c -> CharKey(c, false, Modifier.weight(1f), s, null, ::type) } }
            KeyRow { r2.forEach { c -> CharKey(c, false, Modifier.weight(1f), s, null, ::type) } }
            KeyRow {
                PressKey(Modifier.weight(1.45f), kind = 1, onTap = { s.mode = if (s.mode == 1) 2 else 1 }) {
                    Text(if (s.mode == 1) "#+=" else "123", style = FN_TEXT, maxLines = 1)
                }
                ".,?!'".forEach { c -> CharKey(c, false, Modifier.weight(1.4f), s, null, ::type) }
                DeleteKey(Modifier.weight(1.45f)) { svc.backspace() }
            }
        }
        4 -> ClipboardPanel(s, svc)
        else -> {
            EmojiPanel(s, svc)
        }
    }
    }
    // Unterste Reihe
    KeyRow {
        PressKey(Modifier.weight(1.45f), kind = 1, onTap = { s.mode = if (s.mode == 0) 1 else 0 }) {
            Text(if (s.mode == 0) "123" else "ABC", style = FN_TEXT, maxLines = 1)
        }
        if (s.languages.size > 1) {
            PressKey(
                Modifier.weight(1.1f), kind = 1,
                onTap = { svc.switchLanguage() },
                onLong = { svc.showSystemPicker() }
            ) {
                Icon(KbIcons.globe, "Sprache wechseln", tint = Color.White, modifier = Modifier.size(21.dp))
            }
        }
        val extras = when (s.kind) {
            FieldKind.URI -> listOf("/", ".")
            FieldKind.EMAIL -> listOf("@", ".")
            FieldKind.PASSWORD -> listOf(".")
            else -> emptyList()
        }
        if (extras.isEmpty()) {
            PressKey(Modifier.weight(1.1f), kind = if (s.mode == 3) 4 else 1, onTap = { s.mode = if (s.mode == 3) 0 else 3 }) {
                Icon(KbIcons.emoji, "Emoji", tint = if (s.mode == 3) INK else Color.White, modifier = Modifier.size(22.dp))
            }
        } else extras.forEach { e -> CharKey(e[0], false, Modifier.weight(1f), s, null) { svc.type(it) } }
        // Mikrofon für die Spracheingabe – nie in Passwortfeldern
        val showMic = s.micKey && s.kind != FieldKind.PASSWORD && s.mode != 3
        if (showMic) {
            PressKey(Modifier.weight(1.1f), kind = if (s.voice == 2) 2 else 1, onTap = { svc.mic() }) {
                Icon(KbIcons.mic, "Spracheingabe", tint = Color.White, modifier = Modifier.size(21.dp))
            }
        }
        val spaceW = (if (extras.isEmpty()) 4.2f else 5.3f - extras.size) - (if (showMic || s.mode == 3) 1.1f else 0f)
        SpaceKey(Modifier.weight(spaceW), s, svc) {
            if (!s.trackpad) Text(languageName(s.lang), style = FN_TEXT.copy(fontWeight = FontWeight.Normal, color = Color.White.copy(alpha = 0.75f)), maxLines = 1)
        }
        // Bei den Emojis sitzt die Löschtaste unten, neben der Leertaste
        if (s.mode == 3) DeleteKey(Modifier.weight(1.1f)) { svc.backspace() }
        PressKey(Modifier.weight(2.2f), kind = if (s.actionBlue) 2 else 1, sound = AudioManager.FX_KEYPRESS_RETURN, onTap = { svc.action() }) {
            Text(s.actionLabel, style = FN_TEXT.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ───────────────────────── Spracheingabe ─────────────────────────

/** Mitte der Leiste während der Spracheingabe: Pegel + Hinweis. Antippen beendet das Zuhören. */
@Composable
private fun VoiceBar(s: KbState, onTap: () -> Unit) {
    val msg = s.voiceMsg
    val label = when {
        msg != null && s.voice == 0 -> msg
        s.voice == 1 -> "Wird vorbereitet …"
        s.voiceLive.isNotEmpty() && s.voice != 0 -> s.voiceLive
        s.voice == 3 -> "Wird erkannt …"
        s.voiceLangName.isNotEmpty() -> "Ich höre zu · ${s.voiceLangName}"
        else -> "Ich höre zu …"
    }
    val level by animateFloatAsState(
        targetValue = if (s.voice == 2) s.voiceLevel else 0f,
        animationSpec = tween(90),
        label = "pegel"
    )
    val pulse = rememberInfiniteTransition(label = "puls")
    val phase by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900)),
        label = "phase"
    )
    PressArea(Modifier.fillMaxSize(), onTap) {
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (s.voice != 0) {
                Row(Modifier.height(24.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    val shape = listOf(0.45f, 0.8f, 1f, 0.8f, 0.45f)
                    shape.forEachIndexed { i, f ->
                        val wave = (kotlin.math.sin((phase + i * 0.18f) * 2f * Math.PI.toFloat()) + 1f) / 2f
                        val idle = if (s.voice == 2) 0f else 0.25f + 0.25f * wave
                        val h: Float = 4f + 20f * maxOf(level * f, idle)
                        Box(
                            Modifier
                                .width(4.dp)
                                .height(h.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(ACCENT, RoundedCornerShape(2.dp))
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
            }
            val style = TextStyle(fontSize = ts(15f), fontWeight = FontWeight.Medium, color = Color.White, fontFamily = GoogleSans)
            if (s.voiceLive.isNotEmpty() && s.voice != 0) {
                // Live-Text: das Ende bleibt sichtbar, der Anfang läuft nach links hinaus
                Box(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState(), enabled = false, reverseScrolling = true)) {
                    Text(label, style = style, maxLines = 1)
                }
            } else Text(label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ───────────────────────── Zwischenablage ─────────────────────────

/** Umschalter „Zuletzt kopiert | Angeheftet“ – sitzt oben in der Leiste zwischen den beiden Knöpfen. */
@Composable
private fun ClipTabs(s: KbState) {
    Row(
        Modifier
            .padding(horizontal = 8.dp)
            .fillMaxWidth()
            .height(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
            .padding(2.dp)
    ) {
        listOf("Zuletzt kopiert", "Angeheftet").forEachIndexed { i, label ->
            val sel = s.clipTab == i
            PressArea(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (sel) Color.White.copy(alpha = 0.22f) else Color.Transparent, RoundedCornerShape(8.dp)),
                { s.clipTab = i; s.clipSelected = null }
            ) {
                Text(label, style = TextStyle(fontSize = ts(14f), fontFamily = GoogleSans, fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal, color = Color.White), maxLines = 1)
            }
        }
    }
}

@Composable
private fun ClipboardPanel(s: KbState, svc: KbActions) {
    val rows = 3 + (if (s.numberRow) 1 else 0)
    val h = (KEY_H + ROW_GAP) * rows
    val items = if (s.clipTab == 0) s.clipsRecent else s.clipsPinned
    LaunchedEffect(Unit) { svc.refreshClips() }
    Column(Modifier.fillMaxWidth().height(h).padding(horizontal = 8.dp)) {
        if (items.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    if (s.clipTab == 0) "Kopierter Text erscheint hier und wird nach einer Stunde gelöscht."
                    else "Halte einen Eintrag gedrückt und wähle „Anheften“ – er bleibt, bis du ihn löschst.",
                    style = TextStyle(fontSize = ts(14f), fontFamily = GoogleSans, color = Color.White.copy(alpha = 0.55f), textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
        } else {
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items.forEachIndexed { i, c ->
                    val pinned = s.clipsPinned.any { it.text == c.text }
                    ClipRow(
                        c, s.clipSelected == c.id, svc,
                        onLong = { s.clipSelected = if (s.clipSelected == c.id) null else c.id },
                        onTap = {
                            if (s.clipSelected != null) s.clipSelected = null else svc.pasteClip(c)
                        }
                    )
                    if (s.clipSelected == c.id) {
                        ClipActions(
                            pinned = pinned,
                            canUp = s.clipTab == 1 && i > 0,
                            canDown = s.clipTab == 1 && i < items.lastIndex,
                            onPin = { svc.togglePin(c); s.clipSelected = null },
                            onUp = { svc.moveClip(c, -1) },
                            onDown = { svc.moveClip(c, 1) },
                            onDelete = { svc.deleteClip(c); s.clipSelected = null }
                        )
                    }
                }
            }
        }
    }
}

/** Ein Eintrag: antippen = einfügen, gedrückt halten = bearbeiten (ohne Symbole im Ruhezustand, wie bei Apple). */
@Composable
private fun ClipRow(c: Clip, selected: Boolean, svc: KbActions, onLong: () -> Unit, onTap: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val tap by rememberUpdatedState(onTap)
    val long by rememberUpdatedState(onLong)
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(shape)
            .background(
                when {
                    selected -> ACCENT.copy(alpha = 0.30f)
                    pressed -> Color.White.copy(alpha = 0.18f)
                    else -> Color.White.copy(alpha = 0.10f)
                },
                shape
            )
            .pointerInput(c.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    var longFired = false
                    val job = scope.launch {
                        delay(450)
                        longFired = true
                        try {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        } catch (_: Exception) {
                        }
                        long()
                    }
                    val up = waitForUpOrCancellation()
                    job.cancel()
                    pressed = false
                    if (up != null && !longFired) {
                        keyFeedback(view)
                        tap()
                    }
                }
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            c.text.take(300).replace('\n', ' '),
            style = TextStyle(fontSize = ts(15f), fontFamily = GoogleSans, color = Color.White),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Aktionen nach langem Drücken: Anheften/Lösen, Reihenfolge, Löschen. */
@Composable
private fun ClipActions(
    pinned: Boolean, canUp: Boolean, canDown: Boolean,
    onPin: () -> Unit, onUp: () -> Unit, onDown: () -> Unit, onDelete: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ClipActionButton(if (pinned) "Lösen" else "Anheften", Modifier.weight(1f), onClick = onPin)
        if (canUp) ClipActionButton("Nach oben", Modifier.weight(1f), onClick = onUp)
        if (canDown) ClipActionButton("Nach unten", Modifier.weight(1f), onClick = onDown)
        ClipActionButton("Löschen", Modifier.weight(1f), color = Color(0xFFFF6B6B), onClick = onDelete)
    }
}

@Composable
private fun ClipActionButton(label: String, modifier: Modifier, color: Color = Color.White, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    PressArea(
        modifier.height(38.dp).clip(shape).background(Color.White.copy(alpha = 0.14f), shape),
        onClick
    ) {
        Text(label, style = TextStyle(fontSize = ts(14f), fontFamily = GoogleSans, fontWeight = FontWeight.Medium, color = color), maxLines = 1)
    }
}

// ───────────────────────── Ziffernblock ─────────────────────────

@Composable
private fun NumberPad(s: KbState, svc: KbActions) {
    val phone = s.kind == FieldKind.PHONE
    val letters = listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")
    val fnText = TextStyle(fontSize = ts(22f), color = Color.White)
    // Ziffernblock wie am Handy, rechts die Zusatztasten (Minus/Plus, Leerzeichen, Löschen, Fertig)
    for (r in 0 until 3) {
        KeyRow {
            for (c in 1..3) {
                val d = r * 3 + c
                NumKey(d.toString(), letters[d - 1], Modifier.weight(1f)) { svc.type(d.toString()) }
            }
            when (r) {
                0 -> PressKey(Modifier.weight(0.8f), height = NUM_H, kind = 1, onTap = { svc.type(if (phone) "+" else "-") }) {
                    Text(if (phone) "+" else "−", style = fnText, maxLines = 1)
                }
                1 -> PressKey(Modifier.weight(0.8f), height = NUM_H, kind = 1, sound = AudioManager.FX_KEYPRESS_SPACEBAR, onTap = { svc.type(" ") }) {
                    Text("␣", style = fnText, maxLines = 1)
                }
                else -> DeleteKey(Modifier.weight(0.8f), height = NUM_H) { svc.backspace() }
            }
        }
    }
    KeyRow {
        val left = if (phone) "*" else ","
        val right = if (phone) "#" else "."
        PressKey(Modifier.weight(1f), height = NUM_H, kind = 1, onTap = { svc.type(left) }) { Text(left, style = fnText, maxLines = 1) }
        NumKey("0", "", Modifier.weight(1f)) { svc.type("0") }
        PressKey(Modifier.weight(1f), height = NUM_H, kind = 1, onTap = { svc.type(right) }) { Text(right, style = fnText, maxLines = 1) }
        PressKey(Modifier.weight(0.8f), height = NUM_H, kind = 2, sound = AudioManager.FX_KEYPRESS_RETURN, onTap = { svc.action() }) {
            Text(
                s.actionLabel.takeIf { it != "Eingabe" } ?: "OK",
                style = TextStyle(fontSize = ts(16f), fontWeight = FontWeight.SemiBold, color = Color.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ───────────────────────── Tasten ─────────────────────────

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), content = content)
}

/**
 * Funktionstaste: Rückmeldung beim Aufsetzen, ausgelöst beim Loslassen, beim Drücken heller.
 * kind: 0 Buchstabentaste-Look, 1 Funktionstaste, 2 blau, 4 weiß (aktiv)
 */
@Composable
private fun PressKey(
    modifier: Modifier,
    height: Dp = KEY_H,
    kind: Int,
    sound: Int = AudioManager.FX_KEYPRESS_STANDARD,
    onTap: () -> Unit,
    onLong: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    val tap by rememberUpdatedState(onTap)
    val long by rememberUpdatedState(onLong)
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier
            .height(height + ROW_GAP)
            .keyFace(kind, pressed)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    keyFeedback(view, sound)
                    var longFired = false
                    val job = scope.launch {
                        delay(500)
                        val l = long
                        if (l != null) {
                            longFired = true
                            try {
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            } catch (_: Exception) {
                            }
                            l()
                        }
                    }
                    var inside = true
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id }
                        if (ch == null) {
                            inside = false; break
                        }
                        val p = ch.position
                        inside = p.x >= -20f && p.y >= -40f && p.x <= size.width + 20f && p.y <= size.height + 40f
                        if (!ch.pressed) break
                        ch.consume()
                    }
                    job.cancel()
                    pressed = false
                    if (inside && !longFired) tap()
                }
            },
        contentAlignment = Alignment.Center
    ) { content() }
}

/** Geometrie der Blase über einer Taste (alles in Pixeln, relativ zur linken oberen Ecke der Taste). */
private class BubbleGeo(
    val left: Float, val width: Float, val topH: Float, val neck: Float, val kw: Float, val kh: Float,
    /** Versatz der sichtbaren Taste in ihrer Zelle */
    val ox: Float = 0f, val oy: Float = 0f
) {
    val height get() = topH + neck + kh
}

private fun bubbleGeo(kw: Float, kh: Float, wantW: Float, keyX: Float, screenW: Float, margin: Float, ox: Float = 0f, oy: Float = 0f): BubbleGeo {
    val w = maxOf(wantW, kw)
    val left = ((kw - w) / 2f).coerceIn(-keyX + margin, (screenW - keyX - w - margin).coerceAtLeast(-keyX + margin))
    return BubbleGeo(left, w, kh * 1.12f, kh * 0.32f, kw, kh, ox, oy)
}

/** Umriss der Blase: oben breit und rund, mit weichem Hals hinunter zur Taste. */
private fun bubblePath(g: BubbleGeo, r: Float, rb: Float): Path {
    val l = -g.left
    val rr = l + g.kw
    val h = g.height
    val t = g.topH
    val n = g.neck
    return Path().apply {
        moveTo(r, 0f)
        lineTo(g.width - r, 0f)
        quadraticBezierTo(g.width, 0f, g.width, r)
        lineTo(g.width, t)
        cubicTo(g.width, t + n * 0.55f, rr, t + n * 0.45f, rr, t + n)
        lineTo(rr, h - rb)
        quadraticBezierTo(rr, h, rr - rb, h)
        lineTo(l + rb, h)
        quadraticBezierTo(l, h, l, h - rb)
        lineTo(l, t + n)
        cubicTo(l, t + n * 0.45f, 0f, t + n * 0.55f, 0f, t)
        lineTo(0f, r)
        quadraticBezierTo(0f, 0f, r, 0f)
        close()
    }
}

@Composable
private fun Bubble(g: BubbleGeo, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    Box(
        Modifier
            .layout { m, c ->
                val p = m.measure(Constraints.fixed(g.width.toInt(), g.height.toInt()))
                layout(c.maxWidth, c.maxHeight) { p.place((g.left + g.ox).toInt(), (g.oy + g.kh - g.height).toInt()) }
            }
            .drawBehind {
                val path = bubblePath(g, 11.dp.toPx(), KEY_RADIUS.toPx())
                drawIntoCanvas { cv ->
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = BUBBLE.toArgb()
                        setShadowLayer(10f, 0f, 3f, android.graphics.Color.argb(110, 0, 0, 0))
                    }
                    cv.nativeCanvas.drawPath(path.asAndroidPath(), paint)
                }
            }
    ) {
        Box(Modifier.fillMaxWidth().height(with(density) { g.topH.toDp() }), contentAlignment = Alignment.Center) { content() }
    }
}

/** Leiste mit Sonderzeichen über der Taste: abgerundetes Rechteck mit gerader Unterkante. */
@Composable
private fun AltPopup(g: BubbleGeo, gap: Float, content: @Composable () -> Unit) {
    val h = g.topH
    Box(
        Modifier
            .layout { m, c ->
                val p = m.measure(Constraints.fixed(g.width.toInt(), h.toInt()))
                layout(c.maxWidth, c.maxHeight) { p.place((g.left + g.ox).toInt(), (g.oy - h - gap).toInt()) }
            }
            .drawBehind {
                val r = 12.dp.toPx()
                drawIntoCanvas { cv ->
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = BUBBLE.toArgb()
                        setShadowLayer(12f, 0f, 4f, android.graphics.Color.argb(120, 0, 0, 0))
                    }
                    cv.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, paint)
                }
            },
        contentAlignment = Alignment.Center
    ) { content() }
}

/**
 * Zeichentaste: Beim Aufsetzen erscheint die Blase mit dem Buchstaben groß darüber,
 * geschrieben wird beim Loslassen. Lange drücken = Sonderzeichen; mit dem Finger seitlich auswählen.
 * Beim Wischen übernimmt der Buchstabenbereich – dann wird hier nichts geschrieben.
 */
@Composable
private fun CharKey(c: Char, upper: Boolean, modifier: Modifier, s: KbState, geo: KeyGeo?, onType: (String) -> Unit) {
    val label = if (upper) c.uppercase() else c.toString()
    val alts = remember(c, upper) { ALTS[c.lowercaseChar()]?.map { if (upper && it != "ß") it.uppercase() else it } }
    val type by rememberUpdatedState(onType)
    val curLabel by rememberUpdatedState(label)
    val curAlts by rememberUpdatedState(alts)
    var pressed by remember { mutableStateOf(false) }
    var altOpen by remember { mutableStateOf(false) }
    var altSel by remember { mutableIntStateOf(0) }
    var keyX by remember { mutableFloatStateOf(0f) }
    var keyW by remember { mutableFloatStateOf(0f) }
    var keyH by remember { mutableFloatStateOf(0f) }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val screenW = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val margin = with(density) { 3.dp.toPx() }
    val cell = with(density) { 36.dp.toPx() }
    val gapX = with(density) { KEY_GAP.toPx() } / 2f
    val gapY = with(density) { ROW_GAP.toPx() } / 2f

    /** Sonderzeichen-Leiste: das erste Zeichen steht genau über der Taste (wie am iPhone). */
    fun altGeo(n: Int): BubbleGeo {
        val cw = maxOf(cell, keyW)
        val w = n * cw + cell * 0.3f
        val wanted = (keyW - cw) / 2f - cell * 0.15f
        val left = wanted.coerceIn(-keyX + margin, (screenW - keyX - w - margin).coerceAtLeast(-keyX + margin))
        return BubbleGeo(left, w, keyH * 1.12f, keyH * 0.32f, keyW, keyH, gapX, gapY)
    }

    /** Welches Sonderzeichen liegt unter dem Finger? */
    fun altAt(x: Float, n: Int): Int {
        val g = altGeo(n)
        val cw = (g.width - cell * 0.3f) / n
        return ((x - gapX - g.left - cell * 0.15f) / cw).toInt().coerceIn(0, n - 1)
    }

    Box(
        modifier
            .zIndex(if (pressed) 2f else 0f)
            .height(KEY_H + ROW_GAP)
            .onGloballyPositioned {
                val p = it.positionInRoot()
                // sichtbare Taste = Zelle minus halber Abstand rundum
                keyX = p.x + gapX
                keyW = it.size.width.toFloat() - 2 * gapX
                keyH = it.size.height.toFloat() - 2 * gapY
                if (geo != null && c.isLetter()) {
                    geo.centers[c.lowercaseChar()] = SwipeDecoder.P(p.x + it.size.width / 2f, p.y + it.size.height / 2f)
                    geo.keyWidth = it.size.width.toFloat()
                }
            }
            .keyFace(0, altOpen)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    altOpen = false
                    altSel = 0
                    keyFeedback(view)
                    var lastX = down.position.x
                    val long = scope.launch {
                        delay(420)
                        val a0 = curAlts
                        if (a0 != null && pressed) {
                            // Markierung = Zeichen unter dem Finger, damit Anzeige und Ergebnis übereinstimmen
                            altSel = altAt(lastX, a0.size)
                            altOpen = true
                            s.altOpen = true
                            try {
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            } catch (_: Exception) {
                            }
                        }
                    }
                    var cancelled = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id }
                        if (ch == null || ch.isConsumed) {
                            // Wischen hat übernommen
                            cancelled = true; break
                        }
                        if (!ch.pressed) break
                        lastX = ch.position.x
                        val a = curAlts
                        if (altOpen && a != null) {
                            val sel = altAt(ch.position.x, a.size)
                            if (sel != altSel) {
                                altSel = sel
                                try {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                } catch (_: Exception) {
                                }
                            }
                        }
                        ch.consume()
                    }
                    long.cancel()
                    val a = curAlts
                    if (!cancelled) type(if (altOpen && a != null) a[altSel] else curLabel)
                    pressed = false
                    altOpen = false
                    s.altOpen = false
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (!s.trackpad) Text(label, style = KEY_TEXT, maxLines = 1)
        if (pressed && keyW > 0f) {
            val a = alts
            if (altOpen && a != null) {
                val g = altGeo(a.size)
                AltPopup(g, with(density) { 6.dp.toPx() }) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = with(density) { (cell * 0.15f).toDp() }),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        a.forEachIndexed { i, str ->
                            Box(
                                Modifier.weight(1f).height(with(density) { (g.topH * 0.78f).toDp() })
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (i == altSel) SEND_BLUE else Color.Transparent),
                                contentAlignment = Alignment.Center
                            ) { Text(str, style = TextStyle(fontSize = ts(24f), color = Color.White), maxLines = 1) }
                        }
                    }
                }
            } else {
                val g = bubbleGeo(keyW, keyH, keyW * 1.5f, keyX, screenW, margin, gapX, gapY)
                Bubble(g) { Text(label, style = TextStyle(fontSize = ts(36f), color = Color.White), maxLines = 1) }
            }
        }
    }
}

// ───────────────────────── Emoji ─────────────────────────

private const val EMOJI_COLUMNS = 8

/** Kategorien – sitzen oben in der Leiste zwischen den beiden Knöpfen. */
@Composable
private fun EmojiTabs(s: KbState) {
    val icons = listOf(
        KbIcons.timer, KbIcons.emoji, KbIcons.leaf, KbIcons.cup, KbIcons.car,
        KbIcons.ball, KbIcons.bulb, KbIcons.heart, KbIcons.flag
    )
    Row(Modifier.padding(horizontal = 4.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        icons.forEachIndexed { i, icon ->
            val sel = s.emojiCat == i
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val shape = RoundedCornerShape(50)
                PressArea(
                    Modifier
                        .size(30.dp)
                        .clip(shape)
                        .background(if (sel) Color.White.copy(alpha = 0.22f) else Color.Transparent, shape),
                    { s.emojiCat = i; s.emojiJump = i }
                ) {
                    Icon(
                        icon, if (i == 0) "Zuletzt benutzt" else EmojiData.TITLES[i - 1],
                        tint = if (sel) Color.White else Color.White.copy(alpha = 0.6f), modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

/** Alle Emojis, senkrecht scrollbar. Lange drücken öffnet die Hauttöne. */
@Composable
private fun EmojiPanel(s: KbState, svc: KbActions) {
    val rows = 3 + (if (s.numberRow) 1 else 0)
    val h = (KEY_H + ROW_GAP) * rows
    val context = LocalView.current.context
    var all by remember { mutableStateOf(EmojiData.loaded) }
    // Beim Öffnen einmal lesen: die Reihenfolge springt nicht unter dem Finger weg
    val recent = remember { EmojiData.recent(context) }
    var tones by remember { mutableStateOf(EmojiData.tones(context)) }
    var picker by remember { mutableStateOf<Emoji?>(null) }
    LaunchedEffect(Unit) {
        if (all == null) all = withContext(Dispatchers.Default) { EmojiData.load(context) }
    }
    Box(Modifier.fillMaxWidth().height(h)) {
        val list = all
        if (list != null) {
            // Position jeder Überschrift in der Liste
            val starts = remember(list) {
                val out = IntArray(list.size + 1)
                var n = 1 + recent.size.coerceAtLeast(1)
                list.forEachIndexed { i, c ->
                    out[i + 1] = n
                    n += 1 + c.size
                }
                out
            }
            val grid = rememberLazyGridState(if (recent.isEmpty()) starts[1] else 0)
            LaunchedEffect(grid) {
                snapshotFlow { grid.firstVisibleItemIndex }.collect { first ->
                    if (s.emojiJump < 0) s.emojiCat = starts.indexOfLast { it <= first }.coerceAtLeast(0)
                }
            }
            LaunchedEffect(s.emojiJump) {
                val target = s.emojiJump
                if (target in starts.indices) {
                    picker = null
                    grid.scrollToItem(starts[target])
                    s.emojiCat = target
                    s.emojiJump = -1
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(EMOJI_COLUMNS),
                state = grid,
                modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { EmojiHeader("Zuletzt benutzt") }
                if (recent.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().height(EMOJI_H), contentAlignment = Alignment.Center) {
                        Text("Noch keine benutzt", style = TextStyle(fontSize = ts(14f), fontFamily = GoogleSans, color = Color.White.copy(alpha = 0.55f)), maxLines = 1)
                    }
                }
                items(recent.size) { i -> EmojiCell(recent[i], null) { svc.emoji(recent[i]) } }
                list.forEachIndexed { c, emojis ->
                    item(span = { GridItemSpan(maxLineSpan) }) { EmojiHeader(EmojiData.TITLES[c]) }
                    items(emojis.size) { i ->
                        val e = emojis[i]
                        val shown = e.tones.getOrNull((tones[e.base] ?: 0) - 1) ?: e.base
                        EmojiCell(shown, if (e.tones.isEmpty()) null else ({ picker = e })) { svc.emoji(shown) }
                    }
                }
            }
        }
        picker?.let { e ->
            // Daneben tippen schließt die Auswahl
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).pointerInput(e) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        if (waitForUpOrCancellation() != null) picker = null
                    }
                },
                contentAlignment = Alignment.Center
            ) {
                val shape = RoundedCornerShape(18.dp)
                Row(
                    Modifier
                        .padding(horizontal = 10.dp)
                        .fillMaxWidth()
                        .clip(shape)
                        .background(Color(0xFF3A3D47), shape)
                        .padding(4.dp)
                ) {
                    (listOf(e.base) + e.tones).forEachIndexed { tone, v ->
                        Box(Modifier.weight(1f)) {
                            EmojiCell(v, null) {
                                EmojiData.setTone(context, e.base, tone)
                                tones = EmojiData.tones(context)
                                picker = null
                                svc.emoji(v)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val EMOJI_H: Dp get() = (KEY_H + ROW_GAP) * 0.86f

@Composable
private fun EmojiHeader(title: String) {
    Box(Modifier.fillMaxWidth().height(26.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
        Text(title, style = TextStyle(fontSize = ts(12.5f), fontFamily = GoogleSans, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.55f)), maxLines = 1)
    }
}

@Composable
private fun EmojiCell(e: String, onLong: (() -> Unit)?, onClick: () -> Unit) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }
    val tap by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLong)
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(EMOJI_H)
            .padding(2.dp)
            .clip(shape)
            .background(if (pressed) Color.White.copy(alpha = 0.18f) else Color.Transparent, shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    var longFired = false
                    val job = scope.launch {
                        delay(400)
                        long?.let {
                            longFired = true
                            pressed = false
                            try {
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            } catch (_: Exception) {
                            }
                            it()
                        }
                    }
                    val up = waitForUpOrCancellation()
                    job.cancel()
                    pressed = false
                    if (up != null && !longFired) {
                        keyFeedback(view)
                        tap()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(e, style = TextStyle(fontSize = ts(27f)), maxLines = 1, softWrap = false)
    }
}

/**
 * Leertaste wie am iPhone: kurz tippen = Leerzeichen. Gedrückt halten oder seitlich ziehen =
 * Tastatur wird zum Trackpad, mit dem Finger gleitet der Cursor durch den Text.
 */
@Composable
private fun SpaceKey(modifier: Modifier, s: KbState, svc: KbActions, content: @Composable () -> Unit) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier
            .height(KEY_H + ROW_GAP)
            .keyFace(0, pressed && !s.trackpad)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    keyFeedback(view, AudioManager.FX_KEYPRESS_SPACEBAR)
                    var track = false
                    fun startTrack() {
                        if (track) return
                        track = true
                        s.trackpad = true
                        svc.startTrackpad()
                        try {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        } catch (_: Exception) {
                        }
                    }
                    val job = scope.launch {
                        delay(380)
                        if (pressed) startTrack()
                    }
                    val stepX = 9.dp.toPx()
                    val stepY = KEY_H.toPx() * 0.9f
                    val dragStart = 12.dp.toPx()
                    var ax = down.position.x
                    var ay = down.position.y
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        val p = ch.position
                        if (!track && kotlin.math.abs(p.x - down.position.x) > dragStart) {
                            job.cancel()
                            startTrack()
                            ax = p.x
                            ay = p.y
                        }
                        if (track) {
                            var moved = false
                            while (p.x - ax > stepX) { svc.moveCursor(1, 0); ax += stepX; moved = true }
                            while (ax - p.x > stepX) { svc.moveCursor(-1, 0); ax -= stepX; moved = true }
                            while (p.y - ay > stepY) { svc.moveCursor(0, 1); ay += stepY; moved = true }
                            while (ay - p.y > stepY) { svc.moveCursor(0, -1); ay -= stepY; moved = true }
                            if (moved) {
                                try {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                } catch (_: Exception) {
                                }
                            }
                        }
                        ch.consume()
                    }
                    job.cancel()
                    pressed = false
                    if (track) s.trackpad = false else svc.space()
                }
            },
        contentAlignment = Alignment.Center
    ) { content() }
}

/** Unsichtbare Fläche am Rand einer kürzeren Reihe: tippt den äußeren Buchstaben. */
@Composable
private fun EdgeTap(modifier: Modifier, onTap: () -> Unit) {
    val view = LocalView.current
    val tap by rememberUpdatedState(onTap)
    Box(
        modifier
            .height(KEY_H + ROW_GAP)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    keyFeedback(view)
                    if (waitForUpOrCancellation() != null) tap()
                }
            }
    )
}

/** Löschtaste: gedrückt halten löscht immer weiter. */
@Composable
private fun DeleteKey(modifier: Modifier, height: Dp = KEY_H, onDelete: () -> Unit) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val del by rememberUpdatedState(onDelete)
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier
            .height(height + ROW_GAP)
            .keyFace(1, pressed)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    del()
                    keyFeedback(view, AudioManager.FX_KEYPRESS_DELETE)
                    val job = scope.launch {
                        delay(420)
                        while (true) {
                            del()
                            keyFeedback(view, AudioManager.FX_KEYPRESS_DELETE)
                            delay(70)
                        }
                    }
                    waitForUpOrCancellation()
                    job.cancel()
                    pressed = false
                }
            },
        contentAlignment = Alignment.Center
    ) { Icon(KbIcons.backspace, "Löschen", tint = Color.White, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun NumKey(label: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    PressKey(modifier, height = NUM_H, kind = 0, onTap = onClick) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = TextStyle(fontSize = ts(25f), color = Color.White), maxLines = 1)
            if (sub.isNotEmpty()) Text(sub, style = TextStyle(fontSize = ts(9f), letterSpacing = 1.5.sp, color = Color.White.copy(alpha = 0.6f)), maxLines = 1)
        }
    }
}

/** Live-Vorschau der Tastatur für die Einstellungen (Tasten reagieren, schreiben aber nichts). */
@Composable
fun KeyboardPreview(sizeStep: Int, gapStep: Int, numberRow: Boolean) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val state = remember { KbState() }
    val actions = remember { PreviewActions(state) }
    state.keyH = KbSizing.keyHeight(ctx, sizeStep)
    state.gap = KbSizing.GAP_STEPS[gapStep.coerceIn(0, KbSizing.GAP_STEPS.lastIndex)]
    state.fontScale = ctx.resources.configuration.fontScale.coerceIn(0.5f, 3f)
    state.numberRow = numberRow
    state.swipeEnabled = true
    if (state.words.isEmpty()) state.words = listOf(BarWord("Hallo"), BarWord("Hey", auto = true), BarWord("Hi"))
    KeyboardUi(state, actions)
}
