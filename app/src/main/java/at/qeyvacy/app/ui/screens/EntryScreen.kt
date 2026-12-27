/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Bildschirm "Eintrag" aus dem Entwurf.
 */
package at.qeyvacy.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.qeyvacy.app.core.Glass
import at.qeyvacy.app.core.PasswordTools
import at.qeyvacy.app.core.Prefs
import at.qeyvacy.app.core.SecureClipboard
import at.qeyvacy.app.core.Vault
import at.qeyvacy.app.ui.GIcon
import at.qeyvacy.app.ui.GText
import at.qeyvacy.app.ui.GlassBackground
import at.qeyvacy.app.ui.GlassCard
import at.qeyvacy.app.ui.GlassIcons
import at.qeyvacy.app.ui.GlowBlob
import at.qeyvacy.app.ui.IconSquare
import at.qeyvacy.app.ui.LetterTile
import at.qeyvacy.app.ui.LinkButton
import at.qeyvacy.app.ui.Mono
import at.qeyvacy.app.ui.PillButton
import at.qeyvacy.app.ui.RowDivider
import at.qeyvacy.app.ui.glassClick
import at.qeyvacy.app.core.Matching
import at.qeyvacy.app.core.Requester
import at.qeyvacy.app.passkey.PasskeyAppRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun EntryScreen(
    @Suppress("UNUSED_PARAMETER") activity: FragmentActivity,
    id: UUID,
    onBack: () -> Unit,
    onEdit: () -> Unit
) {
    val context = LocalContext.current
    val entries by Vault.entries.collectAsStateWithLifecycle()
    val item = entries.find { it.id == id }
    if (item == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    // Daten frisch laden, wenn sich der Eintrag ändert
    val info = remember(item) { Vault.entryInfo(id) }
    var showPassword by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val otp = remember(item) { Vault.otpElement(id) }
    var allowApp by remember { mutableStateOf<PasskeyAppRequest?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    LaunchedEffect(otp) {
        if (otp != null) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1_000L - (System.currentTimeMillis() % 1_000L))
            }
        }
    }

    val password = info?.password?.let { String(it) } ?: ""
    val strength = PasswordTools.strength(password)

    fun copy(text: String, what: String) {
        SecureClipboard.copy(context, text, what)
        Prefs.markRecent(context, id.toString())
    }

    allowApp?.let { req ->
        GlassDialog(
            title = "„${req.label}“ erlauben?",
            text = "Diese App (${req.packageName}) darf sich dann mit deinem Konto bei ${req.rpId} anmelden und hier ausfüllen. " +
                "Erlaube das nur, wenn es die echte App von ${req.rpId} ist und du dich dort gerade selbst anmelden wolltest.",
            confirm = "Erlauben",
            dismiss = "Abbrechen",
            destructive = true,
            onConfirm = {
                allowApp = null
                scope.launch {
                    val done = try {
                        val requester = Requester.build(context, req.packageName, null, null)
                        // Seit der Anfrage ausgetauschte App nicht verknüpfen
                        if (requester.fingerprint == req.fingerprint) {
                            Matching.link(id, requester)
                            PasskeyAppRequest.clear()
                            true
                        } else false
                    } catch (_: Exception) {
                        false
                    }
                    android.widget.Toast.makeText(
                        context,
                        if (done) "Erlaubt – melde dich in der App nochmal an" else "Verknüpfen fehlgeschlagen",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            },
            onDismiss = { allowApp = null }
        )
    }

    GlassBackground(blobs = {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            GlowBlob(380.dp, (maxWidth - 380.dp) / 2, (-150).dp, Glass.Blue, 0.45f)
        }
    }) {
        ScreenColumn(gap = 12.dp) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LinkButton("Passwörter", withBackChevron = true, onClick = onBack)
                PillButton("Bearbeiten", filled = false, onClick = onEdit)
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val color = entryColor(item)
                LetterTile(
                    item.letter, color, 72.dp, 20.dp, 34.sp,
                    Modifier.shadow(24.dp, RoundedCornerShape(20.dp), ambientColor = color, spotColor = color)
                )
                GText(item.title, size = 26.sp, weight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                item.host?.let { GText(it, size = 15.sp, color = Glass.Tertiary) }
            }

            GlassCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        GText("Benutzername", size = 13.sp, color = Glass.Tertiary)
                        GText(item.username.ifBlank { "—" }, size = 16.sp, weight = FontWeight.Medium, maxLines = 1)
                    }
                    if (item.username.isNotBlank()) {
                        IconButton44(GlassIcons.Copy, "Benutzername kopieren", 20) {
                            copy(item.username, "Benutzername")
                        }
                    }
                }
                RowDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        GText("Passwort", size = 13.sp, color = Glass.Tertiary)
                        GText(
                            if (password.isEmpty()) "—" else if (showPassword) password else "•".repeat(12),
                            size = 16.sp,
                            weight = FontWeight.Medium,
                            family = Mono,
                            letterSpacing = 1.sp,
                            maxLines = if (showPassword) 3 else 1
                        )
                    }
                    if (password.isNotEmpty()) {
                        IconButton44(
                            if (showPassword) GlassIcons.EyeOff else GlassIcons.Eye,
                            if (showPassword) "Passwort verbergen" else "Passwort anzeigen",
                            22
                        ) { showPassword = !showPassword }
                        IconButton44(GlassIcons.Copy, "Passwort kopieren", 20) { copy(password, "Passwort") }
                    }
                }
            }

            if (otp != null) {
                val period = otp.period.coerceAtLeast(1)
                val remaining = (period - ((now / 1000) % period)).toInt()
                val code = remember(now / 1000 / period, otp) { String(otp.tokenFormatted) }
                val shape = RoundedCornerShape(20.dp)
                GlassCard {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(80.dp)
                            .clip(shape)
                            .glassClick("Code kopieren") { copy(code.replace(" ", ""), "Code") }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            GText("Bestätigungscode", size = 13.sp, color = Glass.Tertiary)
                            GText(code, size = 30.sp, weight = FontWeight.SemiBold, letterSpacing = 2.sp)
                        }
                        CountdownRing(remaining, period)
                    }
                }
            }

            GlassCard {
                if (item.hasPasskey) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        IconSquare(GlassIcons.Passkey, Glass.Indigo.copy(alpha = 0.25f), Color(0xFFA5A3FF), 32.dp, 9.dp, 18.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            GText("Passkey gespeichert", size = 16.sp, weight = FontWeight.Medium)
                            GText("Für ${item.passkeyRp ?: "unbekannt"}", size = 13.sp, color = Glass.Tertiary, maxLines = 1)
                        }
                    }
                    RowDivider()
                    // Vor Kurzem abgelehnte App: hier – und nur hier – kann sie bewusst erlaubt werden
                    PasskeyAppRequest.forRp(item.passkeyRp)?.let { req ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .glassClick("App erlauben") { allowApp = req }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                GText("„${req.label}“ wurde abgelehnt", size = 16.sp, weight = FontWeight.Medium, maxLines = 1)
                                GText(req.packageName, size = 13.sp, color = Glass.Tertiary, maxLines = 1)
                            }
                            GText("Erlauben", size = 15.sp, weight = FontWeight.SemiBold, color = Glass.Blue, maxLines = 1)
                        }
                        RowDivider()
                    }
                }
                if (password.isNotEmpty()) {
                    val good = strength.score >= 3 && !item.reused
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        IconSquare(
                            GlassIcons.Shield,
                            (if (good) Glass.Green else Glass.Orange).copy(alpha = 0.2f),
                            if (good) Glass.Green else Glass.Orange,
                            32.dp, 9.dp, 18.dp
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            GText(
                                when {
                                    item.reused -> "Mehrfach verwendet"
                                    strength.score >= 3 -> "Starkes Passwort"
                                    strength.score == 2 -> "Mittelstarkes Passwort"
                                    else -> "Schwaches Passwort"
                                },
                                size = 16.sp,
                                weight = FontWeight.Medium
                            )
                            GText(
                                if (item.reused) "Auch bei einem anderen Eintrag in Verwendung" else "Nirgends sonst verwendet",
                                size = 13.sp,
                                color = Glass.Tertiary
                            )
                        }
                    }
                } else if (!item.hasPasskey) {
                    Box(Modifier.padding(16.dp)) {
                        GText("Kein Passwort gespeichert", size = 15.sp, color = Glass.Tertiary)
                    }
                }
            }

            val notes = info?.notes.orEmpty()
            if (notes.isNotBlank()) {
                GlassCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        GText("Notizen", size = 13.sp, color = Glass.Tertiary)
                        GText(notes, size = 15.sp, lineHeight = 21.sp)
                    }
                }
            }

            if (item.appIds.isNotEmpty()) {
                GlassCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        GText("Verknüpfte Apps", size = 13.sp, color = Glass.Tertiary)
                        val pm = androidx.compose.ui.platform.LocalContext.current.packageManager
                        item.appIds.forEach { (pkg, sig) ->
                            val label = remember(pkg) {
                                try {
                                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                                } catch (_: Exception) {
                                    pkg
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(top = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GText(label, size = 15.sp, maxLines = 1, modifier = Modifier.weight(1f))
                                GText(
                                    if (sig.isNullOrBlank()) "Ohne Signatur" else "Signatur geprüft",
                                    size = 13.sp,
                                    color = Glass.Tertiary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(start = 12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IconButton44(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, iconSize: Int, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .glassClick(label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        GIcon(icon, Glass.Blue, iconSize.dp)
    }
}

/** Kreis mit Restsekunden (wie im Entwurf, 40 × 40). */
@Composable
fun CountdownRing(remaining: Int, period: Int) {
    val color = if (remaining <= 5) Glass.Orange else Glass.Green
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(40.dp)) {
            val stroke = 3.dp.toPx()
            val r = 17.dp.toPx()
            val topLeft = Offset(size.width / 2 - r, size.height / 2 - r)
            drawArc(
                color = Color(0x1FFFFFFF),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = Size(r * 2, r * 2),
                style = Stroke(stroke)
            )
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * remaining / period,
                useCenter = false,
                topLeft = topLeft,
                size = Size(r * 2, r * 2),
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        GText(remaining.toString(), size = 13.sp, weight = FontWeight.SemiBold)
    }
}
